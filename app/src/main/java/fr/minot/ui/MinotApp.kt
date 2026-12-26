package fr.minot.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

private enum class MinotTab(val label: String, val symbol: String) {
    NOTES("Notes", "●"),
    CHAT("Assistant", "✦"),
    MODELS("Modèles", "↓"),
}

@Composable
fun MinotApp() {
    var selectedTab by rememberSaveable { mutableStateOf(MinotTab.NOTES) }
    Scaffold(
        bottomBar = {
            NavigationBar {
                MinotTab.entries.forEach { tab ->
                    NavigationBarItem(
                        selected = selectedTab == tab,
                        onClick = { selectedTab = tab },
                        icon = { Text(tab.symbol) },
                        label = { Text(tab.label) },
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
                MinotTab.NOTES -> NotesScreen()
                MinotTab.CHAT -> ChatScreen()
                MinotTab.MODELS -> ModelsScreen()
            }
        }
    }
}
