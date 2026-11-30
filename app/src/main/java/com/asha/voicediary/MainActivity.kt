package com.asha.voicediary

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.*
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.asha.voicediary.ui.Motion
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.Image
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.asha.voicediary.data.Patient
import com.asha.voicediary.data.Visit
import com.asha.voicediary.logic.Forms
import com.asha.voicediary.logic.Rules
import androidx.compose.foundation.horizontalScroll
import com.asha.voicediary.ui.theme.AshaTheme
import com.asha.voicediary.ui.C
import com.asha.voicediary.ui.T
import com.asha.voicediary.ui.pressable
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

// Short aliases for the design-system tokens (see ui/Theme.kt for what each colour means).
private val Brand = C.Primary
private val Saffron = C.Accent
private val Cream = C.Paper
private val Ink = C.Ink
private val Red = C.Danger

class MainActivity : ComponentActivity() {
    private val vm: AppVm by viewModels()
    private var pendingMicAfterPermission = false

    private val askPerms = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r[Manifest.permission.RECORD_AUDIO] == true && pendingMicAfterPermission) vm.micTap()
        pendingMicAfterPermission = false
    }

    private fun hasMic() = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun requestPerms() {
        val perms = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }
        vm.sayOnce("Aapki awaaz sunne ke liye mic ki permission chahiye.")
        askPerms.launch(perms.toTypedArray())
    }

    fun mic() {
        if (hasMic()) vm.micTap() else { pendingMicAfterPermission = true; requestPerms() }
    }

    fun dial(number: String) = startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number")))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!hasMic()) requestPerms()
        handle(intent)
        // Dark status/nav icons on the light paper background.
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).run {
            isAppearanceLightStatusBars = true; isAppearanceLightNavigationBars = true
        }
        setContent { AshaTheme(darkTheme = false) { AppUi(vm, this) } }
    }

    override fun onStart() {
        super.onStart()
        vm.onOpen()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(i: Intent?) {
        if (i == null) return
        if (i.getBooleanExtra(Workers.EXTRA_READ_PLAN, false)) vm.readPlan()
        if (i.getBooleanExtra(Workers.EXTRA_START_MIC, false)) mic()
        if (i.getBooleanExtra(Workers.EXTRA_OPEN_PENDING, false)) vm.go(Screen.PendingList)
        i.removeExtra(Workers.EXTRA_OPEN_PENDING); i.removeExtra(Workers.EXTRA_READ_PLAN); i.removeExtra(Workers.EXTRA_START_MIC)
    }
}

// ---------------- Shared pieces ----------------

/** The icon every label carries: an emoji on a soft tinted tile, so icons read as one family. */
@Composable
fun IconChip(icon: String, tint: Color = C.PrimarySoft, size: Int = 52) {
    Box(Modifier.size(size.dp).clip(RoundedCornerShape((size * 0.32f).dp)).background(tint), contentAlignment = Alignment.Center) {
        Text(icon, fontSize = (size * 0.48f).sp)
    }
}

/** Hindi label with a small English subtitle and an icon — used everywhere. */
@Composable
fun Label(icon: String, hi: String, en: String, big: Boolean = false, color: Color = Ink, tint: Color = C.PrimarySoft) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconChip(icon, tint, if (big) 60 else 52)
        Spacer(Modifier.width(14.dp))
        Column {
            Text(hi, style = if (big) T.Hero else T.Title, color = color)
            Text(en, style = T.Caption, color = if (color == Ink) C.InkSoft else color.copy(alpha = 0.75f))
        }
    }
}

private val CardShape = RoundedCornerShape(22.dp)

@Composable
fun BigButton(icon: String, hi: String, en: String, bg: Color = C.Surface, fg: Color = Ink, modifier: Modifier = Modifier, badge: String? = null, onClick: () -> Unit) {
    val onColor = bg != C.Surface
    Box(
        modifier
            .heightIn(min = 88.dp)
            .pressable(onClick = onClick)
            .clip(CardShape)
            .background(bg)
            .border(1.dp, if (onColor) Color.Transparent else C.Line, CardShape)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Label(icon, hi, en, color = fg, tint = when { onColor -> Color.White.copy(alpha = 0.18f); fg == Red -> C.DangerSoft; else -> C.PrimarySoft })
        if (badge != null) Text(
            badge, Modifier.align(Alignment.TopEnd).clip(CircleShape).background(C.Primary).padding(horizontal = 10.dp, vertical = 3.dp),
            style = T.Number.copy(fontSize = 15.sp, lineHeight = 20.sp), color = Color.White,
        )
    }
}

