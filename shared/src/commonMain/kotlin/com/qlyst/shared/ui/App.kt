package com.qlyst.shared.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.qlyst.shared.ShowClient
import com.qlyst.shared.ShowRuntime

/** Ganze App mit eigener Tab-Leiste (Android). iOS nimmt [LiveTab] und [SettingsTab] einzeln. */
@Composable
fun QLystApp(runtime: ShowRuntime) = QLystTheme {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val focus by runtime.client.focusRequest.collectAsState()
    LaunchedEffect(focus) { if (focus != null) tab = 0 }

    Column(Modifier.fillMaxSize().background(Color.Black)) {
        Box(Modifier.weight(1f)) {
            if (tab == 0) LiveOrLogin(runtime) else SettingsScreen(runtime)
        }
        Row(Modifier.fillMaxWidth().background(Color(0xFF111113)).navigationBarsPadding()) {
            TabItem("Live", Icons.live, tab == 0, Modifier.weight(1f)) { tab = 0 }
            TabItem("Einstellungen", Icons.settings, tab == 1, Modifier.weight(1f)) { tab = 1 }
        }
    }
}

@Composable
fun LiveTab(runtime: ShowRuntime) = QLystTheme { LiveOrLogin(runtime) }

@Composable
fun SettingsTab(runtime: ShowRuntime) = QLystTheme { SettingsScreen(runtime) }

@Composable
private fun LiveOrLogin(runtime: ShowRuntime) {
    val isGated by runtime.client.isGated.collectAsState()
    val viewer by runtime.client.viewer.collectAsState()
    if (ShowClient.needsLogin(isGated, viewer)) LoginScreen(runtime.client) else LiveScreen(runtime)
}

@Composable
private fun TabItem(label: String, icon: ImageVector, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val color = if (selected) Colors.orange else Colors.secondary
    Column(
        modifier
            .selectable(selected, role = Role.Tab, onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(icon, null, Modifier.size(24.dp), tint = color)
        Label(label, 11, color = color)
    }
}
