package fr.minot.memory

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.SecureRandom
import java.security.UnrecoverableKeyException
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

interface KeyWrapper {
    fun wrap(key: ByteArray): ByteArray
    fun unwrap(wrapped: ByteArray): ByteArray
}

/** Clé AES gardée par la puce de sécurité du téléphone. Elle n’est jamais lisible, même par Minot. */
class KeystoreWrapper(private val alias: String = "minot_vault") : KeyWrapper {
    private val store by lazy { KeyStore.getInstance("AndroidKeyStore").apply { load(null) } }

    private fun key(create: Boolean): SecretKey {
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        if (!create) throw UnrecoverableKeyException("Clé absente")
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build())
            generateKey()
        }
    }
    override fun wrap(key: ByteArray): ByteArray = Cipher.getInstance(AES).run {
        init(Cipher.ENCRYPT_MODE, key(true))
        iv + doFinal(key)
    }
    override fun unwrap(wrapped: ByteArray): ByteArray = Cipher.getInstance(AES).run {
        init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, wrapped, 0, 12))
        doFinal(wrapped, 12, wrapped.size - 12)
    }
}

/**
 * Fichiers chiffrés en AES-256-GCM. Le nom du fichier est authentifié avec son contenu : un fichier renommé
 * ou modifié est refusé. Un fichier illisible n’est jamais supprimé.
 */
class Vault(private val directory: File, private val wrapper: KeyWrapper) {
    private val random = SecureRandom()
    /** Vrai si la clé du téléphone a disparu : les anciens fichiers existent mais ne peuvent plus être lus. */
    @Volatile var keyLost = false
        private set
    private val key: SecretKey by lazy(::openKey)

    private fun openKey(): SecretKey {
        directory.mkdirs()
        val file = File(directory, KEY)
        if (file.isFile) {
            try {
                return SecretKeySpec(wrapper.unwrap(file.readBytes()), "AES")
            } catch (error: GeneralSecurityException) {
                // Toute autre erreur du Keystore peut être passagère : elle remonte sans toucher à la clé.
                if (error !is AEADBadTagException && error !is UnrecoverableKeyException && error !is KeyPermanentlyInvalidatedException) throw error
                keyLost = true
                if (!file.renameTo(File(directory, "$KEY.lost-${System.currentTimeMillis()}"))) throw IOException("Coffre inaccessible", error)
            }
        }
        val fresh = ByteArray(32).also(random::nextBytes)
        replace(file, wrapper.wrap(fresh))
        return SecretKeySpec(fresh, "AES")
    }

    fun write(name: String, content: ByteArray) {
        val cipher = Cipher.getInstance(AES)
        val iv = ByteArray(12).also(random::nextBytes)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        cipher.updateAAD(name.toByteArray())
        replace(file(name), byteArrayOf(1) + iv + cipher.doFinal(content))
    }

    fun read(name: String): ByteArray? {
        val file = file(name)
        if (!file.isFile) return null
        val bytes = file.readBytes()
        if (bytes.size < 29 || bytes[0] != 1.toByte()) throw IOException("Fichier chiffré illisible")
        val cipher = Cipher.getInstance(AES)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes, 1, 12))
        cipher.updateAAD(name.toByteArray())
        return cipher.doFinal(bytes, 13, bytes.size - 13)
    }

    fun names(prefix: String): List<String> = directory.list().orEmpty().filter { it.startsWith(prefix) && !it.endsWith(TMP) }.sorted()
    fun has(name: String) = file(name).isFile
    fun delete(name: String) { file(name).delete() }

    private fun file(name: String): File {
        require(name.matches(Regex("[a-z0-9-]{1,80}"))) { "Nom invalide" }
        return File(directory, name)
    }

    /** Écrit à côté puis renomme : une coupure ne laisse jamais un fichier à moitié écrit. */
    private fun replace(target: File, content: ByteArray) {
        directory.mkdirs()
        val temporary = File(directory, target.name + TMP)
        FileOutputStream(temporary).use { it.write(content); it.fd.sync() }
        if (!temporary.renameTo(target)) {
            temporary.delete()
            throw IOException("Écriture impossible")
        }
    }

    private companion object {
        const val KEY = "vault.key"
        const val TMP = ".tmp"
    }
}

private const val AES = "AES/GCM/NoPadding"
