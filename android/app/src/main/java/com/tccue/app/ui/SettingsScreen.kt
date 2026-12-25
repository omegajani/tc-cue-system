package com.tccue.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tccue.app.Access
import com.tccue.app.ConnectionState
import com.tccue.app.Cue
import com.tccue.app.Gewerk
import com.tccue.app.durationLabel
import com.tccue.app.Keys
import com.tccue.app.MasterData
import com.tccue.app.ShowClient
import com.tccue.app.ShowRuntime
import com.tccue.app.Store
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun SettingsScreen(runtime: ShowRuntime) {
    DisposableEffect(runtime) {
        runtime.platform.startDiscovery()
        onDispose { runtime.platform.stopDiscovery() }
    }
    Column(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        Label("Einstellungen", 30, weight = FontWeight.Bold)
        ServerSection(runtime)
        ViewerSection(runtime.client)
        Section("Cue-Feedback") {
            Toggle("Haptisches Feedback", runtime.client.store, Keys.HAPTICS, default = true)
            Divider()
            Toggle("Bildschirmflash", runtime.client.store, Keys.FLASH, default = true)
        }
        ListeningSection(runtime)
        StatusSection(runtime)
    }
}

@Composable
private fun ServerSection(runtime: ShowRuntime) {
    val client = runtime.client
    val servers by runtime.platform.servers.collectAsState()
    val field = remember { TextFieldState(runtime.server) }
    val address = field.text.toString()
    var result by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var isTesting by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val canUse = address.isNotBlank()

    LaunchedEffect(address) { result = null }

    fun connect(to: String) {
        focus.clearFocus()
        field.setTextAndPlaceCursorAtEnd(to.trim())
        client.store.set(Keys.SERVER, to.trim())
        client.connect(to)
    }

    Section("Server") {
        BasicTextField(
            field,
            Modifier.fillMaxWidth().semantics { contentDescription = "Server-Adresse" },
            textStyle = LocalTextStyle.current.copy(fontSize = 16.sp),
            lineLimits = TextFieldLineLimits.SingleLine,
            cursorBrush = SolidColor(Colors.orange),
            keyboardOptions = KeyboardOptions(
                autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go,
            ),
            onKeyboardAction = { if (canUse) connect(address) },
            decorator = { inner ->
                Box(Modifier.heightIn(min = 50.dp).padding(horizontal = 16.dp), contentAlignment = Alignment.CenterStart) {
                    if (address.isEmpty()) Text("192.168.1.10:3000", color = Colors.secondary, fontSize = 16.sp)
                    inner()
                }
            },
        )
        Divider()
        ActionRow("Verbinden", enabled = canUse) { connect(address) }
        Divider()
        ActionRow(if (isTesting) "Teste Verbindung..." else "Verbindung testen", enabled = canUse && !isTesting) {
            isTesting = true
            result = null
            scope.launch {
                val tc = client.testServer(address)
                result = if (tc == null) false to "Server nicht erreichbar" else true to "Server erreichbar - $tc"
                isTesting = false
            }
        }
        result?.let { (isOk, text) -> Note(text, if (isOk) Colors.green else Colors.red) }
    }

    if (servers.isNotEmpty()) {
        Section("Im Netzwerk gefunden") {
            servers.forEachIndexed { index, server ->
                if (index > 0) Divider()
                Column(
                    Modifier.fillMaxWidth().clickable(role = Role.Button) { connect(server.url) }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Label(server.name, 16)
                    Mono(server.url, 12, color = Colors.secondary)
                }
            }
        }
    }
}

@Composable
private fun ViewerSection(client: ShowClient) {
    val access by client.access.collectAsState()
    val gated by client.isGated.collectAsState()
    val viewer by client.viewer.collectAsState()
    val serverPositions by client.gewerkPositions.collectAsState()
    val isGated = gated == true

    Section(
        "Meine Cues",
        "Gilt für Live-Ansicht, Banner, Aufgaben und Alarm auf diesem Gerät. Cues ohne Gewerk sehen alle.",
    ) {
        val current = access
        if (isGated) {
            if (current != null) ValueRow("Angemeldet als", current.label)
            else Note("Nicht angemeldet. Passwort im Tab „Live“ eingeben.", Colors.secondary)
        }
        if (!isGated || current?.level == Access.Level.ADMIN) {
            if (isGated) Divider()
            PickerRow(
                "Gewerk", viewer.gewerk,
                listOf("" to "Alle") + Gewerk.all.map { it.id to it.label },
            ) { client.choose(it) }
        }
        if (viewer.gewerk.isNotEmpty() && (!isGated || current != null)) {
            val known = remember(viewer.gewerk, serverPositions) { client.positions(viewer.gewerk) }
            // Gewählte Position auch dann anbieten, wenn sie am Server entfernt wurde
            val positions = if (viewer.position.isEmpty() || viewer.position in known) known else known + viewer.position
            // Das Positions-Passwort gibt nur einzelne Positionen frei
            val all = if (isGated && current?.level == Access.Level.POSITION) emptyList() else listOf("" to "Alle")
            Divider()
            PickerRow("Position", viewer.position, all + positions.map { it to it }) { client.choose(viewer.gewerk, it) }
        }
        if (isGated && current != null) {
            Divider()
            ActionRow("Abmelden", color = Colors.red, onClick = client::logout)
        }
    }
}

