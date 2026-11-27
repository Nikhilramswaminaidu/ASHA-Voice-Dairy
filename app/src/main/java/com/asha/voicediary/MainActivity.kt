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
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.asha.voicediary.data.Patient
import com.asha.voicediary.data.Visit
import com.asha.voicediary.logic.Rules
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val Green = Color(0xFF2E7D32)
private val Saffron = Color(0xFFEF6C00)
private val Cream = Color(0xFFFFF8EC)
private val Ink = Color(0xFF2B2118)
private val Red = Color(0xFFC62828)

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
        setContent { MaterialTheme { AppUi(vm, this) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(i: Intent?) {
        if (i == null) return
        if (i.getBooleanExtra(Workers.EXTRA_READ_PLAN, false)) vm.readPlan()
        if (i.getBooleanExtra(Workers.EXTRA_START_MIC, false)) mic()
        i.removeExtra(Workers.EXTRA_READ_PLAN); i.removeExtra(Workers.EXTRA_START_MIC)
    }
}

// ---------------- Shared pieces ----------------

/** Hindi label with a small English subtitle and an icon — used everywhere. */
@Composable
fun Label(icon: String, hi: String, en: String, big: Boolean = false, color: Color = Ink) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(icon, fontSize = if (big) 34.sp else 28.sp)
        Spacer(Modifier.width(12.dp))
        Column {
            Text(hi, fontSize = if (big) 26.sp else 22.sp, fontWeight = FontWeight.Bold, color = color)
            Text(en, fontSize = 13.sp, color = color.copy(alpha = 0.7f))
        }
    }
}