@Composable
fun Page(vm: AppVm, icon: String, hi: String, en: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().background(Cream).systemBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(52.dp).pressable { vm.go(Screen.Home) }.clip(CircleShape).background(C.Surface).border(1.dp, C.Line, CircleShape),
                contentAlignment = Alignment.Center,
            ) { Text("←", style = T.Title) }
            Spacer(Modifier.width(12.dp))
            Label(icon, hi, en)
        }
        Column(Modifier.padding(horizontal = 16.dp), content = content)
    }
}

@Composable
fun Card(modifier: Modifier = Modifier, border: Color = Color.Transparent, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val danger = border == Red
    Column(
        modifier.fillMaxWidth().padding(vertical = 5.dp)
            .then(if (onClick != null) Modifier.pressable(onClick = onClick) else Modifier)
            .clip(CardShape).background(if (danger) C.DangerSoft else C.Surface)
            .border(if (border == Color.Transparent) 1.dp else 1.5.dp, if (border == Color.Transparent) C.Line else border, CardShape)
            .padding(16.dp),
        content = content,
    )
}

fun kindIcon(kind: String) = when (kind) { "PREG" -> "🤰"; "NEWBORN" -> "👶"; "CHILD" -> "🧒"; "MOTHER" -> "🤱"; else -> "👩" }

fun patientStatus(p: Patient): String {
    val t = LocalDate.now().toEpochDay()
    return when (p.kind) {
        "PREG" -> p.lmpDay?.let { "${(t - it) / 7} हफ्ते / weeks pregnant" } ?: ""
        "NEWBORN" -> p.birthDay?.let { "${t - it} दिन का / days old" } ?: ""
        "CHILD" -> p.birthDay?.let { "${(t - it) / 30} महीने का / months old" } ?: ""
        "MOTHER" -> p.birthDay?.let { "प्रसव ${t - it} दिन पहले · ${if (p.homeBirth) "घर पर" else "अस्पताल में"} / delivered" } ?: ""
        "EC" -> "योग्य दंपति / eligible couple"
        else -> ""
    }
}

// ---------------- App ----------------

@Composable
fun AppUi(vm: AppVm, act: MainActivity) {
    val screen by vm.screen.collectAsState()
    BackHandler(enabled = screen != Screen.Home) { vm.go(if (screen is Screen.Finish) Screen.PendingList else Screen.Home) }
    when (val s = screen) {
        Screen.Home -> Home(vm, act)
        Screen.Patients -> PatientsScreen(vm)
        is Screen.History -> HistoryScreen(vm, s)
        is Screen.VisitDetail -> VisitDetailScreen(vm, s)
        is Screen.EditForm -> EditFormScreen(vm, s)
        Screen.Plan -> PlanScreen(vm)
        Screen.Money -> MoneyScreen(vm)
        Screen.Alerts -> AlertsScreen(vm)
        Screen.PendingList -> PendingListScreen(vm)
        is Screen.Finish -> FinishScreen(vm, s)
        is Screen.Danger -> DangerScreen(vm, act, s)
    }
}

