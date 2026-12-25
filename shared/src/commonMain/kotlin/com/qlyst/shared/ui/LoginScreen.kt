package com.qlyst.shared.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qlyst.shared.Access
import com.qlyst.shared.ShowClient
import kotlinx.coroutines.launch

/**
 * Anmeldung wie in der Web-App: Das Passwort bestimmt Admin, Meister oder Gewerk. Beim
 * Positions-Passwort folgt die Wahl der Position.
 */
@Composable
internal fun LoginScreen(client: ShowClient) {
    val access by client.access.collectAsState()
    Column(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .safeDrawingPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 28.dp, vertical = 90.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(22.dp, Alignment.CenterVertically),
    ) {
        val current = access
        if (current == null) {
            Text(
                buildAnnotatedString {
                    append("Q")
                    withStyle(SpanStyle(color = Colors.orange)) { append("Lyst") }
                },
                Modifier.clearAndSetSemantics { contentDescription = "QLyst" },
                fontSize = 38.sp, fontWeight = FontWeight.SemiBold,
            )
            PasswordStep(client)
        } else {
            Label(current.label, 26, weight = FontWeight.SemiBold)
            PositionStep(client, current)
        }
    }
}

@Composable
private fun PasswordStep(client: ShowClient) {
    // Bewusst nicht rememberSaveable: Das Passwort soll nicht im gesicherten Zustand landen
    val password = remember { TextFieldState() }
    var error by remember { mutableStateOf<String?>(null) }
    var isBusy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun submit() {
        if (password.text.isEmpty() || isBusy) return
        isBusy = true
        error = null
        scope.launch {
            error = client.login(password.text.toString())
            password.clearText()
            isBusy = false
        }
    }

    val style = LocalTextStyle.current.copy(textAlign = TextAlign.Center, fontSize = 17.sp)
    BasicSecureTextField(
        password,
        Modifier.fillMaxWidth().semantics { contentDescription = "Passwort" },
        textStyle = style,
        cursorBrush = SolidColor(Colors.orange),
        keyboardOptions = KeyboardOptions(
            autoCorrectEnabled = false, keyboardType = KeyboardType.Password, imeAction = ImeAction.Go,
        ),
        onKeyboardAction = { submit() },
        decorator = { field ->
            Box(
                Modifier.background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(14.dp)).padding(vertical = 15.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (password.text.isEmpty()) Text("Passwort", style = style, color = Colors.secondary)
                field()
            }
        },
    )
    error?.let { Label(it, 13, color = Colors.red) }
    Button(::submit, Modifier.fillMaxWidth(), enabled = password.text.isNotEmpty() && !isBusy) {
        Label(if (isBusy) "Prüfe…" else "Weiter", 16, weight = FontWeight.SemiBold, color = LocalContentColor.current)
    }
}

@Composable
private fun PositionStep(client: ShowClient, access: Access) {
    // Liste neu lesen, wenn der Server andere Positionen meldet
    val known by client.gewerkPositions.collectAsState()
    val positions = remember(known, access) { client.positions(access.gewerk) }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Label("Welche Position?", 13, color = Colors.secondary)
        positions.forEach { position ->
            FilledTonalButton({ client.choose(access.gewerk ?: "", position) }, Modifier.fillMaxWidth()) {
                Label(position, 16, Modifier.padding(vertical = 4.dp), color = Colors.orange)
            }
        }
        TextButton(client::logout) { Label("Anderes Passwort", 13, color = Colors.orange) }
    }
}