@Composable
private fun ListeningSection(runtime: ShowRuntime) {
    val platform = runtime.platform
    val problem by platform.problem.collectAsState()
    var alertOn by remember { mutableStateOf(runtime.client.store.bool(Keys.CUE_ALERT) ?: false) }
    var isDenied by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val times = MasterData.current.listening

    LaunchedEffect(alertOn) { isDenied = alertOn && !platform.requestNotifications() }

    Section(
        "Beim Mithören",
        "Mithören startest und beendest du im Tab „Live“. Es endet auch, wenn du das Banner oder die App " +
            "wegwischst, und von selbst ${durationLabel(times.afterLastCue)} nach deinem letzten Cue, in Pausen nach ${durationLabel(times.pause)}, " +
            "spätestens nach ${durationLabel(times.maximum)}. „Bei Cue melden“ vibriert dreimal und zeigt eine Mitteilung.",
    ) {
        Toggle("Bei Cue melden", runtime.client.store, Keys.CUE_ALERT, default = false) { alertOn = it }
        if (isDenied) Note("Mitteilungen sind für QLyst ausgeschaltet. Bitte in den Android-Einstellungen erlauben.", Colors.red)
        if (alertOn) {
            Divider()
            ActionRow("Alarm testen (in 5 Sekunden)") {
                scope.launch {
                    delay(5.seconds)
                    platform.notifyCue(Cue("test", "00:00:00:00", "Testalarm", "So meldet sich ein Cue.", "#f59e0b"))
                    platform.alarm()
                }
            }
        }
        problem?.let {
            Divider()
            Box(Modifier.padding(vertical = 10.dp)) { ProblemHint(it) }
        }
    }
}

@Composable
private fun StatusSection(runtime: ShowRuntime) {
    val client = runtime.client
    val connection by client.connection.collectAsState()
    val error by client.lastError.collectAsState()
    Section("Status") {
        when (connection) {
            ConnectionState.CONNECTED -> ValueRow("Verbindung", "Verbunden", Colors.green)
            ConnectionState.CONNECTING -> ValueRow("Verbindung", "Verbindet...", Colors.yellow)
            ConnectionState.DISCONNECTED -> ValueRow("Verbindung", "Getrennt", Colors.red)
        }
        Divider()
        Row(rowModifier, verticalAlignment = Alignment.CenterVertically) {
            Label("Timecode", 16, Modifier.weight(1f))
            CurrentTimecode(client)
        }
        if (connection != ConnectionState.DISCONNECTED) {
            Divider()
            ActionRow("Verbindung trennen", color = Colors.red, onClick = runtime::disconnect)
        }
        error?.let { Note(it, Colors.red) }
    }
}

@Composable
private fun CurrentTimecode(client: ShowClient) {
    val tc by client.currentTc.collectAsState()
    Mono(tc, 15, color = Colors.secondary)
}

// MARK: Bausteine

private val rowModifier = Modifier.fillMaxWidth().heightIn(min = 50.dp).padding(horizontal = 16.dp)

@Composable
private fun Section(title: String, footer: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Label(title, 13, Modifier.padding(horizontal = 16.dp), weight = FontWeight.SemiBold, color = Colors.secondary)
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Colors.card), content = content)
        if (footer != null) Label(footer, 12, Modifier.padding(horizontal = 16.dp), color = Colors.secondary)
    }
}

@Composable
private fun Divider() = HorizontalDivider(Modifier.padding(start = 16.dp), color = Color.White.copy(alpha = 0.09f))

@Composable
private fun Note(text: String, color: Color) =
    Label(text, 12, Modifier.padding(horizontal = 16.dp, vertical = 10.dp), color = color)

@Composable
private fun ValueRow(title: String, value: String, color: Color = Colors.secondary) {
    Row(rowModifier, verticalAlignment = Alignment.CenterVertically) {
        Label(title, 16, Modifier.weight(1f))
        Label(value, 16, color = color)
    }
}

@Composable
private fun ActionRow(title: String, enabled: Boolean = true, color: Color = Colors.orange, onClick: () -> Unit) {
    Row(
        Modifier.clickable(enabled, role = Role.Button, onClick = onClick).then(rowModifier),
        verticalAlignment = Alignment.CenterVertically,
    ) { Label(title, 16, color = if (enabled) color else Colors.secondary) }
}

@Composable
private fun Toggle(title: String, store: Store, key: String, default: Boolean, onChange: (Boolean) -> Unit = {}) {
    var isOn by remember { mutableStateOf(store.bool(key) ?: default) }
    Row(
        Modifier.toggleable(isOn, role = Role.Switch) { isOn = it; store.set(key, it); onChange(it) }.then(rowModifier),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Label(title, 16, Modifier.weight(1f))
        Switch(isOn, null, colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = Colors.green))
    }
}

@Composable
private fun PickerRow(title: String, selected: String, options: List<Pair<String, String>>, onSelect: (String) -> Unit) {
    var isOpen by remember { mutableStateOf(false) }
    Row(
        Modifier.clickable(role = Role.DropdownList) { isOpen = true }.then(rowModifier),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Label(title, 16, Modifier.weight(1f))
        Box {
            Label(options.firstOrNull { it.first == selected }?.second ?: "Wählen", 16, color = Colors.orange)
            DropdownMenu(isOpen, { isOpen = false }, containerColor = Color(0xFF2A2A2F)) {
                options.forEach { (value, label) ->
                    DropdownMenuItem(
                        { Label(label, 16, color = if (value == selected) Colors.orange else Color.White) },
                        { isOpen = false; onSelect(value) },
                    )
                }
            }
        }
        Icon(Icons.expand, null, Modifier.size(20.dp), tint = Colors.orange)
    }
}