@Composable
fun Home(vm: AppVm, act: MainActivity) {
    val stage by vm.stage.collectAsState()
    val partial by vm.speech.partial.collectAsState()
    val level by vm.speech.level.collectAsState()
    val caption by vm.caption.collectAsState()
    val visits by vm.visits.collectAsState()
    val patients by vm.patients.collectAsState()
    val captionEn by vm.captionEn.collectAsState()
    val pending by vm.pending.collectAsState()
    val tip by vm.offlineTip.collectAsState()
    if (tip) OfflineTip { vm.offlineTip.value = false }
    val due = remember(patients, visits) { Rules.dueList(patients, visits) }
    val money = remember(visits, patients) { Rules.claim(visits, patients).sumOf { it.amount } }
    val alerts = visits.count { v -> v.status == "SAVED" && v.danger.any { Forms.rules[it]?.refer == true } && v.day >= LocalDate.now().toEpochDay() - 30 }
    val listening = stage == Stage.Listening
    // Ring follows the voice: critically damped spring, so it tracks without wobbling (apple-design §4).
    val ring by animateFloatAsState(if (listening) 1f + level * 0.3f else 1f, spring(dampingRatio = 1f, stiffness = Spring.StiffnessMedium), label = "ring")
    val ringAlpha by animateFloatAsState(if (listening) 0.28f else 0.12f, tween(200, easing = Motion.EaseOut), label = "ringAlpha")
    // Rose disc from the design system; deepens while listening, turns green for "saved".
    val micColor by animateColorAsState(
        when (stage) { Stage.Listening -> C.PrimaryDeep; Stage.Saved -> C.Success; else -> C.Primary }, tween(200, easing = Motion.EaseOut), label = "mic",
    )

    Column(
        Modifier.fillMaxSize().background(Cream).systemBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text("नमस्ते, सुनीता जी 🙏", style = T.Hero)
                Text("Namaste, Sunita ji", style = T.Caption)
                Spacer(Modifier.height(4.dp))
                Text(LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale("hi", "IN"))), style = T.Body, color = C.InkSoft)
            }
        }

        Spacer(Modifier.height(20.dp))
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(244.dp)) {
            Box(Modifier.size(232.dp).scale(ring).clip(CircleShape).background(micColor.copy(alpha = ringAlpha)))
            // Thinking: a fast spinner around the mic. Spinning fast makes the wait feel shorter.
            if (stage == Stage.Thinking) CircularProgressIndicator(Modifier.size(206.dp), color = C.Primary, strokeWidth = 4.dp, trackColor = Color.Transparent)
            Box(
                Modifier.size(188.dp).pressable { act.mic() }
                    .shadow(14.dp, CircleShape, spotColor = C.PrimaryDeep)
                    .clip(CircleShape)
                    .background(Brush.radialGradient(listOf(if (stage == Stage.Saved) micColor else C.PrimaryGlow, micColor, if (stage == Stage.Saved) micColor else C.PrimaryDeep)))
                    .semantics { contentDescription = "Mic" },
                contentAlignment = Alignment.Center,
            ) {
                AnimatedContent(
                    stage,
                    transitionSpec = {
                        (fadeIn(tween(180, easing = Motion.EaseOut)) + scaleIn(tween(180, easing = Motion.EaseOut), initialScale = 0.9f)) togetherWith
                            fadeOut(tween(120, easing = Motion.EaseOut))
                    },
                    label = "micIcon",
                ) { st ->
                    when (st) {
                        Stage.Listening -> Box(Modifier.size(52.dp).clip(RoundedCornerShape(10.dp)).background(Color.White)) // stop
                        Stage.Saved -> Text("✓", fontSize = 84.sp, color = Color.White, fontWeight = FontWeight.Bold)
                        else -> Image(painterResource(R.drawable.ic_mic_glyph), null, Modifier.size(84.dp))
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        // Status cross-fades only when the stage changes; live words update in place, without re-animating.
        AnimatedContent(
            stage,
            Modifier.fillMaxWidth().heightIn(min = 84.dp),
            transitionSpec = {
                (fadeIn(tween(220, easing = Motion.EaseOut)) + slideInVertically(tween(220, easing = Motion.EaseOut)) { it / 5 }) togetherWith
                    fadeOut(tween(120, easing = Motion.EaseOut))
            },
            contentAlignment = Alignment.TopCenter,
            label = "status",
        ) { st ->
            val (hi, en) = when (st) {
                Stage.Idle -> "माइक दबाइए और बोलिए" to "Tap the mic and describe the visit"
                Stage.Listening -> (partial.ifBlank { "बोलिए… सुन रही हूँ" }) to "Listening — tap again to stop"
                Stage.Thinking -> "समझ रही हूँ…" to "Understanding your visit"
                Stage.Speaking -> caption to captionEn
                Stage.Saved -> "सेव हो गया" to "Saved"
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(hi, style = T.Title, textAlign = TextAlign.Center)
                Text(en, style = T.Caption, textAlign = TextAlign.Center)
                if (st == Stage.Thinking && partial.isNotBlank() && partial != "Sun rahi hoon...")
                    Text("“$partial”", style = T.Body, color = C.InkSoft, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
            }
        }

        Spacer(Modifier.height(12.dp))
        if (pending.isNotEmpty()) {
            BigButton("📝", "अधूरी विज़िट", "Visits to finish", bg = C.AccentSoft, modifier = Modifier.fillMaxWidth(), badge = "${pending.size}") { vm.go(Screen.PendingList) }
            Spacer(Modifier.height(10.dp))
        }
        // Today's plan is the daily driver: full width. The rest sit in a 2×2 grid.
        BigButton("📋", "बाकी विज़िट", "Visits due — most urgent first", modifier = Modifier.fillMaxWidth(), badge = "${due.size}") { vm.go(Screen.Plan) }
        Spacer(Modifier.height(10.dp))
        BigButton("✍️", "हाथ से भरें", "Fill a form by hand", modifier = Modifier.fillMaxWidth()) { vm.go(Screen.EditForm()) }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Tile("💰", "मेरा पैसा", "Incentives", "₹$money", C.Money, Modifier.weight(1f), tint = C.MoneySoft) { vm.go(Screen.Money) }
            Tile("⚠️", "अलर्ट", "Danger signs", if (alerts > 0) "$alerts" else null, C.Danger, Modifier.weight(1f), tint = C.DangerSoft) { vm.go(Screen.Alerts) }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Tile("👪", "परिवार", "Patients", "${patients.size}", C.InkSoft, Modifier.weight(1f)) { vm.go(Screen.Patients) }
            Tile("📖", "रजिस्टर", "Visit register", null, C.InkSoft, Modifier.weight(1f)) { vm.go(Screen.History()) }
        }
        if (BuildConfig.DEBUG) DebugPanel(vm)
    }
}

/** Debug builds only: last transcript, Claude's raw JSON, engine, timings, and the test-sentence runner. */
@Composable
fun DebugPanel(vm: AppVm) {
    val d by vm.debug.collectAsState()
    val results by vm.testResults.collectAsState()
    val running by vm.testsRunning.collectAsState()
    fun s(x: Double?) = x?.let { "%.1f s".format(it) } ?: "—"
    val mono = T.Caption.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
    Spacer(Modifier.height(16.dp))
    Column(Modifier.fillMaxWidth().clip(CardShape).background(C.Surface).border(1.dp, C.Line, CardShape).padding(12.dp)) {
        Text("🐞 Debug", style = T.Body, fontWeight = FontWeight.Bold)
        Text("engine: ${d.engine.ifBlank { "—" }} · AI: ${d.ai.ifBlank { com.asha.voicediary.ai.Ai.label }}\nSTT ${s(d.sttSec)} · AI ${s(d.claudeSec)} · stop→read-back ${s(d.toReadbackSec)}", style = mono)
        Text("heard: ${d.transcript.ifBlank { "—" }}", style = mono)
        Text("ai json: ${d.json.ifBlank { "—" }}", style = mono, maxLines = 12)
        Spacer(Modifier.height(8.dp))
        val offline by vm.simulateOffline.collectAsState()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(offline, { vm.setSimulateOffline(it) })
            Text("  Simulate offline", style = T.Body)
        }
        Button(onClick = { vm.runTestSentences() }, enabled = !running) {
            Text(if (running) "Running… ${results.size}/10" else "Run test sentences")
        }
        results.forEach { o ->
            Text("${if (o.pass) "✅" else "❌"} ${o.case.id} ${o.case.title} · ${o.ms / 1000.0}s", style = T.Caption, fontWeight = FontWeight.Bold)
            o.problems.forEach { Text("   $it", style = mono, color = C.Danger) }
        }
    }
}

/** Grid tile: icon and value on top, Hindi title, English subtitle. */
@Composable
fun Tile(icon: String, hi: String, en: String, value: String?, valueColor: Color, modifier: Modifier = Modifier, tint: Color = C.PrimarySoft, onClick: () -> Unit) {
    Column(
        modifier.heightIn(min = 132.dp).pressable(onClick = onClick).clip(CardShape).background(C.Surface).border(1.dp, C.Line, CardShape).padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconChip(icon, tint, 44)
            Spacer(Modifier.weight(1f))
            if (value != null) Text(value, style = T.Number, color = valueColor, maxLines = 1)
        }
        Spacer(Modifier.height(12.dp))
        Text(hi, style = T.Title, maxLines = 1)
        Text(en, style = T.Caption, maxLines = 1)
    }
}

