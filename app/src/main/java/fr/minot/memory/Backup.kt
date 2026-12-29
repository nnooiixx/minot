package fr.minot.memory

import android.net.Uri
import fr.minot.MinotApplication
import fr.minot.WebMode
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.*
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Archive chiffrée par mot de passe : PBKDF2-SHA256 puis AES-256-GCM par blocs de 64 Ko. Le numéro du bloc et la marque
 * de fin sont authentifiés : un fichier coupé, réordonné ou modifié est refusé.
 */
internal object Backup {
    private val MAGIC = "MINOTBK1".toByteArray()
    private const val BLOCK = 64 * 1024
    const val ROUNDS = 600_000

    fun key(password: String, salt: ByteArray, rounds: Int): SecretKeySpec {
        // Écrit ici car Android 7 ne fournit pas PBKDF2 avec SHA-256.
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(password.toByteArray(), "HmacSHA256")) }
        var block = mac.doFinal(salt + byteArrayOf(0, 0, 0, 1))
        val out = block.copyOf()
        repeat(rounds - 1) { block = mac.doFinal(block); for (i in out.indices) out[i] = (out[i].toInt() xor block[i].toInt()).toByte() }
        return SecretKeySpec(out, "AES")
    }
    private fun nonce(index: Long) = ByteBuffer.allocate(12).putInt(0).putLong(index).array()

    private class Sealer(private val out: DataOutputStream, private val key: SecretKeySpec, private val header: ByteArray) : OutputStream() {
        private val buffer = ByteArray(BLOCK)
        private var used = 0
        private var index = 0L
        private fun flush(last: Boolean) {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, nonce(index++)))
            cipher.updateAAD(header + if (last) 1 else 0)
            val sealed = cipher.doFinal(buffer, 0, used)
            out.writeByte(if (last) 1 else 0); out.writeInt(sealed.size); out.write(sealed)
            used = 0
        }
        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
        override fun write(b: ByteArray, off: Int, len: Int) {
            var from = off; var left = len
            while (left > 0) {
                if (used == BLOCK) flush(false)
                val n = minOf(left, BLOCK - used)
                System.arraycopy(b, from, buffer, used, n)
                used += n; from += n; left -= n
            }
        }
        override fun close() { flush(true); out.flush() }
    }

    private class Opener(private val input: DataInputStream, private val key: SecretKeySpec, private val header: ByteArray) : InputStream() {
        private var block = ByteArray(0)
        private var at = 0
        private var index = 0L
        private var ended = false
        private fun fill(): Boolean {
            while (at == block.size) {
                if (ended) return false
                val last = input.readByte().toInt()
                val size = input.readInt()
                if (last !in 0..1 || size !in 16..BLOCK + 16) throw IOException(BROKEN)
                val sealed = ByteArray(size).also(input::readFully)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, nonce(index)))
                cipher.updateAAD(header + last.toByte())
                block = try { cipher.doFinal(sealed) } catch (_: GeneralSecurityException) {
                    throw IOException(if (index == 0L) "Mot de passe incorrect, ou fichier abîmé." else BROKEN)
                }
                index++; at = 0; ended = last == 1
            }
            return true
        }
        override fun read(): Int = if (fill()) block[at++].toInt() and 255 else -1
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (!fill()) return -1
            return minOf(len, block.size - at).also { System.arraycopy(block, at, b, off, it); at += it }
        }
        fun drain() { val rest = ByteArray(BLOCK); while (read(rest, 0, BLOCK) >= 0) Unit }
    }

    fun write(output: OutputStream, password: String, rounds: Int = ROUNDS, entries: Sequence<Pair<String, ByteArray>>) {
        val salt = ByteArray(16).also(SecureRandom()::nextBytes)
        val header = MAGIC + ByteBuffer.allocate(4).putInt(rounds).array() + salt
        val out = DataOutputStream(BufferedOutputStream(output))
        out.write(header)
        ZipOutputStream(Sealer(out, key(password, salt, rounds), header)).use { zip ->
            entries.forEach { (name, bytes) -> zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry() }
        }
    }

    fun read(input: InputStream, password: String, each: (String, ByteArray) -> Unit) {
        try {
            val data = DataInputStream(BufferedInputStream(input))
            val header = ByteArray(28).also(data::readFully)
            if (!header.copyOf(8).contentEquals(MAGIC)) throw IOException("Ce fichier n’est pas une sauvegarde de Groak.")
            val rounds = ByteBuffer.wrap(header, 8, 4).int
            if (rounds !in 1..5_000_000) throw IOException(BROKEN)
            val opener = Opener(data, key(password, header.copyOfRange(12, 28), rounds), header)
            val zip = ZipInputStream(opener)
            while (true) {
                val entry = zip.nextEntry ?: break
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(BLOCK)
                while (true) { val n = zip.read(buffer); if (n < 0) break; out.write(buffer, 0, n); if (out.size() > 64_000_000) throw IOException(BROKEN) }
                each(entry.name, out.toByteArray())
            }
            opener.drain()
        } catch (_: EOFException) { throw IOException(BROKEN) }
    }
    private const val BROKEN = "Sauvegarde incomplète ou abîmée."
}

