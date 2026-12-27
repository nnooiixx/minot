package fr.minot.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
fun AppUpdateDialog(
    state: AppUpdateUiState,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    onCheck: () -> Unit,
    onCancel: () -> Unit,
) {
    if (!state.showDialog) {
        return
    }
    val release = state.release
    AlertDialog(
        onDismissRequest = {
            if (state.status != UpdateStatus.DOWNLOADING) {
                onDismiss()
            }
        },
        icon = { Pixel(Sprite.COMPASS,Modifier.size(52.dp)) },
        title = {
            Text(
                when (state.status) {
                    UpdateStatus.CHECKING -> "Recherche de mise à jour"
                    UpdateStatus.UP_TO_DATE -> "Minot est à jour"
                    UpdateStatus.AVAILABLE -> if (release?.beta == true) "Nouvelle bêta disponible" else "Nouvelle version disponible"
                    UpdateStatus.NO_RELEASE -> "Aucune version publiée"
                    UpdateStatus.ERROR -> "Vérification impossible"
                    UpdateStatus.DOWNLOADING -> "Téléchargement de la mise à jour"
                    UpdateStatus.IDLE -> "Mise à jour de Minot"
                },
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when (state.status) {
                    UpdateStatus.CHECKING -> Text("Recherche sur GitHub…")
                    UpdateStatus.UP_TO_DATE -> Text(
                        "Version actuelle : ${state.currentVersion}\nGitHub : ${release?.tagName ?: "inconnue"}\n\nPour voir les versions de test, active « Proposer aussi les bêtas » dans les réglages.",
                    )
                    UpdateStatus.NO_RELEASE -> Text(
                        "Aucune version n’est encore publiée sur GitHub. Minot revérifiera automatiquement plus tard.",
                    )
                    UpdateStatus.ERROR -> Text(state.error ?: "Impossible de contacter GitHub.")
                    UpdateStatus.AVAILABLE, UpdateStatus.DOWNLOADING -> {
                        if (release == null) {
                            Text("Les informations de la nouvelle version sont indisponibles.")
                        } else {
                            Caption(release.tagName,colors.primary)
                            Text(release.title, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Version installée : ${state.currentVersion}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (release.beta) Text(
                                "Cette bêta s’installe à côté de Minot, avec ses propres données. Pour retrouver tes discussions, crée une sauvegarde dans Mémoire, puis restaure-la dans la bêta.",
                                style = MaterialTheme.typography.bodyMedium, color = colors.secondary,
                            )
                            if (release.notes.isNotBlank()) {
                                Text(
                                    release.notes.take(1_200),
                                    maxLines = 8,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                            release.asset?.let { asset ->
                                Text(
                                    "${asset.name} · ${formatBytes(asset.sizeBytes)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    UpdateStatus.IDLE -> Text("Recherche de la dernière version de Minot.")
                }
                if (state.status == UpdateStatus.DOWNLOADING) {
                    LinearProgressIndicator(
                        progress = { state.progress / 100f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    )
                    Text(
                        "${state.progress} % · garde Minot ouvert pendant le téléchargement",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (state.status != UpdateStatus.ERROR) {
                    state.error?.let { error ->
                        Text(
                            error,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        },
        confirmButton = {
            when (state.status) {
                UpdateStatus.AVAILABLE -> Button(onClick = onConfirm) {
                    Text(
                        if (release?.asset?.sha256 != null) {
                            if (release.beta) "Installer la bêta" else "Mettre à jour"
                        } else {
                            "Ouvrir GitHub"
                        },
                    )
                }
                UpdateStatus.ERROR -> TextButton(onClick = onCheck) { Text("Réessayer") }
                UpdateStatus.CHECKING -> TextButton(enabled = false, onClick = {}) {
                    Text("Recherche…")
                }
                else -> Unit
            }
        },
        dismissButton = {
            TextButton(
                onClick = if (state.status == UpdateStatus.DOWNLOADING) onCancel else onDismiss,
            ) {
                Text(
                    when (state.status) {
                        UpdateStatus.DOWNLOADING -> "Annuler"
                        UpdateStatus.AVAILABLE -> "Plus tard"
                        else -> "Fermer"
                    },
                )
            }
        },
    )
}
