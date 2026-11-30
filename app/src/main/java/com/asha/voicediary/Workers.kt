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
import com.asha.voicediary.ai.Ai
import com.asha.voicediary.ai.Extraction
import com.asha.voicediary.ai.GeminiExtractor
import com.asha.voicediary.data.PendingStatus
import com.asha.voicediary.data.PendingVisit
import com.asha.voicediary.logic.Forms
import com.asha.voicediary.logic.Pending
import com.asha.voicediary.voice.Net
import com.asha.voicediary.logic.Rules
import com.asha.voicediary.voice.Speech
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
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
        Workers.scheduleMorning(this) // sync is started when the screen opens (MainActivity), not here: this also runs inside the sync itself
    }
}

object Workers {
    const val CHANNEL = "visits"
    const val EXTRA_READ_PLAN = "read_plan"
    const val EXTRA_START_MIC = "start_mic"
    const val EXTRA_OPEN_PENDING = "open_pending"

    /** Runs when there is internet. A sync in progress is not cancelled: the new one waits its turn. */
    fun enqueueSync(ctx: Context) {
        val wm = WorkManager.getInstance(ctx)
        CoroutineScope(Dispatchers.IO).launch {
            val running = wm.getWorkInfosForUniqueWork("sync").get().any { it.state == WorkInfo.State.RUNNING }
            wm.enqueueUniqueWork(
                "sync", if (running) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<SyncWorker>()
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                    .build()
            )
        }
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

    /** Recordings are deleted after 7 days, with a day's warning; files no visit refers to are cleaned up too. */
    suspend fun expireAudio(ctx: Context) {
        val dao = AppDb.get(ctx).dao()
        val now = System.currentTimeMillis()
        var warned = 0
        dao.pendingNow().forEach { p ->
            when (Pending.expiry(p, now)) {
                Pending.Expiry.KEEP -> {}
                Pending.Expiry.WARN -> { dao.updatePending(p.copy(expiryWarnedAt = now)); warned++ }
                Pending.Expiry.DELETE -> { dao.updatePending(Pending.audioExpired(p)); Pending.deleteAudio(p) }
            }
        }
        if (warned > 0) notify(ctx, 3, "$warned recording kal hat jayegi. Visit poori karein.", EXTRA_OPEN_PENDING)
        val used = dao.pendingNow().map { it.audioPath }.toSet()
        listOf(Speech.PENDING_DIR, "audio").flatMap { File(ctx.filesDir, it).listFiles().orEmpty().toList() }
            .filter { it.absolutePath !in used && now - it.lastModified() > 86_400_000L }.forEach { it.delete() }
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

/**
 * When internet returns: transcribe each recording, fill its form with the same extraction, validation and matching as
 * a live visit, and work out what is left to ask. Nothing reaches the register here: she still confirms each visit.
 */
class SyncWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    private val dao = AppDb.get(ctx).dao()

    override suspend fun doWork(): Result {
        if (!Net.online(applicationContext)) return Result.retry()
        if (!Ai.available()) return Result.success()
        dao.resetInterrupted()
        val tried = mutableSetOf<Long>()
        var ready = 0; var later = false
        while (true) {
            val p = dao.pendingNow().firstOrNull { it.status == PendingStatus.RECORDED && it.id !in tried } ?: break
            tried += p.id
            val start = Pending.to(p, PendingStatus.TRANSCRIBING)
            dao.updatePending(start)
            val out = process(start)
            dao.finishSync(out)
            if (out.status == PendingStatus.RECORDED) later = true else ready++
        }
        if (ready > 0) {
            val open = dao.pendingNow().filter { it.status == PendingStatus.NEEDS_ANSWERS || it.status == PendingStatus.FAILED }
            val danger = open.any { p -> p.offlineAlertShown || Extraction.fromJson(p.extractedJson)?.let { x -> Rules.danger(x.form, x.values).any { Forms.rules[it]?.refer == true } } == true }
            if (open.isNotEmpty()) Workers.notify(applicationContext, 2, (if (danger) "⚠️ " else "") + "${open.size} visit${if (open.size > 1) "s" else ""} poori karni hain", Workers.EXTRA_OPEN_PENDING)
        }
        return if (later) Result.retry() else Result.success()
    }

    private suspend fun process(start: PendingVisit): PendingVisit {
        var p = start
        try {
            val text = Pending.redactHiv(transcribe(p))
            if (text.isBlank()) return Pending.failed(p)
            p = p.copy(transcript = text, transcribed = true)
            val patients = dao.patientsNow()
            val x = Ai.update(null, emptyMap(), text, patients, Pending.day(p))
            val patient = Rules.candidates(x.heardName, x.candidateIds, Forms.form(x.form), text, patients).singleOrNull()
            return Pending.needsAnswers(p, x, Pending.missing(x, patient, Pending.day(p).toEpochDay()))
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            // Network, free-tier limit or a bad reply: try again with backoff, then leave it to her. The recording is kept.
            return if (runAttemptCount >= 5) Pending.failed(p) else Pending.to(p, PendingStatus.RECORDED)
        }
    }

    /** Sarvam if its key is set, else Gemini, else the rough offline transcript. "" = she has to type it. */
    private suspend fun transcribe(p: PendingVisit): String = withContext(Dispatchers.IO) {
        val f = File(p.audioPath)
        if (p.transcribed || p.audioPath.isBlank() || !f.exists()) return@withContext p.transcript
        if (BuildConfig.SARVAM_API_KEY.isNotBlank() && p.durationSec < 30) // Sarvam's quick endpoint takes clips under 30 s
            runCatching { Speech.sarvam(f, Speech.LANGUAGE, emptyList()) }.getOrNull()?.takeIf { it.isNotBlank() }?.let { return@withContext it }
        if (GeminiExtractor.available()) try {
            GeminiExtractor.transcribe(f, Speech.mime(f)).takeIf { it.isNotBlank() }?.let { return@withContext it }
        } catch (e: IOException) { throw e } catch (e: CancellationException) { throw e } catch (e: Exception) { /* refused: use the offline text */ }
        p.transcript
    }
}

/** 8 AM: "Aaj 4 visit baaki hain". Tapping opens the app and reads the list aloud. */
class MorningWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result {
        Workers.expireAudio(applicationContext)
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
