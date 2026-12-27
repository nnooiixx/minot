package fr.minot.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.minot.MinotApplication
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** L’emplacement est choisi d’abord, puis le mot de passe : il n’est ainsi jamais conservé en attendant. */
@Composable
internal fun BackupSection(app: MinotApplication) {
    val state by app.backups.state.collectAsStateWithLifecycle()
    var target by rememberSaveable { mutableStateOf<String?>(null) }
    var restoring by rememberSaveable { mutableStateOf(false) }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { if (it != null) { restoring = false; target = it.toString() } }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) { restoring = true; target = it.toString() } }
    Caption("Sauvegarde")
    Text("Pour changer de téléphone sans perdre tes discussions. Le fichier est chiffré avec ton mot de passe. Les modèles et les jetons n’y sont pas.",
        style = fonts.bodySmall, color = colors.onSurfaceVariant)
    OptionRow(Glyph.DOWNLOAD, "Créer une sauvegarde", "Discussions, photos, documents, mémoire et réglages") {
        if (!state.busy) create.launch("minot-" + SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date()) + ".minot")
    }
    OptionRow(Glyph.REFRESH, "Restaurer une sauvegarde", "Complète ce qui est déjà sur ce téléphone") { if (!state.busy) open.launch(arrayOf("*/*")) }
    state.message?.let {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (state.busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            Text(it, style = fonts.bodyMedium, color = if (state.failed) colors.error else colors.secondary)
        }
    }
    target?.let { uri ->
        var password by remember { mutableStateOf("") }
        var again by remember { mutableStateOf("") }
        val ready = if (restoring) password.isNotEmpty() else password.length >= 8 && password == again
        AlertDialog(onDismissRequest = { target = null }, containerColor = colors.surface, title = { Text(if (restoring) "Mot de passe de la sauvegarde" else "Protéger la sauvegarde", style = fonts.headlineSmall) }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!restoring) Text("8 caractères au minimum. Sans lui, personne ne peut ouvrir le fichier, pas même toi.", style = fonts.bodyMedium)
                Secret(password, "Mot de passe") { password = it }
                if (!restoring) Secret(again, "Encore une fois") { again = it }
                if (!restoring && again.isNotEmpty() && again != password) Text("Les deux mots de passe diffèrent.", style = fonts.bodySmall, color = colors.error)
            }
        }, confirmButton = { TextButton(enabled = ready, onClick = {
            if (restoring) app.backups.restore(Uri.parse(uri), password) else app.backups.export(Uri.parse(uri), password)
            target = null
        }) { Text(if (restoring) "Restaurer" else "Enregistrer") } }, dismissButton = { TextButton(onClick = { target = null }) { Text("Annuler") } })
    }
}

@Composable
private fun Secret(value: String, label: String, change: (String) -> Unit) = OutlinedTextField(value, change, singleLine = true, label = { Text(label) },
    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false))