@Composable
fun PatientsScreen(vm: AppVm) {
    val patients by vm.patients.collectAsState()
    Page(vm, "👪", "परिवार — रामपुर", "Patients — Rampur village (demo)") {
        LazyColumn {
            items(patients) { p ->
                Card(onClick = { vm.go(Screen.History(p.id)) }) {
                    Label(kindIcon(p.kind), p.fullName, patientStatus(p))
                }
            }
        }
    }
}

/** Small rounded status label: danger, advice, missing fields, pending. */
@Composable
fun Pill(text: String, fg: Color, bg: Color) =
    Text(text, Modifier.clip(CircleShape).background(bg).padding(horizontal = 10.dp, vertical = 3.dp), style = T.Caption, color = fg)

@Composable
fun VisitCard(v: Visit, p: Patient?, onClick: () -> Unit) {
    val fired = v.danger.mapNotNull { Forms.rules[it] }
    val refer = fired.any { it.refer }
    Card(border = if (refer) Red else Color.Transparent, onClick = onClick) {
        Text(
            "${LocalDate.ofEpochDay(v.day).format(DateTimeFormatter.ofPattern("d MMM"))} · ${Forms.icon(v.form)} ${Forms.shortHi(v.form)} · ${Forms.shortEn(v.form)}",
            style = T.Caption,
        )
        Text(p?.fullName ?: v.values["woman_name"] ?: "नाम बाकी / name pending", style = T.Title)
        if (v.form.isNotBlank()) {
            val s = Forms.summary(Forms.form(v.form), v.values, "").trimStart(',', ' ')
            if (s.isNotBlank()) Text(s, style = T.Body.copy(fontSize = 16.sp, lineHeight = 24.sp), color = C.InkSoft, maxLines = 3)
        } else if (v.transcript.isNotBlank()) Text("“${v.transcript}”", style = T.Body, color = C.InkSoft, maxLines = 3)
        val pills = buildList {
            if (refer) add(Triple("⚠️ खतरा / refer", C.Danger, C.DangerSoft))
            if (fired.any { !it.refer }) add(Triple("💬 सलाह / advice", C.Accent, C.AccentSoft))
            if (v.flags.isNotEmpty()) add(Triple("❓ ${v.flags.size} बाकी / missing", C.Accent, C.AccentSoft))
        }
        if (pills.isNotEmpty()) Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            pills.forEach { (t, fg, bg) -> Pill(t, fg, bg) }
        }
    }
}

