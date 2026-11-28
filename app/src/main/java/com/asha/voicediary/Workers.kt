package com.asha.voicediary

import android.Manifest
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.*
import com.asha.voicediary.data.AppDb
import com.asha.voicediary.data.DemoData
import com.asha.voicediary.data.Visit
import com.asha.voicediary.logic.Rules
import com.asha.voicediary.voice.Speech
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Duration
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        com.asha.voicediary.logic.Forms.init(assets.open("asha-forms.json").bufferedReader().use { it.readText() })
        CoroutineScope(Dispatchers.IO).launch { DemoData.seedIfEmpty(AppDb.get(this@App).dao()) }
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(Workers.CHANNEL, "Aaj ke visit", NotificationManager.IMPORTANCE_DEFAULT)
        )
        Workers.scheduleMorning(this)
        Workers.enqueueSync(this)
    }
}

object Workers {
    const val CHANNEL = "visits"
    const val EXTRA_READ_PLAN = "read_plan"
    const val EXTRA_START_MIC = "start_mic"

    fun enqueueSync(ctx: Context) {
        WorkManager.getInstance(ctx).enqueueUniqueWork(
            "sync", ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
        )
    }

    fun scheduleMorning(ctx: Context) {
        val now = LocalDateTime.now()
        var next = now.toLocalDate().atTime(8, 0)
        if (!next.isAfter(now)) next = next.plusDays(1)
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
            "morning", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<MorningWorker>(24, TimeUnit.HOURS)
                .setInitialDelay(Duration.between(now, next).toMinutes(), TimeUnit.MINUTES)
                .build()
        )
    }

    /** Queued audio gets its transcript once internet is back. Returns the (possibly new) transcript. */
    suspend fun transcribeIfNeeded(v: Visit, language: String): String = withContext(Dispatchers.IO) {
        val path = v.audioPath
        if (v.transcript.isNotBlank() || path == null || BuildConfig.SARVAM_API_KEY.isBlank()) return@withContext v.transcript
        runCatching { Speech.sarvam(File(path), language, emptyList()) }.getOrDefault("")
    }

    fun notify(ctx: Context, id: Int, text: String, extra: String) {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            android.os.Build.VERSION.SDK_INT >= 33) return
        val tap = PendingIntent.getActivity(
            ctx, id, Intent(ctx, MainActivity::class.java).putExtra(extra, true).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        NotificationManagerCompat.from(ctx).notify(
            id, NotificationCompat.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_mic).setContentTitle("ASHA Voice Diary").setContentText(text)
                .setContentIntent(tap).setAutoCancel(true).build()
        )
    }
}

/** When internet returns: transcribe queued voice notes, then remind her to confirm them by voice. */
class SyncWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result {
        val dao = AppDb.get(applicationContext).dao()
        val lang = applicationContext.getSharedPreferences("asha", Context.MODE_PRIVATE).getString("lang", "hi-IN")!!
        val pending = dao.pending()
        pending.forEach { v ->
            val t = Workers.transcribeIfNeeded(v, lang)
            if (t != v.transcript) dao.save(v.copy(transcript = t))
        }
        if (pending.isNotEmpty())
            Workers.notify(applicationContext, 2, "${pending.size} visit confirm karne baaki hain", "confirm_pending")
        return Result.success()
    }
}

/** 8 AM: "Aaj 4 visit baaki hain". Tapping opens the app and reads the list aloud. */
class MorningWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result {
        val dao = AppDb.get(applicationContext).dao()
        val due = Rules.dueList(dao.patientsNow(), dao.visitsNow())
        if (due.isNotEmpty()) Workers.notify(applicationContext, 1, "Aaj ${due.size} visit baaki hain", Workers.EXTRA_READ_PLAN)
        return Result.success()
    }
}

/** Home-screen widget: just the mic button. */
class MicWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        val tap = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, MainActivity::class.java).putExtra(Workers.EXTRA_START_MIC, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val views = RemoteViews(ctx.packageName, R.layout.widget_mic).apply { setOnClickPendingIntent(R.id.widget_mic, tap) }
        mgr.updateAppWidget(ids, views)
    }
}
