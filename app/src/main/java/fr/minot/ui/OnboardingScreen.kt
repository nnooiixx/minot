package fr.minot.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.minot.R
import fr.minot.ui.theme.MinotPalette
import kotlinx.coroutines.launch

@Composable
fun OnboardingScreen(
    modelsViewModel: ModelsViewModel,
    onFinished: (openCatalog: Boolean) -> Unit,
) {
    val states by modelsViewModel.states.collectAsStateWithLifecycle()
    val pagerState = rememberPagerState(pageCount = { 3 })
    val scope = rememberCoroutineScope()
    val whisper = states.firstOrNull { it.model.id == "whisper-tiny" }
    val llm = states.firstOrNull { it.model.id == "qwen-06b" }
    val pack = listOfNotNull(whisper, llm)
    val packReady = pack.size == 2 && pack.all { it.downloaded }
    val packDownloading = pack.any { it.downloading }
    val packProgress = if (pack.isEmpty()) {
        0f
    } else {
        val total = pack.sumOf { it.model.sizeBytes }.toFloat()
        pack.sumOf { it.downloadedBytes }.toFloat() / total
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .safeDrawingPadding()
            .padding(horizontal = 24.dp, vertical = 18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MinotPixelMark(Modifier.size(28.dp))
            Spacer(Modifier.width(9.dp))
            Text("MINOT", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { onFinished(false) }) { Text("Passer") }
        }
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.weight(1f),
        ) { page ->
            when (page) {
                0 -> OnboardingWelcome()
                1 -> OnboardingPrivacy()
                else -> OnboardingSetup(
                    pack = pack,
                    progress = packProgress,
                    downloading = packDownloading,
                    ready = packReady,
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(3) { index ->
                    Box(
                        Modifier
                            .size(if (pagerState.currentPage == index) 10.dp else 7.dp)
                            .background(
                                if (pagerState.currentPage == index) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant
                                },
                                CircleShape,
                            ),
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            Button(
                onClick = {
                    when {
                        pagerState.currentPage < 2 -> scope.launch {
                            pagerState.animateScrollToPage(pagerState.currentPage + 1)
                        }
                        packReady -> onFinished(false)
                        else -> pack.forEach { state ->
                            if (!state.downloaded) {
                                modelsViewModel.download(state.model)
                            }
                        }
                    }
                },
                enabled = pagerState.currentPage < 2 || (pack.size == 2 && !packDownloading),
                shape = MaterialTheme.shapes.small,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
            ) {
                Text(
                    when {
                        pagerState.currentPage < 2 -> "Continuer"
                        packReady -> "C’est parti"
                        packDownloading -> "Installation…"
                        pack.size < 2 -> "Préparation…"
                        else -> "Installer le pack"
                    },
                )
            }
        }
        if (pagerState.currentPage == 2) {
            TextButton(
                onClick = { onFinished(true) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Je choisis mes modèles")
            }
        }
    }
}

@Composable
private fun OnboardingWelcome() {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        MinotPixelMark(Modifier.size(96.dp))
        Spacer(Modifier.height(24.dp))
        MinotPill(
            "IA PRIVÉE · ANDROID",
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        )
        Spacer(Modifier.height(18.dp))
        Text(
            "Ton IA de poche.\nRien d’autre.",
            style = MaterialTheme.typography.headlineLarge,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Spacer(Modifier.height(14.dp))
        Text(
            "Des notes vocales et un assistant qui restent sur ton téléphone. Simple par défaut, puissant quand tu veux.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun OnboardingPrivacy() {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            "Ton téléphone garde\nle contrôle.",
            style = MaterialTheme.typography.headlineLarge,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            "Pas de compte. Pas de cloud obligatoire. Juste toi et Minot.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(24.dp))
        OnboardingFeature(
            icon = R.drawable.ic_shield,
            title = "Privé par conception",
            text = "Tes enregistrements et tes conversations restent dans le stockage privé.",
        )
        Spacer(Modifier.height(10.dp))
        OnboardingFeature(
            icon = R.drawable.ic_mic,
            title = "Le micro seulement quand tu veux",
            text = "La permission est demandée au moment de la première note.",
        )
        Spacer(Modifier.height(10.dp))
        OnboardingFeature(
            icon = R.drawable.ic_models,
            title = "Des modèles à ton rythme",
            text = "Le réseau sert uniquement à télécharger ce que tu choisis.",
        )
    }
}

@Composable
private fun OnboardingFeature(
    icon: Int,
    title: String,
    text: String,
) {
    MinotCard {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(13.dp),
        ) {
            Icon(
                painterResource(icon),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(25.dp),
            )
            Column {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(
                    text,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun OnboardingSetup(
    pack: List<ModelUiState>,
    progress: Float,
    downloading: Boolean,
    ready: Boolean,
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            "Un pack pour\nbien démarrer.",
            style = MaterialTheme.typography.headlineLarge,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            "Deux modèles légers pour transcrire et discuter. Tu pourras explorer le catalogue ensuite.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(22.dp))
        MinotCard(containerColor = MaterialTheme.colorScheme.primaryContainer) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(13.dp),
            ) {
                Text("PACK ESSENTIEL", style = MaterialTheme.typography.labelSmall)
                pack.forEach { state ->
                    PackModelRow(state)
                }
                if (pack.isEmpty()) {
                    Text(
                        "Préparation du catalogue…",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                if (downloading || progress > 0f) {
                    LinearProgressIndicator(
                        progress = { progress.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    )
                    Text(
                        if (ready) "Tout est prêt" else "${(progress * 100).toInt()} % · téléchargement facultatif",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            "Tu peux aussi passer cette étape et utiliser Minot tout de suite.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PackModelRow(state: ModelUiState) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                painterResource(
                    if (state.model.role == fr.minot.ai.ModelRole.TRANSCRIPTION) {
                        R.drawable.ic_mic
                    } else {
                        R.drawable.ic_chat
                    },
                ),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(21.dp),
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(state.model.name, style = MaterialTheme.typography.titleSmall)
                Text(
                    formatBytes(state.model.sizeBytes),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                when {
                    state.downloaded -> "Prêt"
                    state.downloading -> "${state.progress} %"
                    else -> "À installer"
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        state.error?.let { error ->
            Text(
                error,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}
