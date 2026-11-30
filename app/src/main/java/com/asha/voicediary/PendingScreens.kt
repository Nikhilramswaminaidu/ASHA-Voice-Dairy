package com.asha.voicediary

import android.media.MediaPlayer
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.asha.voicediary.ai.Extraction
import com.asha.voicediary.data.PendingStatus
import com.asha.voicediary.data.PendingVisit
import com.asha.voicediary.logic.Forms
import com.asha.voicediary.ui.C
import com.asha.voicediary.ui.T
import com.asha.voicediary.ui.pressable
import kotlinx.coroutines.delay
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val whenFmt = DateTimeFormatter.ofPattern("d MMM, h:mm a", Locale.ENGLISH)
private fun recorded(p: PendingVisit) = Instant.ofEpochMilli(p.recordedAt).atZone(ZoneId.systemDefault()).format(whenFmt)

private fun title(vm: AppVm, p: PendingVisit, x: Extraction?): String {
    if (x?.form == "pregnancy_registration") x.values["woman_name"]?.let { return it }
    val options = x?.let { vm.pendingPatients(p, it) }.orEmpty()
    return if (options.isEmpty()) "नया मरीज़? / Naya patient?" else options.take(3).joinToString(" या ") { it.fullName } + if (options.size > 1) "?" else ""
}

/** Visits to finish: danger first, then oldest. */
@Composable
fun PendingListScreen(vm: AppVm) {
    val pending by vm.pending.collectAsState()
    val patients by vm.patients.collectAsState()
    val visits by vm.visits.collectAsState()
    var discard by remember { mutableStateOf<PendingVisit?>(null) }
    val rows = remember(pending, patients, visits) {
        pending.map { p -> Extraction.fromJson(p.extractedJson).let { Triple(p, it, vm.pendingDanger(p, it)) } }
            .sortedWith(compareByDescending<Triple<PendingVisit, Extraction?, Boolean>> { it.third }.thenBy { it.first.recordedAt })
    }
    Page(vm, "📝", "अधूरी विज़िट (${rows.size})", "Visits to finish · danger signs first") {
        if (rows.isEmpty()) Text("कोई अधूरी विज़िट नहीं 🎉 / Nothing to finish", style = T.Title, modifier = Modifier.padding(top = 12.dp))
        LazyColumn {
            items(rows, key = { it.first.id }) { (p, x, danger) ->
                Card(border = if (danger) C.Danger else Color.Transparent, onClick = { vm.go(Screen.Finish(p.id)) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("🕒 ${recorded(p)}" + (x?.let { " · ${Forms.icon(it.form)} ${Forms.shortHi(it.form)}" } ?: ""), style = T.Caption)
                            Text(title(vm, p, x), style = T.Title)
                        }
                        TrashButton { discard = p }
                    }
                    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (danger) Pill("⚠️ खतरे का संकेत / danger sign", C.Danger, C.DangerSoft)
                        StatusPill(p)
                        if (p.expiryWarnedAt > 0 && p.audioPath.isNotBlank()) Pill("⏳ रिकॉर्डिंग जल्द हट जाएगी / recording expires soon", C.Accent, C.AccentSoft)
                    }
                }
            }
        }
    }
    discard?.let { p -> DiscardDialog({ discard = null }) { vm.discardPending(p); discard = null } }
}

@Composable
private fun StatusPill(p: PendingVisit) = when (p.status) {
    PendingStatus.RECORDED -> Pill("📶 इंटरनेट का इंतज़ार / waiting for internet", C.Accent, C.AccentSoft)
    PendingStatus.TRANSCRIBING -> Pill("🔄 फ़ॉर्म भर रहे हैं / filling the form", C.Accent, C.AccentSoft)
    PendingStatus.NEEDS_ANSWERS -> if (p.missingFields.isEmpty()) Pill("✅ बस हाँ बोलना है / just confirm", C.Success, C.SuccessSoft)
        else Pill("❓ ${p.missingFields.size} सवाल बाकी / questions left", C.Accent, C.AccentSoft)
    PendingStatus.FAILED -> Pill("🎧 ${p.errorMessage}", C.Accent, C.AccentSoft)
    PendingStatus.DONE -> {}
}

@Composable
private fun TrashButton(onClick: () -> Unit) = Box(
    Modifier.size(52.dp).pressable(onClick = onClick).clip(CircleShape).background(C.Paper).border(1.dp, C.Line, CircleShape)
        .semantics { contentDescription = "हटाएँ / Discard" },
    contentAlignment = Alignment.Center,
) { Text("🗑️", style = T.Title) }

@Composable
private fun DiscardDialog(onNo: () -> Unit, onYes: () -> Unit) = AlertDialog(
    onDismissRequest = onNo,
    title = { Text("🗑️ यह विज़िट हटा दें?", style = T.Title) },
    text = { Text("रिकॉर्डिंग भी हमेशा के लिए हट जाएगी।\nDiscard this visit? The recording is deleted too.", style = T.Body) },
    confirmButton = { TextButton(onYes, Modifier.heightIn(min = 52.dp)) { Text("🗑️ हाँ, हटाएँ / Discard", style = T.Body, color = C.Danger) } },
    dismissButton = { TextButton(onNo, Modifier.heightIn(min = 52.dp)) { Text("↩️ नहीं / Keep", style = T.Body) } },
)