@Composable
fun HistoryScreen(vm: AppVm, s: Screen.History) {
    val visits by vm.visits.collectAsState()
    val patients by vm.patients.collectAsState()
    val byId = patients.associateBy { it.id }
    val p = s.patientId?.let { byId[it] }
    val shown = visits.filter { (s.patientId == null || it.patientId == s.patientId) && (s.form == null || it.form == s.form) }
    Page(vm, if (p != null) kindIcon(p.kind) else "📖", p?.fullName ?: "विज़िट रजिस्टर", if (p != null) "Visit history" else "Registers (RCH, HBNC, HBYC, EC)") {
        if (p == null) Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (listOf<String?>(null) + Forms.all.map { it.id }).forEach { f ->
                FilterChip(s.form == f, { vm.go(Screen.History(null, f)) },
                    { Text(if (f == null) "📖 सब / All" else "${Forms.icon(f)} ${Forms.shortHi(f)}", style = T.Body) })
            }
        }
        if (shown.isEmpty()) Text("अभी कोई विज़िट नहीं / No visits yet", style = T.Title, modifier = Modifier.padding(top = 12.dp))
        LazyColumn { items(shown) { v -> VisitCard(v, v.patientId?.let(byId::get)) { vm.go(Screen.VisitDetail(v.id)) } } }
    }
}

/** The full register form for one visit: every field, filled ✓, computed ⚙, or still blank. */
@Composable
fun VisitDetailScreen(vm: AppVm, s: Screen.VisitDetail) {
    val visits by vm.visits.collectAsState()
    val patients by vm.patients.collectAsState()
    val v = visits.firstOrNull { it.id == s.visitId } ?: return
    val p = patients.firstOrNull { it.id == v.patientId }
    val form = Forms.form(v.form.ifBlank { "anc_visit" })
    Page(vm, Forms.icon(form.id), p?.fullName ?: v.values["woman_name"] ?: Forms.shortHi(form.id), "${form.title} · ${form.register}") {
        LazyColumn {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    BigButton("✏️", "बदलें", "Edit this form", modifier = Modifier.weight(1f)) { vm.go(Screen.EditForm(v.id)) }
                    BigButton("🎤", "बोलकर भरें", "Speak to fill", bg = Brand, fg = Color.White, modifier = Modifier.weight(1f)) {
                        vm.go(Screen.EditForm(v.id, listen = true))
                    }
                }
                Spacer(Modifier.height(6.dp))
            }
            items(v.danger.mapNotNull { Forms.rules[it] }) { r ->
                Card(border = if (r.refer) Red else Saffron) {
                    Text((if (r.refer) "⚠️ " else "💬 ") + r.sayHi, style = T.Body, color = if (r.refer) C.Danger else C.Ink)
                }
            }
            items(form.fields.filter { it.type != "patient_ref" && (it.id in v.values || Forms.askWhenOk(it, v.values)) }) { f ->
                val value = v.values[f.id]
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.Top) {
                    Text(if (value != null) (if (f.computed != null) "⚙️" else "✅") else if (f.required) "❓" else "·",
                        modifier = Modifier.width(32.dp), style = T.Body)
                    Column(Modifier.weight(1f)) {
                        Text(f.label, style = T.Caption)
                        Text(value?.let { Forms.pretty(f, it) } ?: "—", style = T.Body, color = if (value == null) C.InkSoft else C.Ink)
                    }
                }
                HorizontalDivider(color = C.Line)
            }
            if (v.transcript.isNotBlank()) item {
                Text("बोला गया / what she said", style = T.Caption, modifier = Modifier.padding(top = 16.dp))
                Text("“${v.transcript}”", style = T.Body, color = C.InkSoft, modifier = Modifier.padding(bottom = 24.dp))
            }
        }
    }
}

/**
 * The register form filled by hand. New or pending visit: pick the form and the patient first.
 * Values are kept raw while editing and cleaned with [Forms.clean] on save (same check as AI output).
 */