data class BackupState(val busy: Boolean = false, val message: String? = null, val failed: Boolean = false)

/** Les jetons (Hugging Face, Brave) et les modèles ne sont jamais inclus. */
class Backups(private val app: MinotApplication) {
    private val mutable = MutableStateFlow(BackupState())
    val state = mutable.asStateFlow()
    fun clear() { mutable.value = BackupState() }

    fun export(uri: Uri, password: String) = work("Sauvegarde") {
        var threads = 0
        val stream = app.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("Emplacement inaccessible.")
        stream.use { out ->
            Backup.write(out, password, entries = sequence {
                yield("settings" to settings().toByteArray())
                PREFIXES.flatMap(app.vault::names).plus(FILES).forEach { name ->
                    // Une discussion illisible n’empêche pas de sauver les autres.
                    runCatching { app.vault.read(name) }.getOrNull()?.let { if (name.startsWith("t-")) threads++; yield(name to it) }
                }
            })
        }
        "Sauvegarde terminée : $threads discussion(s). Garde ton mot de passe, il est impossible de le retrouver."
    }

    fun restore(uri: Uri, password: String) = work("Restauration") {
        fun open() = app.contentResolver.openInputStream(uri) ?: throw IOException("Fichier inaccessible.")
        // Première lecture : tout vérifier. Rien n’est modifié si le fichier est coupé ou le mot de passe faux.
        open().use { Backup.read(it, password) { _, _ -> } }
        var threads = 0
        var facts = 0
        open().use { input -> Backup.read(input, password) { name, bytes ->
            when {
                !name.matches(Regex("[a-z0-9-]{1,80}")) -> {}
                name == "settings" -> applySettings(String(bytes))
                name.startsWith("t-") -> if (runCatching { app.history.restore(threadFromJson(String(bytes))) }.getOrDefault(false)) threads++
                name == "facts" -> JSONArray(String(bytes)).let { list -> for (i in 0 until list.length()) { list.getJSONObject(i).let { f -> if (f.optBoolean("learned")) app.facts.learn(listOf(f.getString("text"))) else app.facts.add(f.getString("text")) }; facts++ } }
                PREFIXES.any(name::startsWith) -> if (!app.vault.has(name)) app.vault.write(name, bytes)
                else -> extra(name, bytes)
            }
        } }
        "Restauration terminée : $threads discussion(s) ajoutée(s) ou mise(s) à jour, $facts information(s) en mémoire."
    }

    private fun extra(name: String, bytes: ByteArray) = when (name) { "shelf" -> app.shelf.merge(String(bytes)); "reminders" -> app.reminders.merge(String(bytes)); "lists" -> if (!app.vault.has(name)) app.vault.write(name, bytes) else {}; else -> {} }

    private fun settings(): String = app.settings.options.value.run {
        JSONObject().put("theme", theme).put("motion", motion).put("haptics", haptics).put("web", web.name).put("finder", finder.name).put("memory", memory)
            .put("summaries", summaries).put("preload", preload).put("barge", bargeIn).put("rate", rate.toDouble()).put("shelf", shelf).put("actions", actions).put("auto", auto).put("learn", learn).put("moment", moment).toString()
    }
    private fun applySettings(raw: String) = JSONObject(raw).let { json -> app.settings.update { now -> now.copy(
        theme = json.optInt("theme", now.theme).coerceIn(0, 3), motion = json.optBoolean("motion", now.motion), haptics = json.optBoolean("haptics", now.haptics),
        web = WebMode.entries.firstOrNull { it.name == json.optString("web") } ?: now.web, finder = fr.minot.Finder.entries.firstOrNull { it.name == json.optString("finder") } ?: now.finder, memory = json.optBoolean("memory", now.memory),
        summaries = json.optBoolean("summaries", now.summaries), preload = json.optBoolean("preload", now.preload), bargeIn = json.optBoolean("barge", now.bargeIn),
        shelf = json.optBoolean("shelf", now.shelf), actions = json.optBoolean("actions", now.actions), auto = json.optBoolean("auto", now.auto), learn = json.optBoolean("learn", now.learn), moment = json.optBoolean("moment", now.moment),
        rate = json.optDouble("rate", now.rate.toDouble()).toFloat().coerceIn(.7f, 1.5f)) } }

    private fun work(what: String, action: suspend () -> String): Job? {
        if (mutable.value.busy) return null
        mutable.value = BackupState(busy = true, message = "$what en cours…")
        return app.scope.launch(Dispatchers.IO) {
            mutable.value = try { BackupState(message = action()) }
                catch (e: Exception) { BackupState(message = e.message?.takeIf { e is IOException } ?: "$what impossible.", failed = true) }
        }
    }
    private companion object {
        val PREFIXES = listOf("b-", "d-", "t-")
        val FILES = listOf("facts", "shelf", "reminders", "lists")
    }
}
