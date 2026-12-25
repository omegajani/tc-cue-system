package com.tccue.app

import android.Manifest
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import com.qlyst.shared.ui.QLystApp
import kotlinx.coroutines.CompletableDeferred

class MainActivity : ComponentActivity() {
    private val app get() = application as QLystApplication

    private var answer: CompletableDeferred<Boolean>? = null
    private val permission = registerForActivityResult(RequestPermission()) { answer?.complete(it) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        app.runtime.start()
        if (savedInstanceState == null) openFocus(intent)
        setContent { QLystApp(app.runtime) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openFocus(intent)
    }

    override fun onStart() {
        super.onStart()
        app.platform.askForNotifications = {
            CompletableDeferred<Boolean>().also {
                answer = it
                permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }.await()
        }
        app.runtime.setInBackground(false)
    }

    override fun onStop() {
        app.platform.askForNotifications = null
        app.runtime.setInBackground(true)
        super.onStop()
    }

    /** Tipp auf das Banner: zur fälligen Aufgabenliste bzw. zum aktuellen Cue. */
    private fun openFocus(intent: Intent) {
        intent.getStringExtra(EXTRA_FOCUS)?.let { app.runtime.client.focusRequest.value = it }
    }

    companion object {
        const val EXTRA_FOCUS = "focus"
    }
}