@Composable
fun EditFormScreen(vm: AppVm, s: Screen.EditForm) {
    val visits by vm.visits.collectAsState()
    val patients by vm.patients.collectAsState()
    val old = s.visitId?.let { id -> visits.firstOrNull { it.id == id } }
    if (s.visitId != null && old == null) return
    val pendings by vm.pending.collectAsState()
    val pend = s.pendingId?.let { id -> pendings.firstOrNull { it.id == id } }
    if (s.pendingId != null && pend == null) return
    val px = remember { pend?.let { com.asha.voicediary.ai.Extraction.fromJson(it.extractedJson) } }
    val locked = old?.status == "SAVED" // a saved visit keeps its form and patient
    var formId by remember { mutableStateOf(old?.form?.ifBlank { null } ?: px?.form) }
    var patientId by remember { mutableStateOf(old?.patientId ?: px?.let { vm.pendingPatients(pend!!, it).singleOrNull()?.id }) }
    val values = remember { mutableStateMapOf<String, String>().apply { (old?.values ?: px?.values)?.let(::putAll) } }
    val day = old?.day ?: pend?.let { com.asha.voicediary.logic.Pending.day(it).toEpochDay() } ?: LocalDate.now().toEpochDay()
    val form = formId?.let(Forms::form)
    val patient = patients.firstOrNull { it.id == patientId }
    val needsPatient = form != null && form.id != "pregnancy_registration"
    val stage by vm.stage.collectAsState()
    val partial by vm.speech.partial.collectAsState()
    // Speak to fill: AI values land in the form for her to check; Save is still her decision.
    val speak = {
        vm.dictate(formId, values.toMap(), patientId) { d ->
            if (!locked) { formId = d.formId; if (patientId == null) patientId = d.patientId }
            values.clear(); values.putAll(d.values)
        }
    }
    LaunchedEffect(Unit) { if (s.listen) speak() }

    Page(vm, "✍️", if (old == null) "हाथ से भरें" else "फॉर्म बदलें", form?.let { "${it.title} · ${it.register}" } ?: "Fill a form by hand") {
        val (micHi, micEn) = when (stage) {
            Stage.Listening -> partial.ifBlank { "सुन रही हूँ…" } to "Listening — tap to stop"
            Stage.Thinking -> "भर रही हूँ…" to "Filling the form"
            Stage.Speaking -> "🔊" to "Speaking"
            else -> "बोलकर भरें" to "Tap and say the details"
        }
        BigButton(if (stage == Stage.Listening) "⏹️" else "🎤", micHi, micEn, bg = if (stage == Stage.Listening) C.PrimaryDeep else Brand, fg = Color.White,
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) { speak() }
        LazyColumn(Modifier.weight(1f)) {
            if (pend != null) item { AudioPlayer(pend) }
            if (!locked) item {
                Text("कौन सा फॉर्म? / Which form?", style = T.Caption, modifier = Modifier.padding(top = 4.dp))
                Chips(Forms.all.map { it.id }, setOfNotNull(formId), { "${Forms.icon(it)} ${Forms.shortHi(it)}" }) {
                    if (it != formId) { formId = it; values.clear(); patientId = null }
                }
                if (form != null && needsPatient) {
                    Text("किसका? / Which patient?", style = T.Caption, modifier = Modifier.padding(top = 10.dp))
                    Chips(vm.eligible(form).map { it.id }, setOfNotNull(patientId), { id -> patients.first { it.id == id }.let { "${kindIcon(it.kind)} ${it.fullName}" } }) {
                        patientId = it
                    }
                }
                if (form != null) HorizontalDivider(color = C.Line, modifier = Modifier.padding(top = 10.dp))
            }
            if (form != null) {
                val all = values + Forms.computed(form.id, values, patient, day)
                items(form.fields.filter { it.asked && Forms.askWhenOk(it, all) }, key = { it.id }) { f ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        Text((if (Forms.important(form, f)) "❓ " else "") + f.label, style = T.Caption)
                        FieldInput(f, values[f.id]) { if (it.isNullOrBlank()) values.remove(f.id) else values[f.id] = it }
                    }
                    HorizontalDivider(color = C.Line)
                }
            }
        }
        if (form != null) BigButton("💾", "सेव करें", "Save", bg = C.Success, fg = Color.White, modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
            if (needsPatient && patientId == null) vm.sayOnce("Pehle mahila ya bachche ka naam chuniye.")
            else vm.saveManual(old, form.id, patientId, values.toMap(), pend)
        }
    }
}

