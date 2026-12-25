package com.qlyst.shared.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.qlyst.shared.PlatformProblem
import com.qlyst.shared.ShowRuntime

/** Mithören an- und ausschalten. */
@Composable
internal fun ListeningBar(runtime: ShowRuntime) {
    val listening by runtime.listening.collectAsState()
    val problem by runtime.platform.problem.collectAsState()
    Column(Modifier.padding(bottom = 9.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (listening.isOn) {
            ListeningNow(listening.endsAt, runtime::stopListening)
            problem?.let { ProblemHint(it) }
        } else {
            StartButton(runtime)
        }
    }
}

private val shape = RoundedCornerShape(16.dp)

@Composable
private fun StartButton(runtime: ShowRuntime) {
    // Läuft schon Timecode, soll man das Starten nicht vergessen
    val urgent by runtime.isTimecodeRunning.collectAsState()
    val color = if (urgent) Color.Black else Color.White
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (urgent) Colors.orange else Color.White.copy(alpha = 0.1f))
            .clickable(role = Role.Button) { runtime.startListening() }
            .heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.ear, null, Modifier.size(19.dp), tint = color)
        Label(
            if (urgent) "Timecode läuft – Mithören starten" else "Mithören starten",
            14, weight = FontWeight.SemiBold, color = color,
        )
    }
}

@Composable
private fun ListeningNow(endsAt: String?, onStop: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(Colors.green.copy(alpha = 0.14f), shape)
            .heightIn(min = 48.dp)
            .padding(start = 14.dp, end = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.ear, null, Modifier.size(20.dp), tint = Colors.green)
        Column(Modifier.weight(1f)) {
            Label("Hört mit", 14, weight = FontWeight.SemiBold)
            if (endsAt != null) Label("Ohne Timecode bis $endsAt", 10, color = Colors.secondary)
        }
        PillButton("Beenden", onStop)
    }
}

@Composable
internal fun PillButton(text: String, onClick: () -> Unit) {
    Label(
        text, 13, weight = FontWeight.SemiBold,
        modifier = Modifier
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.14f))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    )
}

@Composable
internal fun ProblemHint(problem: PlatformProblem) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Label(problem.text, 11, Modifier.weight(1f), color = if (problem.isError) Colors.red else Colors.secondary)
        problem.action?.let { PillButton(it, problem.resolve) }
    }
}
