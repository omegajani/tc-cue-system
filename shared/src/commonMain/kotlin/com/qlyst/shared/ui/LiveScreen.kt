package com.qlyst.shared.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qlyst.shared.Checklist
import com.qlyst.shared.ChecklistItem
import com.qlyst.shared.ConnectionState
import com.qlyst.shared.Cue
import com.qlyst.shared.Keys
import com.qlyst.shared.Show
import com.qlyst.shared.ShowClient
import com.qlyst.shared.ShowPosition
import com.qlyst.shared.ShowRuntime
import com.qlyst.shared.Timecode
import kotlin.math.ceil
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

@Composable
internal fun LiveScreen(runtime: ShowRuntime) {
    val client = runtime.client
    val currentCue by client.currentCue.collectAsState()
    var previewId by remember { mutableStateOf<String?>(null) }
    val flash = remember { Animatable(0f) }

    LaunchedEffect(client) {
        client.currentCue.map { it?.id }.distinctUntilChanged().drop(1).collect { id ->
            previewId = null
            if (id != null && client.store.bool(Keys.FLASH) ?: true) {
                launch {
                    flash.snapTo(0.85f)
                    flash.animateTo(0f, tween(500, easing = LinearOutSlowInEasing))
                }
            }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.linearGradient(listOf(Color(0xFF141419), Color.Black))),
    ) {
        Column(
            Modifier
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .padding(horizontal = 12.dp),
        ) {
            StatusBar(client)
            ListeningBar(runtime)
            PositionHeader(client)
            FocusStage(client, currentCue, previewId)
            Queue(client, currentCue) { previewId = it }
        }
        Box(Modifier.fillMaxSize().drawBehind { if (flash.value > 0f) drawRect(Color.White, alpha = flash.value) })
    }
}

@Composable
private fun StatusBar(client: ShowClient) {
    val connection by client.connection.collectAsState()
    val viewer by client.viewer.collectAsState()
    val show by client.activeShow.collectAsState()
    val (color, text) = when (connection) {
        ConnectionState.CONNECTED -> Colors.green to (viewer.label ?: "Verbunden")
        ConnectionState.CONNECTING -> Colors.yellow to "Verbinde..."
        ConnectionState.DISCONNECTED -> Colors.red to "Getrennt"
    }
    Row(
        Modifier.fillMaxWidth().padding(vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).background(color, CircleShape))
        Label(text, 11, weight = FontWeight.Medium, color = color, maxLines = 1)
        Label(
            show?.name ?: "Keine Show", 10, Modifier.weight(1f), weight = FontWeight.Medium,
            color = Colors.secondary, maxLines = 1, tracking = 0.8, align = TextAlign.End,
        )
    }
}

// MARK: Position und Timecode