/** Big tap targets for picking one (or several) options. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <K> Chips(options: List<K>, selected: Set<K>, label: (K) -> String, onTap: (K) -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { o -> FilterChip(o in selected, { onTap(o) }, { Text(label(o), style = T.Body) }, Modifier.heightIn(min = 48.dp)) }
    }

/** One field's input, by type: chips for yes/no and choices, date picker for dates, keyboard otherwise. */
@Composable
fun FieldInput(f: com.asha.voicediary.logic.Field, value: String?, onChange: (String?) -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    fun nice(o: String) = o.replace('_', ' ')
    when (f.type) {
        "boolean" -> Chips(listOf("yes", "no"), setOfNotNull(value), { if (it == "yes") "✅ हाँ / yes" else "❌ नहीं / no" }) {
            onChange(if (it == value) null else it)
        }
        "choice" -> Chips(f.options, setOfNotNull(value), ::nice) { onChange(if (it == value) null else it) }
        "multi_choice" -> {
            val sel = value?.split(",")?.filter { it.isNotBlank() }?.toSet() ?: emptySet()
            Chips(f.options, sel, ::nice) { o ->
                val next = when { o in sel -> sel - o; o == "none" -> setOf("none"); else -> sel - "none" + o }
                onChange(f.options.filter { it in next }.joinToString(","))
            }
        }
        "date" -> {
            val d = value?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: LocalDate.now()
            OutlinedButton({
                android.app.DatePickerDialog(ctx, { _, y, m, day -> onChange(LocalDate.of(y, m + 1, day).toString()) }, d.year, d.monthValue - 1, d.dayOfMonth).show()
            }, Modifier.heightIn(min = 52.dp)) { Text("📅 " + (value ?: "तारीख चुनें / pick date"), style = T.Body) }
        }
        else -> OutlinedTextField(
            value ?: "", { onChange(it) }, Modifier.fillMaxWidth(), textStyle = T.Body, singleLine = true,
            suffix = f.unit?.let { { Text(it) } },
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = when (f.type) {
                "number" -> androidx.compose.ui.text.input.KeyboardType.Decimal
                "phone" -> androidx.compose.ui.text.input.KeyboardType.Phone
                else -> androidx.compose.ui.text.input.KeyboardType.Text
            }),
        )
    }
}

@Composable
fun PlanScreen(vm: AppVm) {
    val patients by vm.patients.collectAsState()
    val visits by vm.visits.collectAsState()
    val due = remember(patients, visits) { Rules.dueList(patients, visits) }
    Page(vm, "📋", "बाकी विज़िट (${due.size})", "Visits due · most urgent first") {
        BigButton("🔊", "सुनाओ", "Read aloud", bg = Brand, fg = Color.White, modifier = Modifier.fillMaxWidth()) { vm.readPlan() }
        Spacer(Modifier.height(8.dp))
        if (due.isEmpty()) Text("कोई विज़िट बाकी नहीं 🎉 / Nothing due", fontSize = 20.sp)
        LazyColumn {
            items(due) { d ->
                Card(border = if (d.risk) Red else Color.Transparent, onClick = { vm.go(Screen.History(d.patient.id)) }) {
                    Label(kindIcon(d.patient.kind), d.patient.fullName, d.reason)
                    val pills = buildList {
                        if (d.risk) add(Triple("⚠️ जोखिम / high risk", C.Danger, C.DangerSoft))
                        if (d.waitingDays >= 7) add(Triple("⏰ ${d.waitingDays} दिन से बाकी / due ${d.waitingDays} days", C.Accent, C.AccentSoft))
                        if (d.rupees > 0) add(Triple("💰 ₹${d.rupees} मिलेगा / earns", C.Money, C.MoneySoft))
                    }
                    if (pills.isNotEmpty()) Row(Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        pills.forEach { (t, fg, bg) -> Pill(t, fg, bg) }
                    }
                }
            }
        }
    }
}