/** One visit to finish: her recording, what was heard, then the normal questions and "haan". */
@Composable
fun FinishScreen(vm: AppVm, s: Screen.Finish) {
    val pending by vm.pending.collectAsState()
    var last by remember { mutableStateOf<PendingVisit?>(null) } // still shown while "saved" is spoken
    val p = pending.firstOrNull { it.id == s.pendingId }?.also { last = it } ?: last ?: return
    val x = remember(p.extractedJson) { Extraction.fromJson(p.extractedJson) }
    val stage by vm.stage.collectAsState()
    val partial by vm.speech.partial.collectAsState()
    val caption by vm.caption.collectAsState()
    val captionEn by vm.captionEn.collectAsState()
    var discard by remember { mutableStateOf(false) }
    Page(vm, x?.let { Forms.icon(it.form) } ?: "📝", title(vm, p, x), recorded(p) + (x?.let { " · ${Forms.shortEn(it.form)}" } ?: "")) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (vm.pendingDanger(p, x)) Pill("⚠️ खतरे का संकेत: ANM को बताएँ / 108 · danger sign", C.Danger, C.DangerSoft)
            StatusPill(p)
            AudioPlayer(p, enabled = stage == Stage.Idle)
            if (p.transcript.isNotBlank()) Card {
                Text("बोला गया / what she said", style = T.Caption)
                Text("“${p.transcript}”", style = T.Body, color = C.InkSoft)
            }
            if (p.status == PendingStatus.NEEDS_ANSWERS) {
                val (hi, en) = when (stage) {
                    Stage.Listening -> partial.ifBlank { "सुन रही हूँ…" } to "Listening — tap to stop"
                    Stage.Thinking -> "समझ रही हूँ…" to "Understanding"
                    Stage.Speaking -> caption to captionEn
                    Stage.Saved -> "सेव हो गया ✅" to "Saved"
                    Stage.Idle -> "बोलकर पूरा करें" to "Finish by voice"
                }
                BigButton(if (stage == Stage.Listening) "⏹️" else "🎤", hi, en, bg = if (stage == Stage.Saved) C.Success else C.Primary, fg = Color.White,
                    modifier = Modifier.fillMaxWidth()) { vm.finishPending(p) }
            }
            if (p.status == PendingStatus.FAILED && p.audioPath.isNotBlank())
                BigButton("🔄", "फिर कोशिश करें", "Try again", modifier = Modifier.fillMaxWidth()) { vm.retryPending(p) }
            if (p.status != PendingStatus.TRANSCRIBING && stage == Stage.Idle) {
                BigButton("✍️", "हाथ से भरें", "Fill by hand", modifier = Modifier.fillMaxWidth()) { vm.go(Screen.EditForm(pendingId = p.id)) }
                BigButton("🗑️", "हटाएँ", "Discard this visit", modifier = Modifier.fillMaxWidth()) { discard = true }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
    if (discard) DiscardDialog({ discard = false }) { discard = false; vm.discardPending(p) }
}

/** Play / pause and seek her recording. Stops while the questions are being asked. */
@Composable
fun AudioPlayer(p: PendingVisit, enabled: Boolean = true) {
    if (p.audioPath.isBlank() || !File(p.audioPath).exists()) return
    val player = remember(p.audioPath) { runCatching { MediaPlayer().apply { setDataSource(p.audioPath); prepare() } }.getOrNull() } ?: return
    var playing by remember { mutableStateOf(false) }
    var pos by remember { mutableFloatStateOf(0f) }
    DisposableEffect(player) {
        player.setOnCompletionListener { playing = false; pos = 0f }
        onDispose { player.release() }
    }
    LaunchedEffect(enabled) { if (!enabled && playing) { player.pause(); playing = false } }
    LaunchedEffect(playing) { while (playing) { pos = player.currentPosition.toFloat(); delay(200) } }
    fun clock(ms: Int) = "%d:%02d".format(ms / 60_000, ms / 1000 % 60)
    Card {
        Text("🎧 आपकी रिकॉर्डिंग / your recording", style = T.Caption)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(56.dp).pressable {
                    if (!enabled) return@pressable
                    if (playing) player.pause() else player.start()
                    playing = !playing
                }.clip(CircleShape).background(if (enabled) C.Primary else C.Line).semantics { contentDescription = "Play / pause" },
                contentAlignment = Alignment.Center,
            ) { Text(if (playing) "⏸" else "▶", style = T.Title, color = Color.White) }
            Slider(pos, { pos = it; player.seekTo(it.toInt()) }, Modifier.weight(1f).padding(horizontal = 10.dp), enabled = enabled,
                valueRange = 0f..player.duration.coerceAtLeast(1).toFloat())
            Text("${clock(pos.toInt())} / ${clock(player.duration)}", style = T.Caption)
        }
    }
}

/** One-time tip: without offline Hindi the recording still works, but danger signs are only checked after sync. */
@Composable
fun OfflineTip(onClose: () -> Unit) = AlertDialog(
    onDismissRequest = onClose,
    title = { Text("💡 ऑफ़लाइन हिंदी डाउनलोड करें", style = T.Title) },
    text = {
        Text("इससे बिना इंटरनेट भी खतरे का संकेत तुरंत पता चलेगा।\n\nइंटरनेट आने पर: Google ऐप → Settings → Voice → Offline speech recognition → हिन्दी (भारत) डाउनलोड करें।\n\n" +
            "Download offline Hindi in the Google app's voice settings so danger signs are caught without internet.", style = T.Body)
    },
    confirmButton = { TextButton(onClose, Modifier.heightIn(min = 52.dp)) { Text("👍 ठीक है / OK", style = T.Body) } },
)
