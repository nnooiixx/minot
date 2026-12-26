package fr.minot.ui

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.minot.R

private enum class MinotTab(val label: String, val icon: Int) {
    NOTES("Notes", R.drawable.ic_notes),
    CHAT("Assistant", R.drawable.ic_chat),
    MODELS("Modèles", R.drawable.ic_models),
}

@Composable
fun MinotApp() {
    val context = LocalContext.current
    val preferences = context.getSharedPreferences("minot_onboarding", Context.MODE_PRIVATE)
    var onboardingCompleted by rememberSaveable {
        mutableStateOf(preferences.getBoolean("completed", false))
    }
    var selectedTab by rememberSaveable { mutableStateOf(MinotTab.NOTES) }
    val modelsViewModel: ModelsViewModel = viewModel()
    val updateViewModel: AppUpdateViewModel = viewModel()
    val updateState by updateViewModel.state.collectAsStateWithLifecycle()

    if (!onboardingCompleted) {
        OnboardingScreen(
            modelsViewModel = modelsViewModel,
            onFinished = { openCatalog ->
                preferences.edit { putBoolean("completed", true) }
                onboardingCompleted = true
                if (openCatalog) {
                    selectedTab = MinotTab.MODELS
                }
            },
        )
    } else {
        Box(modifier = Modifier.fillMaxSize()) {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                bottomBar = {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp,
                    ) {
                        MinotTab.entries.forEach { tab ->
                            NavigationBarItem(
                                selected = selectedTab == tab,
                                onClick = { selectedTab = tab },
                                icon = {
                                    Icon(
                                        painterResource(tab.icon),
                                        contentDescription = tab.label,
                                        modifier = Modifier.size(22.dp),
                                    )
                                },
                                label = {
                                    Text(
                                        tab.label,
                                        style = MaterialTheme.typography.labelMedium,
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                            )
                        }
                    }
                },
            ) { padding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding),
                ) {
                    when (selectedTab) {
                        MinotTab.NOTES -> NotesScreen(
                            modelsViewModel = modelsViewModel,
                            onOpenModels = { selectedTab = MinotTab.MODELS },
                            onCheckUpdate = updateViewModel::checkNow,
                        )
                        MinotTab.CHAT -> ChatScreen(
                            modelsViewModel = modelsViewModel,
                            onOpenModels = { selectedTab = MinotTab.MODELS },
                        )
                        MinotTab.MODELS -> ModelsScreen(viewModel = modelsViewModel)
                    }
                }
            }
            AppUpdateDialog(
                state = updateState,
                onDismiss = updateViewModel::dismiss,
                onConfirm = updateViewModel::startUpdate,
                onCheck = updateViewModel::checkNow,
                onCancel = updateViewModel::cancelDownload,
            )
        }
    }
}