@Composable
fun MoneyScreen(vm: AppVm) {
    val visits by vm.visits.collectAsState()
    val patients by vm.patients.collectAsState()
    val sent by vm.sentMonth.collectAsState()
    val month = LocalDate.now()
    val monthKey = "${month.year}-${month.monthValue}"
    // Read-only: amounts come only from confirmed visits in the register and the fixed NHM rates.
    val lines = remember(visits, patients) { Rules.claim(visits, patients) }
    val today = remember(lines) { Rules.earnedOn(lines) }
    val coming = remember(visits, patients) { Rules.upcoming(visits, patients) }
    val names = remember(patients) { patients.associate { it.id to it.fullName } }
    val dayFmt = DateTimeFormatter.ofPattern("d MMM", Locale("hi", "IN"))
    Page(vm, "💰", "मेरा पैसा — ${month.format(DateTimeFormatter.ofPattern("MMMM", Locale("hi", "IN")))}", "Monthly incentive claim") {
        LazyColumn {
            item {
                Card(border = C.Money) {
                    Label("☀️", "आज की कमाई: ₹$today", "Earned from today's visits", color = C.Money, tint = C.MoneySoft)
                    Spacer(Modifier.height(10.dp))
                    Label("🧾", "इस महीने का दावा: ₹${lines.sumOf { it.amount }}", "Claim this month", big = true)
                }
                BigButton("🔊", "सुनाओ", "Read aloud", bg = Brand, fg = Color.White, modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp)) { vm.readMoney() }
                Text("रजिस्टर से अपने-आप · NHM 2025-26 दरें · Auto-calculated from your register at official NHM rates",
                    fontSize = 13.sp, color = Ink.copy(alpha = 0.6f), modifier = Modifier.padding(vertical = 6.dp))
            }
            items(lines.filter { it.amount > 0 }) { l ->
                Card {
                    Text(l.rate.label, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (l.rate.type == "routine") "हर माह / monthly" else "${l.count} × ₹${l.rate.rupees}", fontSize = 18.sp, color = C.InkSoft)
                        Spacer(Modifier.weight(1f))
                        Text("₹${l.amount}", style = T.Number.copy(fontSize = 24.sp), color = C.Money)
                    }
                    l.evidence.forEach { v ->
                        Text("✔ ${LocalDate.ofEpochDay(v.day).format(dayFmt)} · ${names[v.patientId] ?: "?"}", fontSize = 16.sp, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
            if (coming.isNotEmpty()) item {
                Spacer(Modifier.height(8.dp))
                Label("⏳", "आगे मिलेगा", "Still to earn: finish these visits")
            }
            items(coming) { u ->
                Card {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(u.name, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            Text("${u.what}: ${u.done}/${u.need} visit", fontSize = 16.sp, color = C.InkSoft)
                        }
                        Text("₹${u.rupees}", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = C.InkSoft)
                    }
                }
            }
            item {
                Spacer(Modifier.height(8.dp))
                BigButton("📤", "ANM को भेजें", "Send claim to ANM / facilitator", bg = Brand, fg = Color.White, modifier = Modifier.fillMaxWidth()) { vm.sendClaim() }
                if (sent == monthKey)
                    Text("📤 भेजा गया · ANM सत्यापन बाकी / Sent, waiting for ANM verification", style = T.Caption, color = C.Success, modifier = Modifier.padding(vertical = 8.dp))
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
fun AlertsScreen(vm: AppVm) {
    val visits by vm.visits.collectAsState()
    val patients by vm.patients.collectAsState()
    val byId = patients.associateBy { it.id }
    val list = visits.filter { v -> v.status == "SAVED" && v.danger.any { Forms.rules[it]?.refer == true } }
    Page(vm, "⚠️", "अलर्ट", "Danger signs found in visits") {
        if (list.isEmpty()) Text("कोई खतरे का संकेत नहीं ✅ / No danger signs", style = T.Title)
        LazyColumn { items(list) { v -> VisitCard(v, v.patientId?.let(byId::get)) { vm.go(Screen.VisitDetail(v.id)) } } }
    }
}

@Composable
fun DangerScreen(vm: AppVm, act: MainActivity, s: Screen.Danger) {
    Column(
        Modifier.fillMaxSize().background(Red).systemBarsPadding().padding(20.dp).verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("⚠️", fontSize = 90.sp)
        Text(if (s.possible) "खतरे का संकेत हो सकता है" else "खतरे का संकेत!", fontSize = 36.sp, lineHeight = 46.sp, fontWeight = FontWeight.Bold, color = Color.White, textAlign = TextAlign.Center)
        Text(if (s.possible) "Possible danger sign" else "Danger sign — ${s.name}", fontSize = 16.sp, color = Color.White)
        Spacer(Modifier.height(12.dp))
        s.reasons.forEach { Text("• $it", style = T.Body.copy(fontSize = 20.sp, lineHeight = 30.sp), color = Color.White, modifier = Modifier.padding(vertical = 4.dp)) }
        Spacer(Modifier.height(12.dp))
        Text(if (s.possible) "ANM को बताएँ / 108 कॉल करें" else if (s.urgent) "तुरंत 108 बुलाएँ।" else "आज ही ANM दीदी को बताएँ या अस्पताल भेजें।",
            fontSize = 22.sp, color = Color.White, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Text(if (s.possible) "Tell the ANM or call 108. Full check runs when internet returns. This app does not diagnose." else if (s.urgent) "Call 108 now. This app does not diagnose." else "Refer today. This app does not diagnose.",
            fontSize = 13.sp, color = Color.White.copy(alpha = 0.8f))
        Spacer(Modifier.height(20.dp))
        // Urgent: the ambulance button comes first.
        val anm: @Composable () -> Unit = { BigButton("📞", "ANM को कॉल करो", "Call ANM", fg = Red, modifier = Modifier.fillMaxWidth().height(110.dp)) { act.dial(BuildConfig.ANM_PHONE) } }
        val amb: @Composable () -> Unit = { BigButton("🚑", "108 कॉल करो", "Call ambulance 108", fg = Red, modifier = Modifier.fillMaxWidth().height(110.dp)) { act.dial("108") } }
        if (s.urgent) amb() else anm()
        Spacer(Modifier.height(14.dp))
        if (s.urgent) anm() else amb()
        Spacer(Modifier.height(20.dp))
        Text("ठीक है, वापस / Back", fontSize = 18.sp, color = Color.White, modifier = Modifier.clickable { vm.go(Screen.Home) }.padding(16.dp))
    }
}