@Composable
private fun PositionHeader(client: ShowClient) {
    val position by client.currentPosition.collectAsState()
    Box(
        Modifier
            .padding(bottom = 10.dp)
            .fillMaxWidth()
            .height(138.dp)
            .clip(RoundedCornerShape(24.dp))
            .card(24.dp, border = Color.White.copy(alpha = 0.18f)),
    ) {
        PositionProgress(client, position)
        Column(Modifier.fillMaxSize().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label(
                    position?.name ?: "Keine Position aktiv", 14, Modifier.weight(1f),
                    weight = FontWeight.SemiBold, maxLines = 1,
                )
                position?.let {
                    val second by rememberSecond(client)
                    val rest = (ceil(Timecode.seconds(it.endTc)).toInt() - second).coerceAtLeast(0)
                    Mono("noch ${Timecode.duration(rest)}", 10, color = Colors.blue)
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { RunningTimecode(client) }
        }
    }
}

/** Eigene Funktion, damit 25-mal pro Sekunde nur diese Zeile neu gezeichnet wird. */
@Composable
private fun RunningTimecode(client: ShowClient) {
    val tc by client.currentTc.collectAsState()
    BasicText(
        tc,
        style = TextStyle(
            color = Color.White, fontWeight = FontWeight.SemiBold,
            fontFamily = FontFamily.Monospace, textAlign = TextAlign.Center,
        ),
        maxLines = 1, softWrap = false,
        autoSize = TextAutoSize.StepBased(minFontSize = 20.sp, maxFontSize = 40.sp, stepSize = 1.sp),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun PositionProgress(client: ShowClient, position: ShowPosition?) {
    if (position == null) return
    val tc = client.currentTc.collectAsState()
    val start = Timecode.seconds(position.startTc)
    val length = (Timecode.seconds(position.endTc) - start).coerceAtLeast(0.001)
    Box(
        Modifier.fillMaxSize().drawBehind {
            val progress = ((Timecode.seconds(tc.value) - start) / length).coerceIn(0.0, 1.0).toFloat()
            val filled = size.width * progress
            if (filled <= 0f) return@drawBehind
            drawRect(
                Brush.horizontalGradient(listOf(Colors.blue.copy(alpha = 0.46f), Colors.blue.copy(alpha = 0.12f)), endX = filled),
                size = Size(filled, size.height),
            )
        },
    )
}

/** Laufende Sekunde. Für alles, was nicht jedes Bild neu gezeichnet werden muss. */
@Composable
private fun rememberSecond(client: ShowClient) = remember(client) {
    client.currentTc.map { Timecode.seconds(it).toInt() }.distinctUntilChanged()
}.collectAsState(Timecode.seconds(client.currentTc.value).toInt())

// MARK: Großer Cue

@Composable
private fun FocusStage(client: ShowClient, currentCue: Cue?, previewId: String?) {
    val nextCue by client.nextCue.collectAsState()
    val show by client.activeShow.collectAsState()
    val viewer by client.viewer.collectAsState()
    val preview = previewId?.let { id -> show?.cues?.firstOrNull { it.id == id } }
    val cue = preview ?: currentCue ?: nextCue
    val color = cue?.uiColor ?: Colors.secondary

    Column(
        Modifier
            .padding(bottom = 10.dp)
            .fillMaxWidth()
            .card(22.dp, border = (cue?.uiColor ?: Color.White).copy(alpha = if (preview != null) 0.8f else 0.42f))
            .padding(16.dp)
            .heightIn(min = 118.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Label(
                if (preview != null) "VORSCHAU" else if (currentCue == null) "ALS NÄCHSTES" else "AKTUELLER CUE",
                9, Modifier.weight(1f), weight = FontWeight.Bold, color = color, tracking = 1.1,
            )
            Mono(cue?.tc ?: Timecode.NONE, 11, weight = FontWeight.SemiBold, color = color)
        }
        if (cue == null) {
            Label(
                viewer.label?.let { "Keine Cues für $it" } ?: "Keine Cues geladen",
                18, weight = FontWeight.SemiBold, color = Colors.secondary,
            )
        } else {
            show?.positionAt(cue)?.let {
                Label(it.name, 10, weight = FontWeight.SemiBold, color = Colors.secondary, maxLines = 1)
            }
            Label(cue.title, 21, weight = FontWeight.SemiBold, maxLines = 2)
            if (cue.message.isNotEmpty()) Label(cue.message, 13, color = Color.White.copy(alpha = 0.72f), maxLines = 3)
        }
    }
}

private fun Show.positionAt(cue: Cue): ShowPosition? {
    val seconds = Timecode.seconds(cue.tc)
    return positions
        .filter { seconds >= Timecode.seconds(it.startTc) && seconds <= Timecode.seconds(it.endTc) }
        .maxByOrNull { Timecode.seconds(it.startTc) }
}

// MARK: Liste

private sealed interface Entry {
    val key: String

    data class OfCue(val cue: Cue) : Entry { override val key = cueKey(cue.id) }
    data class OfChecklist(val checklist: Checklist) : Entry { override val key = checklistKey(checklist.id) }
}

private fun cueKey(id: String) = "cue-$id"
private fun checklistKey(id: String) = "checklist-$id"

/** Aufgabenlisten stehen dort in der Reihe, wo sie fällig werden. */
private fun entries(show: Show?, allCues: List<Cue>): List<Entry> {
    fun place(checklist: Checklist): Double = when (checklist.trigger.type) {
        "before-first-cue" -> -2.0
        "time" -> -1.0
        "after-cue" -> allCues.firstOrNull { it.id == checklist.trigger.cueId }
            ?.let { Timecode.seconds(it.tc) + 0.0001 } ?: Double.MAX_VALUE
        else -> Double.MAX_VALUE
    }
    val cues = show?.cues.orEmpty().map { Timecode.seconds(it.tc) to Entry.OfCue(it) }
    val lists = show?.checklists.orEmpty().map { place(it) to Entry.OfChecklist(it) }
    return (cues + lists).sortedBy { it.first }.map { it.second }
}

@Composable
private fun Queue(client: ShowClient, currentCue: Cue?, onPreview: (String?) -> Unit) {
    val show by client.activeShow.collectAsState()
    val nextCue by client.nextCue.collectAsState()
    val focus by client.focusRequest.collectAsState()
    val entries = remember(show) { entries(show, client.allCues) }
    var expanded by remember { mutableStateOf(emptySet<String>()) }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var reset by remember { mutableStateOf<Job?>(null) }

    fun index(key: String) = entries.indexOfFirst { it.key == key }.takeIf { it >= 0 }
    fun resetAfter(millis: Long) {
        reset?.cancel()
        reset = scope.launch { delay(millis); onPreview(null) }
    }

    // Mit der Show mitlaufen
    val target = (currentCue ?: nextCue)?.id
    LaunchedEffect(target, show?.id) {
        val index = target?.let { index(cueKey(it)) } ?: return@LaunchedEffect
        if (list.layoutInfo.totalItemsCount == 0) list.scrollToItem(index) else list.animateScrollToItem(index)
    }

    // Tipp auf das Banner: zur fälligen Aufgabenliste springen und sie aufklappen, sonst zum
    // aktuellen Cue. Bleibt vorgemerkt, bis die Show geladen ist.
    LaunchedEffect(focus, show?.id) {
        val request = focus ?: return@LaunchedEffect
        if (show == null) return@LaunchedEffect
        val checklist = show?.checklists?.firstOrNull { it.id == request }
        if (checklist != null) expanded += checklist.id
        (checklist?.let { index(checklistKey(it.id)) } ?: target?.let { index(cueKey(it)) })?.let { list.animateScrollToItem(it) }
        client.focusRequest.value = null
    }

    LazyColumn(
        Modifier.fillMaxWidth().fillMaxHeight(),
        state = list,
        contentPadding = PaddingValues(bottom = 100.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(entries, key = { it.key }) { entry ->
            when (entry) {
                is Entry.OfCue -> CueRow(
                    client, entry.cue, show?.positionAt(entry.cue)?.name,
                    isCurrent = entry.cue.id == currentCue?.id, isNext = entry.cue.id == nextCue?.id,
                    onTap = { onPreview(entry.cue.id); resetAfter(2_500) },
                    onHold = { reset?.cancel(); onPreview(entry.cue.id) },
                    onRelease = { resetAfter(500) },
                )
                is Entry.OfChecklist -> {
                    val id = entry.checklist.id
                    ChecklistRow(
                        entry.checklist, triggerLabel(entry.checklist, client.allCues), id in expanded,
                        onToggle = { expanded = if (id in expanded) expanded - id else expanded + id },
                        onCheck = { item -> scope.launch { client.setChecklistItem(id, item.id, !item.checked) } },
                    )
                }
            }
        }
    }
}

/** Spalte mit Timecode: wächst mit der im System eingestellten Schriftgröße. */
private val leadingWidth: Dp
    @Composable get() = with(LocalDensity.current) { 9.sp.toDp() * 10 }

@Composable
private fun CueRow(
    client: ShowClient, cue: Cue, position: String?, isCurrent: Boolean, isNext: Boolean,
    onTap: () -> Unit, onHold: () -> Unit, onRelease: () -> Unit,
) {
    val second by rememberSecond(client)
    val start = remember(cue.tc) { Timecode.seconds(cue.tc) }
    val isPast = start < second && !isCurrent
    val color = cue.uiColor

    Row(
        Modifier
            .alpha(if (isPast) 0.34f else if (isNext) 0.94f else if (isCurrent) 1f else 0.7f)
            .fillMaxWidth()
            .card(18.dp, border = if (isCurrent) color.copy(alpha = 0.75f) else Color.White.copy(alpha = 0.08f))
            .pointerInput(cue.id) {
                var isHolding = false
                detectTapGestures(
                    onLongPress = { isHolding = true; onHold() },
                    onPress = {
                        tryAwaitRelease()
                        if (isHolding) onRelease()
                        isHolding = false
                    },
                    onTap = { onTap() },
                )
            }
            .semantics { onClick("Vorschau") { onTap(); true } }
            .padding(horizontal = 13.dp, vertical = 11.dp),
        horizontalArrangement = Arrangement.spacedBy(11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.width(leadingWidth), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Label(
                if (isCurrent) "AKTUELL" else if (isNext) "ALS NÄCHSTES" else " ",
                8, weight = FontWeight.Bold, color = color, maxLines = 1, tracking = 0.7,
            )
            Mono(
                cue.tc, if (isCurrent) 12 else 10, weight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                color = if (isCurrent) color else Colors.secondary,
            )
        }
        Box(Modifier.size(if (isCurrent) 11.dp else 8.dp).background(color, CircleShape))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(if (isCurrent) 6.dp else 3.dp)) {
            position?.let {
                Label(
                    it, 9, weight = FontWeight.SemiBold, maxLines = 1,
                    color = if (isCurrent) color.copy(alpha = 0.9f) else Colors.secondary,
                )
            }
            Label(
                cue.title, 14, weight = FontWeight.SemiBold, maxLines = 2,
                color = Color.White.copy(alpha = if (isCurrent) 1f else 0.76f),
            )
        }
        if (isNext) {
            val rest = (ceil(start).toInt() - second).coerceAtLeast(0)
            Mono("in ${Timecode.duration(rest)}", 10, weight = FontWeight.Bold, color = color)
        }
    }
}

// MARK: Aufgabenlisten

private fun triggerLabel(checklist: Checklist, allCues: List<Cue>): String = when (checklist.trigger.type) {
    "before-first-cue" -> "Vor erstem Cue"
    "time" -> "Um ${checklist.trigger.time ?: "--:--"}"
    "after-cue" -> "Nach ${allCues.firstOrNull { it.id == checklist.trigger.cueId }?.title ?: "Cue"}"
    else -> "Aufgabenliste"
}

@Composable
private fun ChecklistRow(
    checklist: Checklist, trigger: String, isExpanded: Boolean,
    onToggle: () -> Unit, onCheck: (ChecklistItem) -> Unit,
) {
    val isDone = checklist.isComplete
    val color = if (isDone) Colors.green else Colors.teal
    Column(
        Modifier
            .clip(RoundedCornerShape(18.dp))
            .fillMaxWidth()
            .card(18.dp, fill = color.copy(alpha = 0.08f), border = color.copy(alpha = 0.2f)),
    ) {
        Row(
            Modifier.clickable(role = Role.Button, onClick = onToggle).padding(13.dp),
            horizontalArrangement = Arrangement.spacedBy(11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.width(leadingWidth), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Label("AUFGABENLISTE", 8, weight = FontWeight.Bold, color = Colors.teal, tracking = 0.7, maxLines = 1)
                Label(trigger, 9, weight = FontWeight.Medium, color = Colors.secondary, maxLines = 2)
            }
            Box(Modifier.size(8.dp).background(color, CircleShape))
            Label(checklist.title, 13, Modifier.weight(1f), weight = FontWeight.SemiBold, color = color.copy(alpha = 0.86f))
            Label(
                if (isDone) "Erledigt" else "${checklist.items.size} Punkte",
                9, weight = FontWeight.SemiBold, color = Colors.secondary,
            )
            Icon(Icons.expand, null, Modifier.size(18.dp).rotate(if (isExpanded) 180f else 0f), tint = Colors.secondary)
        }
        AnimatedVisibility(isExpanded) {
            Column(
                Modifier.padding(start = 13.dp, end = 13.dp, bottom = 13.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                checklist.items.forEach { item -> ChecklistItemRow(item) { onCheck(item) } }
            }
        }
    }
}

@Composable
private fun ChecklistItemRow(item: ChecklistItem, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color.White.copy(alpha = if (item.checked) 0.018f else 0.045f))
            .clickable(role = Role.Checkbox, onClick = onClick)
            .heightIn(min = 44.dp)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (item.checked) Icons.checked else Icons.unchecked, if (item.checked) "Erledigt" else "Offen",
            Modifier.size(21.dp), tint = if (item.checked) Colors.green else Colors.teal,
        )
        Label(
            item.text, 12, Modifier.weight(1f), strike = item.checked,
            color = if (item.checked) Colors.secondary else Color.White.copy(alpha = 0.88f),
        )
    }
}
