package com.tccue.app

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.qlyst.shared.Banner
import com.qlyst.shared.Cue
import com.qlyst.shared.Show
import com.qlyst.shared.Timecode

/**
 * Das Banner und die Cue-Meldungen. Ab Android 16 ist das Banner ein Live-Update: oben auf dem
 * Sperrbildschirm und als Chip in der Statusleiste, bei Samsung in der Now Bar. Darunter ist
 * es eine normale laufende Mitteilung.
 */
class Notifier(private val context: Context) {
    private val manager = NotificationManagerCompat.from(context)

    val isAllowed: Boolean get() = manager.areNotificationsEnabled()

    init {
        manager.createNotificationChannelsCompat(
            listOf(
                NotificationChannelCompat.Builder(BANNER, NotificationManager.IMPORTANCE_DEFAULT)
                    .setName("Mithören").setDescription("Banner mit aktuellem und nächstem Cue")
                    .setSound(null, null).setVibrationEnabled(false).build(),
                // Vibriert wird von der App selbst, kräftiger und auch bei stummem Handy
                NotificationChannelCompat.Builder(CUES, NotificationManager.IMPORTANCE_HIGH)
                    .setName("Cues").setDescription("Meldung, wenn einer deiner Cues kommt")
                    .setVibrationEnabled(false).build(),
            ),
        )
        // Kanal der alten App
        manager.deleteNotificationChannel("live_cue")
    }

    fun show(banner: Banner) = post(BANNER_ID, build(banner))
    fun hideBanner() = manager.cancel(BANNER_ID)

    fun build(banner: Banner): Notification {
        val color = color(banner.cue?.color)
        val task = banner.task
        val item = task?.items?.firstOrNull { !it.checked }
        val next = banner.next?.let { "Danach: ${it.title} · ${shortTc(it.tc)}" } ?: "Kein weiterer Cue"

        val builder = NotificationCompat.Builder(context, BANNER)
            .setSmallIcon(R.drawable.ic_stat_qlyst)
            .setContentTitle(banner.cue?.title?.ifEmpty { null } ?: "Kein Cue")
            .setContentText(if (item == null) next else "Aufgabe: ${item.text}")
            .setColor(color)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setRequestPromotedOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openApp(task?.id ?: ""))
            .setDeleteIntent(service(ListeningService.ACTION_STOP))

        val anchor = banner.tcAnchor
        if (anchor != null) {
            // Zählt von selbst weiter, ohne dass die App jede Sekunde etwas schicken muss
            builder.setWhen(anchor.toEpochMilliseconds()).setShowWhen(true).setUsesChronometer(true)
        } else {
            builder.setShowWhen(false).setSubText("Timecode ${banner.tc}").setShortCriticalText(shortTc(banner.tc))
        }

        progress(banner)?.let { builder.setStyle(it) }
        // „Beenden“ zuerst: Sonst rückt es nach dem letzten Haken unter den Finger
        builder.addAction(0, "Beenden", service(ListeningService.ACTION_STOP))
        if (task != null && item != null) {
            builder.addAction(0, "✓ ${item.text}", service(ListeningService.ACTION_CHECK, task.id, item.id))
        }
        return builder.build()
    }

    /** Die Show als Balken: je Cue ein Abschnitt in seiner Farbe. */
    private fun progress(banner: Banner): NotificationCompat.ProgressStyle? {
        val cues = banner.show?.cues.orEmpty().sortedBy { it.tc }
        if (cues.isEmpty()) return null
        val start = Timecode.seconds(cues.first().tc)
        // Dem letzten Cue noch eine Minute geben, damit der Balken nicht sofort voll ist
        val ends = cues.drop(1).map { Timecode.seconds(it.tc) } + (Timecode.seconds(cues.last().tc) + 60)
        val segments = cues.zip(ends) { cue, end ->
            NotificationCompat.ProgressStyle.Segment((end - Timecode.seconds(cue.tc)).toInt().coerceAtLeast(1))
                .setColor(color(cue.color))
        }
        return NotificationCompat.ProgressStyle()
            .setProgressSegments(segments)
            .setProgress((Timecode.seconds(banner.tc) - start).toInt().coerceIn(0, segments.sumOf { it.length }))
    }

    /** Ersetzt die Meldung des vorigen Cues, damit sich während der Show nichts ansammelt. */
    fun notifyCue(cue: Cue) = post(
        CUE_ID,
        NotificationCompat.Builder(context, CUES)
            .setSmallIcon(R.drawable.ic_stat_qlyst)
            .setContentTitle(cue.title)
            .setContentText(cue.message.ifEmpty { null })
            .setColor(color(cue.color))
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openApp(""))
            .setAutoCancel(true)
            .build(),
    )

    fun notifyStopped() = post(
        STOPPED_ID,
        NotificationCompat.Builder(context, CUES)
            .setSmallIcon(R.drawable.ic_stat_qlyst)
            .setContentTitle("QLyst hört nicht mehr mit")
            .setContentText("Geht es noch weiter? Dann App öffnen und Mithören neu starten.")
            .setContentIntent(openApp(""))
            .setAutoCancel(true)
            .build(),
    )

    fun clear() {
        manager.cancel(CUE_ID)
        manager.cancel(STOPPED_ID)
    }

    private fun post(id: Int, notification: Notification) {
        try {
            manager.notify(id, notification)
        } catch (_: SecurityException) {
            // Mitteilungen nicht erlaubt; die App weist in der Mithören-Leiste darauf hin
        }
    }

    private fun openApp(focus: String): PendingIntent = PendingIntent.getActivity(
        context, 0,
        Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_FOCUS, focus),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun service(action: String, checklist: String? = null, item: String? = null): PendingIntent =
        PendingIntent.getService(
            context, 0,
            Intent(context, ListeningService::class.java)
                .setAction(action)
                // Unterscheidet die Intents: Extras allein zählen für Android nicht als Unterschied
                .setData(Uri.fromParts("qlyst", "$checklist/$item", null))
                .putExtra(ListeningService.EXTRA_CHECKLIST, checklist)
                .putExtra(ListeningService.EXTRA_ITEM, item),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun shortTc(tc: String) = tc.substringBeforeLast(":")

    private fun color(hex: String?): Int = try {
        android.graphics.Color.parseColor(hex)
    } catch (_: Exception) {
        android.graphics.Color.parseColor("#F59E0B")
    }

    companion object {
        const val BANNER_ID = 1
        private const val CUE_ID = 2
        private const val STOPPED_ID = 3
        private const val BANNER = "mithoeren"
        private const val CUES = "cues"
    }
}
