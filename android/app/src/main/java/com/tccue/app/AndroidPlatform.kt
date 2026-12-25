package com.tccue.app

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.media.AudioAttributes
import android.provider.Settings
import com.qlyst.shared.Banner
import com.qlyst.shared.Cue
import com.qlyst.shared.Platform
import com.qlyst.shared.PlatformProblem
import com.qlyst.shared.PlatformTexts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** Android-Seite von [Platform]: Vordergrunddienst, Mitteilungen, Vibration, Suche im Netz. */
class AndroidPlatform(
    private val context: Context,
    private val scope: CoroutineScope,
    isServer: suspend (String) -> Boolean,
) : Platform {
    val notifier = Notifier(context)
    private val discovery = NsdDiscovery(context, scope, isServer)

    /** Von der sichtbaren Activity gesetzt, nur sie darf nach Freigaben fragen. */
    var askForNotifications: (suspend () -> Boolean)? = null
    private var hasAsked = false
    private var wasAllowed = notifier.isAllowed

    /** Für den Dienst: Er braucht beim Start sofort eine Mitteilung. */
    var banner: Banner? = null
        private set

    override val defaultServer = ""
    override val problem = MutableStateFlow<PlatformProblem?>(null)
    override val servers = discovery.servers
    override fun startDiscovery() = discovery.start()
    override fun stopDiscovery() = discovery.stop()

    override val texts = PlatformTexts(
        listeningHelp = ".",
        notificationsDenied = "Mitteilungen sind für QLyst ausgeschaltet. Bitte in den Android-Einstellungen erlauben.",
    )

    // Hintergrundbetrieb

    override fun keepRunning() {
        val started = ListeningService.isRunning || startService()
        if (!hasAsked && !notifier.isAllowed) {
            hasAsked = true
            scope.launch { requestNotifications() }
        }
        problem.value = if (started) missingPermission() else PlatformProblem(
            "Mithören läuft nur, solange die App offen ist. Bitte beenden und neu starten.", isError = true,
        )
    }

    private fun startService(): Boolean = try {
        // Nur bei geöffneter App möglich, und nur dann wird das Mithören gestartet
        context.startService(Intent(context, ListeningService::class.java)) != null
    } catch (_: IllegalStateException) {
        false
    }

    override fun stopRunning() {
        context.stopService(Intent(context, ListeningService::class.java))
        problem.value = null
        banner = null
        hasAsked = false
    }

    @SuppressLint("BatteryLife") // Ohne Play Store; der Nutzer entscheidet im Dialog des Systems
    private fun missingPermission(): PlatformProblem? = when {
        !notifier.isAllowed -> PlatformProblem(
            "Mitteilungen sind für QLyst ausgeschaltet. Ohne sie gibt es kein Banner.", isError = true, "Erlauben",
        ) { open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) }

        !context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName) ->
            PlatformProblem(
                "Das Akkusparen kann das Mithören bei gesperrtem Handy unterbrechen.", isError = false, "Ausnehmen",
            ) { open(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))) }

        else -> null
    }

    private fun open(intent: Intent) = context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    // Banner und Mitteilungen

    override fun showBanner(banner: Banner, changed: Boolean) {
        this.banner = banner
        // Beim ersten Mal kommt die Freigabe erst, wenn das Banner schon da sein sollte
        val justAllowed = notifier.isAllowed && !wasAllowed
        wasAllowed = notifier.isAllowed
        // Vorher zeigt der Dienst sie beim Start selbst an
        if ((changed || justAllowed) && ListeningService.isRunning) notifier.show(banner)
    }

    override fun hideBanner() = notifier.hideBanner()
    override fun notifyCue(cue: Cue) = notifier.notifyCue(cue)
    override fun notifyStopped() = notifier.notifyStopped()
    override fun clearNotifications() = notifier.clear()

    override suspend fun requestNotifications(): Boolean =
        notifier.isAllowed || (Build.VERSION.SDK_INT >= 33 && askForNotifications?.invoke() == true)

    // Vibration

    /** Als Alarm gekennzeichnet, damit es auch bei stummem Handy vibriert. */
    override fun alarm() {
        val effect = VibrationEffect.createWaveform(longArrayOf(0, 400, 300, 400, 300, 400), -1)
        if (Build.VERSION.SDK_INT >= 33) {
            vibrator.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(effect, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
        }
    }

    private val vibrator: Vibrator
        get() = if (Build.VERSION.SDK_INT >= 31) {
            context.getSystemService(VibratorManager::class.java).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }
}