@Composable
fun BigButton(icon: String, hi: String, en: String, bg: Color = Color.White, fg: Color = Ink, modifier: Modifier = Modifier, badge: String? = null, onClick: () -> Unit) {
    Box(
        modifier
            .heightIn(min = 88.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(bg)
            .border(2.dp, fg.copy(alpha = 0.12f), RoundedCornerShape(20.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(16.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Label(icon, hi, en, color = fg)
        if (badge != null) Text(
            badge, Modifier.align(Alignment.TopEnd).clip(RoundedCornerShape(12.dp)).background(Saffron).padding(horizontal = 10.dp, vertical = 2.dp),
            color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp,
        )
    }
}

@Composable
fun Page(vm: AppVm, icon: String, hi: String, en: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().background(Cream).systemBarsPadding()) {
        Row(Modifier.fillMaxWidth().background(Green).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("⬅️", fontSize = 32.sp, modifier = Modifier.clip(CircleShape).clickable { vm.go(Screen.Home) }.padding(8.dp))
            Spacer(Modifier.width(8.dp))
            Label(icon, hi, en, color = Color.White)
        }
        Column(Modifier.padding(16.dp), content = content)
    }
}

@Composable
fun Card(modifier: Modifier = Modifier, border: Color = Color.Transparent, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().padding(vertical = 6.dp).clip(RoundedCornerShape(16.dp)).background(Color.White)
            .border(2.dp, border, RoundedCornerShape(16.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(16.dp),
        content = content,
    )
}

fun kindIcon(kind: String) = when (kind) { "PREG" -> "🤰"; "NEWBORN" -> "👶"; "CHILD" -> "🧒"; else -> "👩" }

fun patientStatus(p: Patient): String {
    val t = LocalDate.now().toEpochDay()
    return when (p.kind) {
        "PREG" -> p.lmpDay?.let { "${(t - it) / 30} महीने / months pregnant" } ?: ""
        "NEWBORN" -> p.birthDay?.let { "${t - it} दिन का / days old" } ?: ""
        "CHILD" -> p.birthDay?.let { "${(t - it) / 30} महीने का / months old" } ?: ""
        else -> p.birthDay?.let { "प्रसव ${t - it} दिन पहले / delivered" } ?: ""
    }
}

// ---------------- App ----------------

@Composable
fun AppUi(vm: AppVm, act: MainActivity) {
    val screen by vm.screen.collectAsState()
    BackHandler(enabled = screen != Screen.Home) { vm.go(Screen.Home) }
    when (val s = screen) {
        Screen.Home -> Home(vm, act)
        Screen.Patients -> PatientsScreen(vm)
        is Screen.History -> HistoryScreen(vm, s)
        Screen.Plan -> PlanScreen(vm)
        Screen.Money -> MoneyScreen(vm)
        Screen.Alerts -> AlertsScreen(vm)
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
    val rates by vm.rates.collectAsState()
    val lang by vm.language.collectAsState()
    val pending = visits.filter { it.status == "PENDING" }
    val due = remember(patients, visits) { Rules.dueList(patients, visits) }
    val money = remember(visits, rates) { Rules.claim(visits, rates).sumOf { it.amount } }
    val alerts = visits.count { it.status == "SAVED" && it.danger.isNotEmpty() && it.day >= LocalDate.now().toEpochDay() - 30 }
    val ring by animateFloatAsState(if (stage == Stage.Listening) 1f + level * 0.25f else 1f, label = "ring")

    Column(
        Modifier.fillMaxSize().background(Cream).systemBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text("🙏 नमस्ते, सुनीता जी", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = Ink)
                Text("Namaste, Sunita ji", fontSize = 14.sp, color = Ink.copy(alpha = 0.6f))
                Text(LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale("hi", "IN"))), fontSize = 18.sp, color = Ink)
            }
            Text(
                "🌐 " + AppVm.LANGS.first { it.first == lang }.second,
                Modifier.clip(RoundedCornerShape(16.dp)).background(Color.White).clickable { vm.cycleLanguage() }.padding(12.dp),
                fontSize = 18.sp,
            )
        }

        Spacer(Modifier.height(24.dp))
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(240.dp)) {
            Box(Modifier.size(230.dp).scale(ring).clip(CircleShape).background(Green.copy(alpha = if (stage == Stage.Listening) 0.25f else 0.1f)))
            Box(
                Modifier.size(190.dp).clip(CircleShape)
                    .background(if (stage == Stage.Saved) Green else if (stage == Stage.Listening) Saffron else Green)
                    .clickable(role = Role.Button) { act.mic() },
                contentAlignment = Alignment.Center,
            ) { Text(if (stage == Stage.Saved) "✅" else "🎤", fontSize = 84.sp) }
        }
        Spacer(Modifier.height(12.dp))
        val (hi, en) = when (stage) {
            Stage.Idle -> "माइक दबाइए और बोलिए" to "Tap the mic and describe the visit"
            Stage.Listening -> (partial.ifBlank { "🎙️ बोलिए..." }) to "Listening — tap again to stop"
            Stage.Thinking -> "सुन रही हूँ..." to "Sun rahi hoon... (processing)"
            Stage.Speaking -> caption to "Speaking"
            Stage.Saved -> "सेव हो गया ✅" to "Saved"
        }
        Text(hi, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, color = Ink)
        Text(en, fontSize = 13.sp, color = Ink.copy(alpha = 0.6f), textAlign = TextAlign.Center)
        if (stage == Stage.Thinking && partial.isNotBlank() && partial != "Sun rahi hoon...")
            Text("“$partial”", fontSize = 16.sp, color = Ink.copy(alpha = 0.7f), textAlign = TextAlign.Center)

        Spacer(Modifier.height(20.dp))
        if (pending.isNotEmpty()) {
            BigButton("🔄", "सिंक बाकी: ${pending.size}", "Sync pending — tap to confirm by voice", bg = Color(0xFFFFE0B2), modifier = Modifier.fillMaxWidth()) {
                vm.confirmPending(pending.first())
            }
            Spacer(Modifier.height(10.dp))
        }
        BigButton("📋", "आज के विज़िट", "Aaj ke visit — today's plan", modifier = Modifier.fillMaxWidth(), badge = "${due.size}") { vm.go(Screen.Plan) }
        Spacer(Modifier.height(10.dp))
        BigButton("💰", "मेरा पैसा", "Mera paisa — incentives", modifier = Modifier.fillMaxWidth(), badge = "₹$money") { vm.go(Screen.Money) }
        Spacer(Modifier.height(10.dp))
        BigButton("⚠️", "अलर्ट", "Alerts — danger signs", modifier = Modifier.fillMaxWidth(), badge = if (alerts > 0) "$alerts" else null) { vm.go(Screen.Alerts) }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BigButton("👪", "परिवार", "Patients", modifier = Modifier.weight(1f)) { vm.go(Screen.Patients) }
            BigButton("📖", "रजिस्टर", "Visit register", modifier = Modifier.weight(1f)) { vm.go(Screen.History()) }
        }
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

@Composable
fun VisitCard(v: Visit, p: Patient?) {
    Card(border = if (v.danger.isNotEmpty()) Red else Color.Transparent) {
        Text(
            "${LocalDate.ofEpochDay(v.day).format(DateTimeFormatter.ofPattern("d MMM"))} · ${Rules.typeLabel(v.type)}",
            fontSize = 14.sp, color = Ink.copy(alpha = 0.6f),
        )
        Text("${p?.let { kindIcon(it.kind) } ?: "❔"} ${p?.fullName ?: "नाम बाकी / name pending"}", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        val s = Rules.summary(v, "").trimStart(',', ' ')
        if (s.isNotBlank()) Text(s, fontSize = 17.sp)
        if (v.status == "PENDING") Text("🔄 सिंक बाकी / sync pending: “${v.transcript.ifBlank { "audio" }}”", color = Saffron, fontSize = 15.sp)
        v.danger.forEach { Text("⚠️ $it", color = Red, fontWeight = FontWeight.Bold, fontSize = 16.sp) }
        if (v.flags.isNotEmpty()) Text("❓ बाकी / missing: ${v.flags.joinToString()}", color = Saffron, fontSize = 14.sp)
    }
}

@Composable
fun HistoryScreen(vm: AppVm, s: Screen.History) {
    val visits by vm.visits.collectAsState()
    val patients by vm.patients.collectAsState()
    val byId = patients.associateBy { it.id }
    val p = s.patientId?.let { byId[it] }
    val shown = visits.filter { (s.patientId == null || it.patientId == s.patientId) && (!s.pregOnly || it.type == "pregnancy_check") }
    Page(vm, if (p != null) kindIcon(p.kind) else "📖", p?.fullName ?: if (s.pregOnly) "गर्भावस्था रजिस्टर" else "विज़िट रजिस्टर",
        if (p != null) "Visit history" else if (s.pregOnly) "Pregnancy register" else "Visit register") {
        if (p == null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(!s.pregOnly, { vm.go(Screen.History(null, false)) }, { Text("📖 सब / All", fontSize = 18.sp) })
            FilterChip(s.pregOnly, { vm.go(Screen.History(null, true)) }, { Text("🤰 गर्भ / Pregnancy", fontSize = 18.sp) })
        }
        if (shown.isEmpty()) Text("अभी कोई विज़िट नहीं / No visits yet", fontSize = 20.sp)
        LazyColumn { items(shown) { VisitCard(it, it.patientId?.let(byId::get)) } }
    }
}

@Composable
fun PlanScreen(vm: AppVm) {
    val patients by vm.patients.collectAsState()
    val visits by vm.visits.collectAsState()
    val due = remember(patients, visits) { Rules.dueList(patients, visits) }
    Page(vm, "📋", "आज के विज़िट (${due.size})", "Today's due visits") {
        BigButton("🔊", "सुनाओ", "Read aloud", bg = Green, fg = Color.White, modifier = Modifier.fillMaxWidth()) { vm.readPlan() }
        Spacer(Modifier.height(8.dp))
        if (due.isEmpty()) Text("आज कोई विज़िट बाकी नहीं 🎉 / Nothing due today", fontSize = 20.sp)
        LazyColumn {
            items(due) { d ->
                Card(onClick = { vm.go(Screen.History(d.patient.id)) }) { Label(kindIcon(d.patient.kind), d.patient.fullName, d.reason) }
            }
        }
    }
}

@Composable
fun MoneyScreen(vm: AppVm) {
    val visits by vm.visits.collectAsState()
    val rates by vm.rates.collectAsState()
    val verified by vm.verifiedMonth.collectAsState()
    val month = LocalDate.now()
    val monthKey = "${month.year}-${month.monthValue}"
    val lines = remember(visits, rates) { Rules.claim(visits, rates) }
    Page(vm, "💰", "मेरा पैसा — ${month.format(DateTimeFormatter.ofPattern("MMMM", Locale("hi", "IN")))}", "Monthly incentive claim") {
        LazyColumn {
            item {
                BigButton("🔊", "सुनाओ", "Read aloud", bg = Green, fg = Color.White, modifier = Modifier.fillMaxWidth()) { vm.readMoney() }
                Text("दर बदलने के लिए − / + दबाएँ · Tap − / + to edit rates (demo rates)", fontSize = 13.sp, color = Ink.copy(alpha = 0.6f), modifier = Modifier.padding(top = 8.dp))
            }
            items(lines) { l ->
                Card {
                    Text(l.rate.label, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${l.count} × ", fontSize = 20.sp)
                        RateBtn("−") { vm.changeRate(l.rate, -10) }
                        Text("₹${l.rate.rupees}", fontSize = 20.sp, modifier = Modifier.padding(horizontal = 8.dp))
                        RateBtn("+") { vm.changeRate(l.rate, 10) }
                        Spacer(Modifier.weight(1f))
                        Text("₹${l.amount}", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Green)
                    }
                }
            }
            item {
                Card(border = Green) {
                    Label("🧾", "कुल: ₹${lines.sumOf { it.amount }}", "Total claim this month", big = true)
                }
                Spacer(Modifier.height(8.dp))
                if (verified == monthKey)
                    Label("✅", "ANM द्वारा सत्यापित", "Verified by ANM", color = Green)
                else
                    BigButton("✍️", "ANM सत्यापन करें", "ANM: tap to verify this claim", modifier = Modifier.fillMaxWidth()) { vm.verifyMonth(monthKey) }
            }
        }
    }
}

@Composable
fun RateBtn(t: String, onClick: () -> Unit) =
    Text(t, fontSize = 26.sp, fontWeight = FontWeight.Bold, modifier = Modifier.size(52.dp).clip(CircleShape).background(Cream).clickable(onClick = onClick).wrapContentSize())

@Composable
fun AlertsScreen(vm: AppVm) {
    val visits by vm.visits.collectAsState()
    val patients by vm.patients.collectAsState()
    val byId = patients.associateBy { it.id }
    val list = visits.filter { it.status == "SAVED" && it.danger.isNotEmpty() }
    Page(vm, "⚠️", "अलर्ट", "Danger signs found in visits") {
        if (list.isEmpty()) Text("कोई खतरे का संकेत नहीं ✅ / No danger signs", fontSize = 20.sp)
        LazyColumn { items(list) { VisitCard(it, it.patientId?.let(byId::get)) } }
    }
}

@Composable
fun DangerScreen(vm: AppVm, act: MainActivity, s: Screen.Danger) {
    Column(
        Modifier.fillMaxSize().background(Red).systemBarsPadding().padding(20.dp).verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("⚠️", fontSize = 90.sp)
        Text("खतरे का संकेत!", fontSize = 36.sp, fontWeight = FontWeight.Bold, color = Color.White)
        Text("Danger sign — ${s.name}", fontSize = 16.sp, color = Color.White)
        Spacer(Modifier.height(12.dp))
        s.reasons.forEach { Text("• $it", fontSize = 20.sp, color = Color.White) }
        Spacer(Modifier.height(12.dp))
        Text("आज ही ANM दीदी को बताएँ या 108 बुलाएँ।", fontSize = 22.sp, color = Color.White, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Text("Refer today. This app does not diagnose.", fontSize = 13.sp, color = Color.White.copy(alpha = 0.8f))
        Spacer(Modifier.height(20.dp))
        BigButton("📞", "ANM को कॉल करो", "Call ANM", fg = Red, modifier = Modifier.fillMaxWidth().height(110.dp)) { act.dial(BuildConfig.ANM_PHONE) }
        Spacer(Modifier.height(14.dp))
        BigButton("🚑", "108 कॉल करो", "Call ambulance 108", fg = Red, modifier = Modifier.fillMaxWidth().height(110.dp)) { act.dial("108") }
        Spacer(Modifier.height(20.dp))
        Text("ठीक है, वापस / Back", fontSize = 18.sp, color = Color.White, modifier = Modifier.clickable { vm.go(Screen.Home) }.padding(16.dp))
    }
}
