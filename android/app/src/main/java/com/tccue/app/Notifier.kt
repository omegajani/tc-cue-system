package com.tccue.app

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.text.TextPaint
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

/**
 * Das Banner und die Cue-Meldungen. Das Banner sieht aus wie die Live Activity auf dem iPhone.
 * Dafür ist es kein Live-Update von Android 16 (Chip in der Statusleiste, Now Bar): Die
 * erlauben keine eigene Gestaltung.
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
        val small = content(banner, R.layout.banner_small)
        val big = content(banner, R.layout.banner_big)
        return NotificationCompat.Builder(context, BANNER)
            .setSmallIcon(R.drawable.ic_stat_qlyst)
            // Für Uhren und Vorlesehilfen, die eigene Layouts nicht zeigen
            .setContentTitle(cueTitle(banner))
            .setContentText(banner.next?.let { "Danach: ${it.title} · ${shortTc(it.tc)}" } ?: "Kein weiterer Cue")
            .setCustomContentView(small)
            .setCustomBigContentView(big)
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            // Dunkle Karte wie auf dem iPhone; Android erlaubt das nur laufenden Diensten
            .setColor(BACKGROUND)
            .setColorized(true)
            .setShowWhen(false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openApp(banner.task?.id ?: ""))
            .setDeleteIntent(service(ListeningService.ACTION_STOP))
            .build()
    }

    private fun cueTitle(banner: Banner) = banner.cue?.title?.ifEmpty { null } ?: "Kein Cue"

    private fun content(banner: Banner, layout: Int) = RemoteViews(context.packageName, layout).apply {
        val color = color(banner.cue?.color)
        fun show(id: Int, visible: Boolean) = setViewVisibility(id, if (visible) View.VISIBLE else View.GONE)

        setTextViewText(R.id.cue_title, cueTitle(banner))
        setTextViewText(R.id.cue_tc, banner.cue?.let { shortTc(it.tc) } ?: "")
        setTextColor(R.id.cue_tc, color)

        setTextColor(R.id.next_label, color)
        show(R.id.next_label, banner.next != null)
        setTextViewText(R.id.next_title, banner.next?.title ?: "Kein weiterer Cue")
        setTextViewText(R.id.next_tc, banner.next?.let { shortTc(it.tc) } ?: "")

        val open = banner.task?.items.orEmpty().filter { !it.checked }
        val item = open.firstOrNull()
        show(R.id.task, item != null)
        if (item != null) {
            setOnClickPendingIntent(R.id.task, service(ListeningService.ACTION_CHECK, banner.task?.id, item.id))
            setContentDescription(R.id.task, "${item.text} abhaken")
        }

        val big = layout == R.layout.banner_big
        scrollTitle(
            cueTitle(banner), size = if (big) 19f else 16f,
            // Bildschirmbreite abzüglich Symbol, Rändern, Haken und Startzeit
            space = context.resources.configuration.screenWidthDp - (if (big) 132 else if (item != null) 220 else 168) -
                if (banner.cue == null) 0 else 8 + shortTc(banner.cue.tc).length * 8,
        )

        if (!big) return@apply
        if (item != null) {
            setTextViewText(R.id.task_text, item.text)
            setTextViewText(R.id.task_count, if (open.size == 1) "letzter Punkt" else "${open.size} offen")
        }
        setInt(R.id.bar, "setColorFilter", color)
        setTextViewText(R.id.status, "${if (banner.isTcRunning) "LIVE" else "TC"} · ${clock(banner.at)}")
        setTextColor(R.id.status, color)
        val anchor = banner.tcAnchor
        show(R.id.tc_running, anchor != null)
        show(R.id.tc_still, anchor == null)
        setTextViewText(R.id.tc_still, banner.tc.substringBeforeLast(":"))
        // Zählt von selbst weiter, ohne dass die App jede Sekunde etwas schicken muss
        if (anchor != null) {
            val sinceZero = System.currentTimeMillis() - anchor.toEpochMilliseconds()
            setChronometer(R.id.tc_running, SystemClock.elapsedRealtime() - sinceZero, null, true)
        }
        setOnClickPendingIntent(R.id.stop, service(ListeningService.ACTION_STOP))
    }

    /** Zu lange Titel laufen durch. Erst ab Android 12, darunter werden sie gekürzt. */
    private fun RemoteViews.scrollTitle(title: String, size: Float, space: Int) {
        val metrics = context.resources.displayMetrics
        val paint = TextPaint().apply {
            typeface = Typeface.DEFAULT_BOLD
            textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, size, metrics)
        }
        val scrolls = Build.VERSION.SDK_INT >= 31 && paint.measureText(title) > space * metrics.density
        setViewVisibility(R.id.cue_title, if (scrolls) View.GONE else View.VISIBLE)
        setViewVisibility(R.id.cue_scroll, if (scrolls) View.VISIBLE else View.GONE)
        if (Build.VERSION.SDK_INT < 31 || !scrolls) return
        val once = "$title     •     "
        setTextViewText(R.id.cue_scroll_text, once + once)
        setViewLayoutWidth(R.id.cue_scroll_step, paint.measureText(once), TypedValue.COMPLEX_UNIT_PX)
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

    /** Ohne Frames, Stunden nur wenn nötig. */
    private fun shortTc(tc: String) = tc.substringBeforeLast(":").removePrefix("00:")

    private fun color(hex: String?): Int = try {
        android.graphics.Color.parseColor(hex)
    } catch (_: Exception) {
        android.graphics.Color.parseColor("#F59E0B")
    }

    companion object {
        const val BANNER_ID = 1
        private const val BACKGROUND = 0xFF09090D.toInt()
        private const val CUE_ID = 2
        private const val STOPPED_ID = 3
        private const val BANNER = "mithoeren"
        private const val CUES = "cues"
    }
}
