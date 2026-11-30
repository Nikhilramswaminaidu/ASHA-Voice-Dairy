// The voice loop: speak -> transcribe (browser) -> extract (server) -> ask missing -> read back -> confirm -> save.
// Nothing is saved until she says "haan" or taps the button. Danger signs are fixed rules (dangerRules.js), never AI.
// Same flow as AppVm.kt in the Android app: all six register forms, new patients, hand-fill, speak-to-fill.
import * as F from '/src/forms.js';
import { danger } from '/src/dangerRules.js';
import * as Demo from '/src/demo.js';
import { dueList, claim, earnedOn, upcoming, visitPay, planSpeech, moneySpeech, claimText } from './plan.js';

const $ = id => document.getElementById(id);
const el = (tag, props = {}, ...kids) => { const e = Object.assign(document.createElement(tag), props); e.append(...kids.filter(k => k != null)); return e; };

// ---------- Storage: localStorage, seeded with the demo village ----------
const KEY = 'asha-demo-v1', SENT = 'asha-claim-sent';
let db;
function load() {
  try { db = JSON.parse(localStorage.getItem(KEY)); } catch { db = null; }
  if (!db) { const t = Demo.today(); db = { patients: Demo.patients(t), visits: Demo.visits(t) }; persist(); }
}
const persist = () => localStorage.setItem(KEY, JSON.stringify(db));
const patient = id => db.patients.find(p => p.id === id);
const nameOf = id => F.fullName(patient(id) ?? { name: '?', family: '' });
const visitName = v => v.patientId != null ? nameOf(v.patientId) : v.values.woman_name ?? 'नाम बाकी';
const isoDay = d => new Date(d * 864e5).toISOString().slice(0, 10);

// ---------- Speaking: always show the text too, and keep a log of the visit ----------
let voice = null;
const pickVoice = () => { voice = speechSynthesis.getVoices().find(v => v.lang.replace('_', '-').startsWith('hi')) ?? null; };
if ('speechSynthesis' in window) { pickVoice(); speechSynthesis.onvoiceschanged = pickVoice; }
function log(text, who) {
  $('log').querySelector('.empty')?.remove();
  $('log').append(el('li', { className: who, textContent: text }));
  $('log').scrollTop = $('log').scrollHeight;
}
function speak(text) {
  if (!('speechSynthesis' in window)) return;
  speechSynthesis.cancel();
  const u = new SpeechSynthesisUtterance(text.replace(/[✓✅⚠️🚨🎤]/gu, ''));
  u.lang = 'hi-IN'; if (voice) u.voice = voice;
  speechSynthesis.speak(u);
}
function say(hi, en = '', who = 'app') {
  $('say').textContent = hi; $('sayEn').textContent = en;
  document.querySelectorAll('.sayNow').forEach(e => { e.textContent = hi; });
  log(hi, who);
  speak(hi);
}
const buzz = ms => navigator.vibrate?.(ms);

// ---------- The visit loop ----------
let s = fresh();
function fresh() { return { stage: 'idle', form: null, values: {}, patient: null, candidates: [], asking: null, skipped: new Set(), pending: '', transcript: '', heardName: '', candidateIds: [] }; }
const all = () => ({ ...s.values, ...F.computed(s.form, s.patient, Demo.today(), s.values) });
const missingNow = () => F.toAsk(s.form, all()).filter(f => !s.skipped.has(f.id));

async function extract(text, extra = {}) {
  const res = await fetch('/api/extract', { method: 'POST', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ text, patients: db.patients, today: isoDay(Demo.today()), ...extra }) });
  if (!res.ok) throw new Error('extract ' + res.status);
  return res.json();
}
const update = async text => {
  const x = await extract(text, { form: s.form, current: s.values, asking: s.asking });
  s.values = x.values;
  x.unknown?.forEach(id => s.skipped.add(id)); // "pata nahi" = blank, not asked again
};

async function handle(text) {
  text = text.trim();
  if (!text) return;
  $('live').hidden = false; $('live').textContent = '🗣️ ' + text;
  log(text, 'her');
  try {
    if (s.stage === 'idle') {
      const cmd = F.command(text);
      if (cmd) return readAloud(cmd);
      return onFirst(await extract(s.pending ? s.pending + ' ' + text : text), text);
    }
    if (s.stage === 'unclear') { // she repeats only the garbled part
      if (!F.skip(text)) await update(`Dobara bola (${s.unclear}): ${text}`);
      return resolve();
    }
    if (s.stage === 'which') return pickByName(text);
    if (s.stage === 'new') return F.isYes(text) ? addNew() : askWho();
    if (s.stage === 'ask') {
      const sk = F.skip(text);
      if (sk === 'all') { missingNow().forEach(f => s.skipped.add(f.id)); return next(); }
      s.skipped.add(s.asking); // each question is asked once
      if (!sk) await update(`Sawal (${s.asking}): ${F.form(s.form).fields.find(f => f.id === s.asking)?.ask_hi}\nJawab: ${text}`);
      return next();
    }
    if (s.stage === 'confirm') {
      if (F.isYes(text)) return save();
      if (text.split(/\s+/).length <= 2) { s.stage = 'correct'; showConfirm(false); return say('क्या बदलना है? बोलिए।', 'What should change? Say it.'); }
    }
    // 'correct', or a correction said straight away ("nahi, BP 124 by 82 tha")
    await update(`Sudhaar (correction): ${text}`); return next();
  } catch (e) {
    console.error(e);
    say('सर्वर से जुड़ नहीं पाए। फिर से कोशिश करें।', 'Could not reach the server. Try again.');
  }
}

function onFirst(x, text) {
  if (!x.form) { s.pending = (s.pending + ' ' + text).trim(); return say('किसके घर गईं? नाम बोलिए।', 'Whose home did you visit? Say the name.'); }
  Object.assign(s, { form: x.form, values: x.values, transcript: (s.pending + ' ' + text).trim(), pending: '', heardName: x.heardName ?? '', candidateIds: x.candidateIds ?? [] });
  x.unknown?.forEach(id => s.skipped.add(id));
  $('live').textContent += `   · ${F.icon[x.form]} ${F.shortHi[x.form]} · ${x.provider === 'fallback' ? 'built-in parser' : x.provider}`;
  if (x.unclear) { s.stage = 'unclear'; s.unclear = x.unclear; return say(`"${x.unclear}" साफ़ नहीं सुना। सिर्फ़ वह फिर से बोलिए।`, `Didn't catch "${x.unclear}". Say just that part again.`); }
  resolve();
}

/**
 * Name -> patient (AppVm.resolvePatient). The AI's heard name, then her whole first sentence (a name she already said is
 * never asked again), each against patients who fit the form and then the whole village; then the AI's guesses.
 */
function resolve() {
  if (s.form === 'pregnancy_registration') { s.patient = null; return next(); } // PW-1 creates the woman on save
  const pool = F.eligible(s.form, db.patients);
  let options = [s.heardName, s.transcript].filter(Boolean).map(t => {
    const m = F.matchPatients(t, pool); return m.length ? m : F.matchPatients(t, db.patients);
  }).find(m => m.length) ?? db.patients.filter(p => s.candidateIds.includes(p.id));
  options = options.filter(p => F.firstNameFits(s.heardName, p));
  if (options.length === 1) return pick(options[0]);
  if (options.length > 1) {
    s.stage = 'which'; s.candidates = options.slice(0, 3); showChoices(s.candidates);
    return say(`${s.candidates.map(F.fullName).join(' या ')}?`, 'Which one? Tap or say the name.');
  }
  offerNew(F.nameOnly(s.heardName)) || askWho();
}
function askWho() {
  s.stage = 'which'; s.candidates = F.eligible(s.form, db.patients); showChoices(s.candidates);
  say('किसके घर गई थीं? नाम बोलिए।', 'Whose home? Tap or say the name.');
}
function pickByName(text) {
  const m = F.matchPatients(text, s.candidates);
  const any = m.length ? m : F.matchPatients(text, db.patients);
  if (any.length === 1) return pick(any[0]);
  if (any.length > 1) { s.candidates = any.slice(0, 3); showChoices(s.candidates); return say(`${s.candidates.map(F.fullName).join(' या ')}?`, 'Which one?'); }
  offerNew(F.nameOnly(text)) || say('समझ नहीं आया। नाम पर टैप करें।', 'Not understood. Tap the name.');
}
/** "Kajal list mein nahi hai. Nayi jod doon?" Yes -> a draft patient that save() adds to the village. */
function offerNew(name) {
  if (!name) return false;
  s.stage = 'new'; s.newName = name;
  showChoices([]); $('choices').hidden = false;
  $('choices').replaceChildren(btn(`➕ हाँ, ${name} को जोड़ें`, () => { log('हाँ', 'her'); addNew(); }, 'btn yes'), btn('❌ नहीं', () => { log('नहीं', 'her'); askWho(); }, 'btn no'));
  say(`${name} आपकी सूची में नहीं है। नई जोड़ दूँ? हाँ या नहीं बोलिए।`, `${name} is not in your village list. Add as a new patient?`);
  return true;
}
function addNew() { pick({ id: null, name: s.newName, family: 'नया परिवार', kind: F.kindsFor[s.form]?.[0] ?? 'PREG' }); }

function pick(p) {
  s.patient = p; showChoices([]); next();
}

function next() {
  const m = missingNow();
  if (m.length) { s.stage = 'ask'; s.asking = m[0].id; showConfirm(false); return say(m[0].ask_hi, `Missing: ${m[0].label} (say "chhodo" to skip, "bas" to skip the rest)`); }
  s.stage = 'confirm'; s.asking = null; showConfirm(true);
  const left = F.toAsk(s.form, all()).length;
  const name = s.patient ? F.fullName(s.patient) : s.values.woman_name ?? 'नई महिला';
  say(`${F.summary(s.form, s.values, name)}${left ? `। ${left} जानकारी बाकी है` : ''}।\nसही है? सेव करूँ?`, 'Read-back. Correct? Say "haan" or tap Yes to save.');
}

/** Said after saving: the rupees this visit added to the claim, if any. */
function paySaid(visit) {
  const r = visitPay(db.visits, db.patients, Demo.today()).find(x => x.visit.id === visit.id);
  return r?.rupees ? ` ₹${r.rupees} दावे में जुड़े।` : '';
}

function save() {
  const { visit, fired } = commit({ form: s.form, values: s.values, patient: s.patient, day: Demo.today(), transcript: s.transcript });
  const name = visitName(visit);
  s = fresh();
  showConfirm(false); showChoices([]); refresh();
  buzz(100);
  say(`✓ ${name} की विज़िट सेव हो गई।${paySaid(visit)}`, 'Saved to the register.', 'ok');
  if (fired.length) showAlert(fired, name);
}

/**
 * Write one visit to the register (AppVm.save + filled). Registration creates the woman; a patient offered during the
 * visit joins the village; a delivery makes her a mother and adds the baby. Editing a saved visit only rewrites it.
 */
function commit({ form, values, patient: p, day, old = null, transcript = '' }) {
  const newId = () => Math.max(0, ...db.patients.map(x => x.id)) + 1;
  if (!old && form === 'pregnancy_registration') {
    p = { id: newId(), name: values.woman_name ?? 'नई महिला', family: values.husband_name ? `${values.husband_name} ka parivaar` : 'नया परिवार',
      kind: 'PREG', lmpDay: values.lmp_date ? F.epochDay(values.lmp_date) : null };
    db.patients.push(p);
  }
  if (p && p.id == null) { p = { ...p, id: newId() }; db.patients.push(p); }
  const v = { ...values, ...F.computed(form, p, day, values) };
  const prev = db.visits.filter(x => x.patientId === p?.id && x.form === 'pnc_hbnc_visit' && x.id !== old?.id && x.values.baby_weight_kg)
    .sort((a, b) => a.day - b.day).at(-1);
  const ageMonths = p?.birthDay != null ? Math.floor((day - p.birthDay) / 30.4) : null;
  const fired = danger(form, v, prev ? Number(prev.values.baby_weight_kg) : null, ageMonths);
  const visit = { id: old?.id ?? Date.now(), patientId: p?.id ?? null, day, createdAt: old?.createdAt ?? Date.now(), form, values: v,
    danger: fired, flags: F.missing(form, v).map(f => f.id), transcript: F.redactHiv(transcript) };
  db.visits = [...db.visits.filter(x => x.id !== visit.id), visit];

  if (!old && form === 'delivery_outcome' && p) { // PW-3: she becomes a mother, the baby joins the list
    const d = values.delivery_date ? F.epochDay(values.delivery_date) : day, home = values.delivery_place === 'home';
    Object.assign(patient(p.id), { kind: 'MOTHER', birthDay: d, homeBirth: home });
    db.patients.push({ id: newId(), name: p.name.split(' ')[0] + (values.baby_sex === 'female' ? ' ki beti' : ' ka beta'), family: p.name,
      kind: 'NEWBORN', birthDay: d, homeBirth: home, motherId: p.id });
  }
  persist();
  return { visit, fired };
}

// ---------- Assistant UI pieces ----------
function showConfirm(on) { $('confirm').hidden = !on; }
function showChoices(list) {
  $('choices').hidden = !list.length;
  $('choices').replaceChildren(...list.slice(0, 6).map(p => btn(`${F.kindIcon[p.kind] ?? '👤'} ${F.fullName(p)}`, () => { log(F.fullName(p), 'her'); pick(p); })));
}
function btn(text, onclick, cls = 'btn') { return el('button', { type: 'button', className: cls, textContent: text, onclick }); }

function showAlert(ids, name = '') {
  const refer = ids.some(F.refers);
  $('alert').classList.toggle('advise', !refer);
  $('alertTitle').textContent = (refer ? 'खतरे का संकेत' : 'ध्यान दें') + (name ? ` · ${name}` : '');
  $('alertMsgs').replaceChildren(...ids.map(id => el('p', { className: 'msg', textContent: F.rule(id).say_hi })));
  $('alert').hidden = false;
  $('alertOk').focus();
  if (refer) buzz([600, 200, 600, 200, 600]);
  say(ids.map(id => F.rule(id).say_hi).join(' '), refer ? 'Danger sign. Refer to the ANM today or call 108.' : 'Advice for this visit.');
}
$('alertOk').onclick = () => { $('alert').hidden = true; };
addEventListener('keydown', e => { if (e.key === 'Escape') $('alert').hidden = true; });

// ---------- Mic: webkitSpeechRecognition, hi-IN, continuous, live interim text. One recogniser for every page. ----------
const SR = window.SpeechRecognition || window.webkitSpeechRecognition;
let rec = null;
/** Listen until she taps again; [show] gets live text, [onState] on/off, [onFinal] the whole transcript. */
function listen(onFinal, show, onState) {
  if (!SR) return false;
  if (rec) { rec.stop(); return true; }
  speechSynthesis?.cancel();
  let heard = '';
  rec = new SR(); rec.lang = 'hi-IN'; rec.continuous = true; rec.interimResults = true;
  rec.onresult = e => {
    let fin = '', interim = '';
    for (const r of e.results) (r.isFinal ? (fin += r[0].transcript + ' ') : (interim += r[0].transcript));
    heard = fin; show(fin, interim);
    if (onFinal === handle && s.stage === 'confirm' && F.isYes(fin)) rec.stop(); // "haan" ends listening at once
  };
  rec.onerror = e => {
    const why = { 'not-allowed': 'Mic is blocked', 'service-not-allowed': 'Mic is blocked', 'audio-capture': 'No microphone found', network: 'Voice needs internet' }[e.error];
    if (!why) return;
    show('', why + ': type instead');
    if (onFinal === handle) { $('micSub').textContent = why + ': type below'; $('typed').focus(); }
  };
  rec.onend = () => { rec = null; onState(false); if (heard.trim()) onFinal(heard); };
  rec.start(); onState(true); buzz(60);
  return true;
}
$('mic').onclick = () => {
  const ok = listen(handle, (fin, interim) => { $('live').hidden = false; $('live').replaceChildren('🗣️ ' + fin, el('i', { textContent: interim })); }, on => {
    $('mic').classList.toggle('on', on);
    $('micIcon').textContent = on ? '⏹️' : '🎤';
    $('micText').textContent = on ? 'सुन रही हूँ…' : 'बोलें';
    if (on) $('micSub').textContent = 'Listening… tap to stop';
    else if ($('micSub').textContent.startsWith('Listening')) $('micSub').textContent = 'Tap to speak · Chrome / Edge'; // keeps a mic error showing
  });
  if (!ok) { $('micText').textContent = 'नीचे लिखें'; $('micSub').textContent = 'Voice needs Chrome or Edge: type below'; $('typed').focus(); }
};

$('typeForm').onsubmit = e => { e.preventDefault(); const v = $('typed').value; $('typed').value = ''; handle(v); };
// Demo buttons: a fresh visit with a fixed sentence, through the same loop as the mic.
document.querySelectorAll('[data-demo]').forEach(b => { b.onclick = () => { if (rec) return; s = fresh(); showConfirm(false); showChoices([]); handle(b.dataset.demo); }; });
$('yes').onclick = () => { log('हाँ', 'her'); save(); };
$('no').onclick = () => handle('nahi');
$('reset').onclick = () => { if (confirm('डेमो गाँव रीसेट करें? सेव की हुई विज़िट हट जाएँगी।\nReset demo village? Saved visits will be removed.')) { localStorage.removeItem(KEY); localStorage.removeItem(SENT); location.hash = '#/'; location.reload(); } };

/** "Kiske ghar jaana hai?" / "Kitna paisa?": open the page and read it out. */
function readAloud(what) {
  if (what === 'plan') { location.hash = '#/plan'; say(planSpeech(dueList(db.patients, db.visits, Demo.today()), F.fullName)); }
  else { location.hash = '#/money'; say(moneySpeech(claim(db.visits, db.patients, Demo.today()))); }
}

// ---------- Tables and pages computed from saved visits ----------
const date = d => new Date(d * 864e5).toLocaleDateString('en-IN', { day: 'numeric', month: 'short', year: 'numeric' });
const pills = list => el('div', { className: 'pills' }, ...list.map(([t, c]) => el('span', { className: 'pill ' + (c ?? ''), textContent: t })));
function table(head, rows, empty) {
  if (!rows.length) return el('p', { className: 'empty', textContent: empty });
  return el('div', { className: 'tableWrap' }, el('table', {},
    el('thead', {}, el('tr', {}, ...head.map(h => el('th', { textContent: h, className: h.startsWith('₹') ? 'num' : '' })))),
    el('tbody', {}, ...rows)));
}
const tr = (cells, cls = '', href = null) => {
  const r = el('tr', { className: cls + (href ? ' click' : '') }, ...cells.map(c => c instanceof Node ? el('td', {}, c) : el('td', { textContent: c ?? '' })));
  if (href) r.onclick = e => { if (!e.target.closest('a,button')) location.hash = href; };
  return r;
};
const strong = (t, sub, href) => el('div', {}, href ? el('a', { href, className: 'name' }, el('b', { textContent: t })) : el('b', { textContent: t }), sub ? el('small', { textContent: sub }) : null);
const head = (h1, sub, ...extra) => el('div', { className: 'pageHead' }, el('h1', { textContent: h1 }), el('p', { className: 'sub', textContent: sub }), ...extra);
const link = (text, href, cls = 'btn') => el('a', { className: cls, href, textContent: text });

function duePills(d) {
  return pills([...(d.risk ? [['⚠️ जोखिम / high risk', 'danger']] : []), ...(d.waitingDays >= 7 ? [[`⏰ ${d.waitingDays} दिन से बाकी`]] : []),
    ...(d.rupees ? [[`💰 ₹${d.rupees} मिलेगा`, 'money']] : [])]);
}
function visitPills(v) {
  const fired = v.danger.map(F.rule).filter(Boolean);
  return pills([...fired.map(r => [(F.refers(r.id) ? '⚠️ ' : '💬 ') + r.id.replace(/_/g, ' '), F.refers(r.id) ? 'danger' : 'money']),
    ...(v.flags?.length ? [[`❓ ${v.flags.length} बाकी / missing`]] : []), ...(!fired.length && !v.flags?.length ? [['✓ saved', 'ok']] : [])]);
}
function visitTable(list, empty = 'कोई विज़िट नहीं मिली / No visits found') {
  return table(['तारीख / Date', 'नाम / Patient', 'फ़ॉर्म / Form', 'जाँच / Readings', 'स्थिति / Status'], list.map(v =>
    tr([date(v.day), strong(visitName(v), null, v.patientId != null ? `#/patient/${v.patientId}` : null), strong(`${F.icon[v.form] ?? '📄'} ${F.shortHi[v.form] ?? v.form}`, F.shortEn[v.form]),
      F.summary(v.form, v.values, '').replace(/^, /, ''), visitPills(v)], v.danger.some(F.refers) ? 'risk' : '', `#/visit/${v.id}`)), empty);
}
function patientStatus(p, t = Demo.today()) {
  if (p.kind === 'PREG') return p.lmpDay != null ? `${Math.floor((t - p.lmpDay) / 7)} हफ़्ते / weeks pregnant` : 'गर्भवती / pregnant';
  if (p.kind === 'NEWBORN') return `${t - p.birthDay} दिन का / days old`;
  if (p.kind === 'CHILD') return `${Math.floor((t - p.birthDay) / 30)} महीने का / months old`;
  if (p.kind === 'MOTHER') return `प्रसव ${t - p.birthDay} दिन पहले · ${p.homeBirth ? 'घर पर / home' : 'अस्पताल में / facility'}`;
  return 'योग्य दंपति / eligible couple';
}

const PAGES = {
  home() {
    const due = dueList(db.patients, db.visits, Demo.today()).slice(0, 4);
    $('duePreview').replaceChildren(due.length ? el('div', { className: 'mini' }, ...due.map(d =>
      el('div', {}, strong(F.fullName(d.patient), d.reason, `#/patient/${d.patient.id}`), duePills(d)))) : el('p', { className: 'empty', textContent: '✅ आज कोई विज़िट बाकी नहीं' }));
  },
  plan() {
    const due = dueList(db.patients, db.visits, Demo.today());
    $('planBody').replaceChildren(table(['#', 'नाम / Patient', 'विज़िट / Visit due', 'Priority', '₹ मिलेगा'], due.map((d, i) =>
      tr([String(i + 1), strong(F.fullName(d.patient), d.patient.family), d.reason, duePills(d), d.rupees ? `₹${d.rupees}` : '–'], d.risk ? 'risk' : '', `#/patient/${d.patient.id}`)),
      '✅ आज कोई विज़िट बाकी नहीं / Nothing due today'));
  },
  patients() {
    const count = id => db.visits.filter(v => v.patientId === id);
    $('patientsBody').replaceChildren(table(['', 'नाम / Name', 'स्थिति / Status', 'विज़िट / Visits', 'आखिरी / Last visit'], db.patients.map(p => {
      const vs = count(p.id).sort((a, b) => a.day - b.day);
      return tr([F.kindIcon[p.kind], strong(F.fullName(p), p.family, `#/patient/${p.id}`), patientStatus(p), String(vs.length),
        vs.length ? date(vs.at(-1).day) : '–'], vs.at(-1)?.danger.some(F.refers) ? 'risk' : '', `#/patient/${p.id}`);
    }), ''));
  },
  patient(id) {
    const p = patient(Number(id));
    if (!p) return void (location.hash = '#/patients');
    const vs = db.visits.filter(v => v.patientId === p.id).sort((a, b) => b.day - a.day || b.createdAt - a.createdAt);
    $('patientBody').replaceChildren(head(`${F.kindIcon[p.kind]} ${F.fullName(p)}`, `${p.family} · ${patientStatus(p)}`),
      el('div', { className: 'actions' }, link('✍️ नई विज़िट भरें / New visit for her', `#/edit/new/p${p.id}`), link('🎤 बोलकर भरें / Speak to fill', `#/edit/new/p${p.id}/listen`, 'btn no')),
      el('div', { className: 'panel' }, visitTable(vs, 'अभी कोई विज़िट नहीं / No visits yet')));
  },
  register() {
    const q = $('q').value.trim().toLowerCase(), f = $('formFilter').value;
    const list = [...db.visits].sort((a, b) => b.day - a.day || b.createdAt - a.createdAt)
      .filter(v => (!f || v.form === f) && (!q || visitName(v).toLowerCase().includes(q)));
    $('registerBody').replaceChildren(visitTable(list));
  },
  visit(id) {
    const v = db.visits.find(x => x.id === Number(id));
    if (!v) return void (location.hash = '#/register');
    const form = F.form(v.form), p = patient(v.patientId);
    const rows = form.fields.filter(f => f.type !== 'patient_ref' && (f.id in v.values || F.askWhenOk(f, v.values))).map(f => {
      const val = v.values[f.id] ?? (f.id === 'visit_date' ? isoDay(v.day) : null);
      return tr([val != null ? (f.computed ? '⚙️' : '✅') : f.required ? '❓' : '·', f.label, val != null ? F.pretty(f, val) : '—'], val == null && f.required ? 'missing' : '');
    });
    $('visitBody').replaceChildren(...[
      head(`${F.icon[v.form]} ${visitName(v)}`, `${form.title} · ${form.register} · ${date(v.day)}`),
      el('div', { className: 'actions' }, link('✏️ बदलें / Edit this form', `#/edit/${v.id}`), link('🎤 बोलकर भरें / Speak to fill', `#/edit/${v.id}/listen`, 'btn no'),
        p ? link(`${F.kindIcon[p.kind]} ${F.fullName(p)}: सब विज़िट / history`, `#/patient/${p.id}`, 'btn ghost') : null),
      ...v.danger.map(F.rule).filter(Boolean).map(r => el('div', { className: 'panel ' + (F.refers(r.id) ? 'dangerCard' : 'adviceCard') }, (F.refers(r.id) ? '⚠️ ' : '💬 ') + r.say_hi)),
      el('div', { className: 'panel' }, table(['', 'जानकारी / Field', 'मान / Value'], rows, ''),
        el('p', { className: 'sub', textContent: '✅ filled · ⚙️ computed · ❓ required, still blank' })),
      v.transcript ? el('div', { className: 'panel' }, el('small', { textContent: 'बोला गया / what she said' }), el('p', { className: 'quote', textContent: `“${v.transcript}”` })) : null].filter(Boolean));
  },
  edit(id, a, b) { openEditor(id, a, b); },
  money() {
    const t = Demo.today(), lines = claim(db.visits, db.patients, t), total = lines.reduce((x, l) => x + l.amount, 0);
    const month = new Date(t * 864e5).toLocaleDateString('en-IN', { month: 'long', year: 'numeric' }), monthKey = isoDay(t).slice(0, 7);
    const coming = upcoming(db.visits, db.patients), text = claimText(lines, nameOf, month);
    $('moneyBody').replaceChildren(...[
      el('div', { className: 'claimTop' },
        el('div', { className: 'panel total' }, el('small', { textContent: `इस महीने का दावा / Claim for ${month}` }), el('div', { className: 'fig', textContent: `₹${total}` })),
        el('div', { className: 'panel' }, el('small', { textContent: '☀️ आज की कमाई / Earned today' }), el('div', { className: 'fig', textContent: `₹${earnedOn(lines, t)}` })),
        el('div', { className: 'panel' }, el('small', { textContent: '⏳ आगे मिलेगा / Still to earn' }), el('div', { className: 'fig', textContent: `₹${coming.reduce((x, u) => x + u.rupees, 0)}` }))),
      el('div', { className: 'panel' },
        table(['काम / Activity', 'गिनती / Count', 'दर / Rate', 'सबूत / Evidence', '₹ राशि'], lines.map(l =>
          tr([strong(l.label, l.en), l.type === 'routine' ? 'हर माह / monthly' : String(l.count), `₹${l.rupees}`,
            l.evidence.length ? pills(l.evidence.map(v => [`${date(v.day)} · ${nameOf(v.patientId)}`, 'money'])) : '–',
            el('b', { textContent: `₹${l.amount}`, className: 'num' })])), ''),
        el('div', { className: 'actions' },
          btn('📤 ANM को भेजें / Send claim to ANM', () => sendClaim(text, monthKey)),
          btn('🔊 सुनाओ / Read aloud', () => readAloud('money'), 'btn no'),
          btn('⬇️ डाउनलोड / Download', () => download(text), 'btn no'),
          btn('🖨️ प्रिंट / Print', () => print(), 'btn no')),
        localStorage.getItem(SENT) === monthKey ? el('p', { className: 'sent', textContent: '📤 भेजा गया · ANM सत्यापन बाकी / Sent, waiting for ANM verification' }) : null),
      el('div', { className: 'panel' }, el('div', { className: 'panelHead' }, el('h2', { textContent: '🧾 हर विज़िट का पैसा' }), el('small', { textContent: 'What each visit this month earns' })),
        table(['तारीख / Date', 'नाम / Patient', 'फ़ॉर्म / Form', 'किसलिए / For', '₹ राशि'], visitPay(db.visits, db.patients, t).map(r =>
          tr([date(r.visit.day), strong(visitName(r.visit), null, r.visit.patientId != null ? `#/patient/${r.visit.patientId}` : null), `${F.icon[r.visit.form] ?? '📄'} ${F.shortHi[r.visit.form] ?? r.visit.form}`,
            r.note, el('b', { textContent: `₹${r.rupees}`, className: 'num' })], '', `#/visit/${r.visit.id}`)), 'इस महीने कोई विज़िट नहीं / No visits this month')),
      coming.length ? el('div', { className: 'panel' }, el('div', { className: 'panelHead' }, el('h2', { textContent: '⏳ आगे मिलेगा' }), el('small', { textContent: 'Still to earn: finish these visits' })),
        table(['नाम / Patient', 'काम / Work', 'हो गया / Done', '₹ मिलेगा'], coming.map(u =>
          tr([strong(F.fullName(u.patient), u.patient.family, `#/patient/${u.patient.id}`), u.what, `${u.done} / ${u.need} visit`, `₹${u.rupees}`])), '')) : null].filter(Boolean));
  },
  alerts() {
    const list = db.visits.filter(v => v.danger.length).sort((a, b) => b.createdAt - a.createdAt);
    $('alertsBody').replaceChildren(table(['तारीख / Date', 'नाम / Patient', 'संकेत / Sign', 'क्या करें / What to do'], list.map(v =>
      tr([date(v.day), strong(visitName(v), F.shortHi[v.form]),
        pills(v.danger.map(id => [id.replace(/_/g, ' '), F.refers(id) ? 'danger' : 'money'])),
        v.danger.map(id => F.rule(id).say_hi).join(' ')], v.danger.some(F.refers) ? 'risk' : '', `#/visit/${v.id}`)),
      '✅ कोई अलर्ट नहीं / No danger signs'));
  },
  about() {},
};

async function sendClaim(text, monthKey) {
  localStorage.setItem(SENT, monthKey);
  if (navigator.share) { try { await navigator.share({ title: 'ASHA incentive claim', text }); } catch { /* she closed the share sheet */ } }
  else download(text);
  PAGES.money();
}
function download(text) {
  const a = el('a', { href: URL.createObjectURL(new Blob([text], { type: 'text/plain' })), download: 'asha-incentive-claim.txt' });
  a.click(); URL.revokeObjectURL(a.href);
}

// ---------- Hand-fill / edit a form (EditFormScreen). Values are cleaned with F.clean on save, same check as AI output. ----------
let ed = null;
function openEditor(id, a, b) {
  const old = id === 'new' ? null : db.visits.find(v => v.id === Number(id));
  if (id !== 'new' && !old) return void (location.hash = '#/register');
  const pre = a?.startsWith('p') ? patient(Number(a.slice(1))) : null; // #/edit/new/p5: a new visit for this patient
  ed = { old, formId: old?.form ?? (pre ? F.formForKind[pre.kind] : null), patientId: old?.patientId ?? pre?.id ?? null,
    values: { ...(old?.values ?? {}) }, transcript: old?.transcript ?? '' };
  renderEditor();
  if (a === 'listen' || b === 'listen') edMic();
}

function chips(options, selected, label, onTap) {
  return el('div', { className: 'chips' }, ...options.map(o => el('button', { type: 'button', className: 'chip' + (selected.includes(o) ? ' on' : ''),
    textContent: label(o), onclick: () => onTap(o), ariaPressed: String(selected.includes(o)) })));
}

/** One field's input, by type: chips for yes/no and choices, native date/time pickers, keyboard otherwise. */
function fieldInput(f, value, form) {
  const nice = o => o.replace(/_/g, ' ');
  const set = (v, rerender = true) => { if (v == null || v === '') delete ed.values[f.id]; else ed.values[f.id] = v; if (rerender) renderEditor(); };
  if (f.type === 'boolean') return chips(['yes', 'no'], [value], o => o === 'yes' ? '✅ हाँ / yes' : '❌ नहीं / no', o => set(o === value ? null : o));
  if (f.type === 'choice') return chips(f.options, [value], nice, o => set(o === value ? null : o));
  if (f.type === 'multi_choice') {
    const sel = (value ?? '').split(',').filter(Boolean);
    return chips(f.options, sel, nice, o => {
      const nextSel = sel.includes(o) ? sel.filter(x => x !== o) : o === 'none' ? ['none'] : [...sel.filter(x => x !== 'none'), o];
      set(f.options.filter(x => nextSel.includes(x)).join(','));
    });
  }
  // Re-render on change only when another question depends on this one (keeps focus and clicks working).
  const dependents = form.fields.some(x => x.ask_when?.startsWith(f.id + ' '));
  const input = el('input', { value: value ?? '', id: 'f-' + f.id,
    type: { number: 'number', date: 'date', time: 'time', phone: 'tel' }[f.type] ?? 'text', step: 'any', inputMode: f.type === 'number' ? 'decimal' : undefined });
  input.oninput = () => set(input.value, false);
  if (dependents) input.onchange = () => renderEditor();
  return el('div', { className: 'inputRow' }, input, f.unit ? el('span', { className: 'unit', textContent: f.unit }) : null);
}

/** Typed name -> patient: exact name, else the same phonetic matching as voice; no match = a new patient made on save. */
function typePatient(text, pool) {
  const t = text.trim();
  Object.assign(ed, { patientId: null, newName: null, ambiguous: [] });
  if (!t) return;
  const fits = list => F.matchPatients(t, list).filter(x => F.firstNameFits(t, x));
  const exact = db.patients.find(x => F.fullName(x).toLowerCase() === t.toLowerCase() || x.name.toLowerCase() === t.toLowerCase());
  const m = exact ? [exact] : (fits(pool).length ? fits(pool) : fits(db.patients));
  if (m.length === 1) ed.patientId = m[0].id;
  else if (m.length) ed.ambiguous = m;
  else ed.newName = t.replace(/(^|\s)\S/g, c => c.toUpperCase());
}

function patientPicker(formId) {
  const pool = F.eligible(formId, db.patients), p = patient(ed.patientId);
  const status = el('p', { className: 'hint', id: 'patientStatus', ariaLive: 'polite' });
  const show = () => {
    const q = patient(ed.patientId);
    status.className = 'hint' + (ed.newName ? ' new' : q ? ' ok' : '');
    status.textContent = q ? `✓ ${F.fullName(q)} · ${patientStatus(q)}`
      : ed.ambiguous?.length ? `कई नाम मिले: ${ed.ambiguous.slice(0, 3).map(F.fullName).join(', ')} — पूरा नाम लिखें या सूची से चुनें / Several match: type the full name or pick from the list`
      : ed.newName ? `➕ नई मरीज़: ${ed.newName} — सेव करने पर सूची में जुड़ जाएगी / New patient, added to the village on Save`
      : 'नाम लिखें, सुझाव की सूची से चुनें / Type the name or pick a suggestion';
  };
  const input = el('input', { id: 'patientName', type: 'text', autocomplete: 'off', value: p ? F.fullName(p) : ed.newName ?? '',
    placeholder: 'मरीज़ का नाम लिखें… / type the patient name' });
  input.setAttribute('list', 'patientNames');
  input.oninput = () => { typePatient(input.value, pool); show(); };
  show();
  return el('div', { className: 'pick' },
    el('label', { htmlFor: 'patientName', className: 'label', textContent: '👤 किसका? / Which patient?' }),
    el('div', { className: 'inputRow' }, input), el('datalist', { id: 'patientNames' }, ...pool.map(x => el('option', { value: F.fullName(x) }))),
    status);
}

function renderEditor() {
  const { old, formId, patientId, values } = ed;
  const form = formId ? F.form(formId) : null, p = patient(patientId);
  const needsPatient = form && formId !== 'pregnancy_registration';
  const allV = form ? { ...values, ...F.computed(formId, p, old?.day ?? Demo.today(), values) } : {};
  const fields = form ? form.fields.filter(f => F.asked(f) && F.askWhenOk(f, allV)) : [];
  const live = el('p', { className: 'live', id: 'edLive', hidden: true });
  const typed = el('input', { placeholder: 'या यहाँ लिखकर बताएँ… / or type the details', autocomplete: 'off' });
  $('editBody').replaceChildren(
    head(old ? '✏️ फ़ॉर्म बदलें' : '✍️ हाथ से भरें', form ? `${form.title} · ${form.register}` : 'Fill a form by hand: pick the form and the patient, then the details. Or tap the mic and say them.'),
    el('div', { className: 'grid2 editGrid' },
      el('div', { className: 'panel' },
        !old ? el('div', { className: 'pick' }, el('p', { className: 'label', textContent: '📄 कौन सा फ़ॉर्म? / Which form?' }),
          chips(F.forms().map(f => f.id), [formId], id => `${F.icon[id]} ${F.shortHi[id]}`, id => { if (id !== ed.formId) Object.assign(ed, { formId: id, values: {}, patientId: null, newName: null }); renderEditor(); })) : null,
        !old && needsPatient ? patientPicker(formId) : null,
        old && p ? el('p', { className: 'label', textContent: `${F.kindIcon[p.kind]} ${F.fullName(p)} · ${date(old.day)}` }) : null,
        form ? el('div', { className: 'fields' }, ...fields.map(f => el('div', { className: 'field' },
          el('label', { htmlFor: 'f-' + f.id, className: 'label', textContent: (F.important(formId, f) ? '❓ ' : '') + f.label }), fieldInput(f, values[f.id], form))))
          : el('p', { className: 'empty', textContent: 'ऊपर फ़ॉर्म चुनें, या 🎤 दबाकर बोलें। / Pick a form above, or tap 🎤 and speak.' }),
        form ? el('div', { className: 'actions' }, btn('💾 सेव करें / Save', saveEditor, 'btn yes'), old ? link('रद्द करें / Cancel', `#/visit/${old.id}`, 'btn ghost') : null) : null),
      el('div', { className: 'panel voice sticky' },
        el('div', { className: 'panelHead' }, el('h2', { textContent: '🎤 बोलकर भरें' }), el('small', { textContent: 'Speak to fill' })),
        el('p', { className: 'say sayNow', textContent: 'बटन दबाकर जानकारी बोलिए। AI सिर्फ़ वही भरेगा जो आप बोलेंगी।' }),
        el('p', { className: 'sub', textContent: 'AI fills only what you say, on top of what is there. Nothing is saved until you tap Save.' }),
        live,
        el('div', { className: 'micRow' }, el('button', { type: 'button', className: 'mic', id: 'edMic', ariaLabel: 'बोलकर भरें / Speak to fill', onclick: edMic }, el('span', { textContent: '🎤' }))),
        el('form', { className: 'type', onsubmit: e => { e.preventDefault(); const t = typed.value; typed.value = ''; dictate(t); } }, typed, el('button', { className: 'btn small', ariaLabel: 'Send', textContent: '➤' })))));
}

function edMic() {
  const ok = listen(dictate, (fin, interim) => { const l = $('edLive'); if (l) { l.hidden = false; l.replaceChildren('🗣️ ' + fin, el('i', { textContent: interim })); } },
    on => { const m = $('edMic'); if (m) { m.classList.toggle('on', on); m.firstChild.textContent = on ? '⏹️' : '🎤'; } });
  if (!ok) say('आवाज़ के लिए Chrome या Edge चाहिए। लिखकर बताइए।', 'Voice needs Chrome or Edge: type instead.');
}

/** Speak into the open form (AppVm.dictate): the AI picks the form and patient if none chosen, fills only what she says. */
async function dictate(text) {
  text = text.trim(); if (!text) return;
  try {
    const x = await extract(text, { form: ed.formId, current: ed.values });
    if (!x.form) return say('समझ नहीं आया। ऊपर फ़ॉर्म चुनिए या फिर से बोलिए।', 'Not understood. Pick the form or say it again.');
    if (!ed.old) {
      if (x.form !== ed.formId) { ed.formId = x.form; ed.patientId = null; ed.newName = null; }
      if (ed.patientId == null && !ed.newName && x.form !== 'pregnancy_registration') {
        ed.patientId = [x.heardName, text].filter(Boolean).map(t => F.matchPatients(t, F.eligible(x.form, db.patients)).filter(p => F.firstNameFits(x.heardName, p))).find(m => m.length === 1)?.[0].id ?? null;
        if (ed.patientId == null && x.heardName && !F.matchPatients(x.heardName, db.patients).length) ed.newName = F.nameOnly(x.heardName) || null; // a name nobody has
      }
    }
    const changed = Object.keys({ ...ed.values, ...x.values }).filter(k => ed.values[k] !== x.values[k]).length;
    ed.values = x.values; ed.transcript = (ed.transcript + ' ' + text).trim();
    renderEditor();
    say(changed ? `${changed} जानकारी भर दी। देखकर सेव दबाइए।` : 'कोई नई जानकारी नहीं मिली। फिर से बोलिए।', changed ? `Filled ${changed} fields. Check them and tap Save.` : 'Nothing new found. Say it again.');
  } catch (e) {
    console.error(e); say('सर्वर से जुड़ नहीं पाए। फिर से कोशिश करें।', 'Could not reach the server. Try again.');
  }
}

function saveEditor() {
  const { old, formId, patientId, newName } = ed, form = F.form(formId);
  // A typed name nobody has becomes a new patient; commit() adds her to the village.
  const p = patient(patientId) ?? (newName && !old ? { id: null, name: newName, family: 'नया परिवार', kind: F.kindsFor[formId]?.[0] ?? 'PREG' } : null);
  if (formId !== 'pregnancy_registration' && !p) {
    $('patientName')?.focus();
    return say('पहले मरीज़ का नाम लिखें या चुनें।', ed.ambiguous?.length ? 'Several patients match: type the full name or tap one.' : 'Type or pick the patient first.');
  }
  const values = {};
  for (const f of form.fields.filter(F.asked)) { const c = ed.values[f.id] == null ? null : F.clean(f, ed.values[f.id]); if (c != null) values[f.id] = c; }
  const { visit, fired } = commit({ form: formId, values, patient: p, day: old?.day ?? Demo.today(), old, transcript: ed.transcript });
  refresh();
  location.hash = `#/visit/${visit.id}`;
  buzz(100);
  say(`✓ ${visitName(visit)} की विज़िट सेव हो गई।${old ? '' : paySaid(visit)}`, 'Saved to the register.', 'ok');
  if (fired.length) showAlert(fired, visitName(visit));
}

// ---------- Routing: #/plan, #/visit/12, #/edit/new, #/edit/12/listen, #/patient/5 ----------
const PARENT = { visit: 'register', edit: 'home', patient: 'patients' };
const TITLE = { home: 'Record a visit', plan: 'Visits due', patients: 'Patients', patient: 'Patient', register: 'Register', visit: 'Visit',
  edit: 'Fill a form', money: 'Incentive claim', alerts: 'Alerts', about: 'About' };
function route() {
  const [page, ...args] = location.hash.replace(/^#\/?/, '').split('/');
  const name = PAGES[page] ? page : 'home';
  if (rec && name !== 'home' && name !== 'edit') rec.stop();
  document.querySelectorAll('.page').forEach(p => { p.hidden = p.id !== 'page-' + name; });
  document.querySelectorAll('.nav a').forEach(a => a.classList.toggle('on', a.dataset.page === (PARENT[name] ?? name)));
  $('nav').classList.remove('open'); $('menu').setAttribute('aria-expanded', 'false');
  PAGES[name](...args);
  document.title = `${TITLE[name]} · ASHA Voice Diary`;
  scrollTo(0, 0);
}
addEventListener('hashchange', route);
$('menu').onclick = () => { const open = $('nav').classList.toggle('open'); $('menu').setAttribute('aria-expanded', open); };
$('planRead').onclick = () => readAloud('plan');
$('q').oninput = $('formFilter').onchange = () => PAGES.register();

function refresh() {
  const t = Demo.today();
  $('nDue').textContent = dueList(db.patients, db.visits, t).length;
  $('nMoney').textContent = '₹' + claim(db.visits, db.patients, t).reduce((a, l) => a + l.amount, 0);
  $('nAlerts').textContent = db.visits.filter(v => v.danger.some(F.refers)).length;
  $('nVisits').textContent = db.visits.length;
  PAGES.home();
}

// ---------- Start ----------
F.init(await (await fetch('/forms.json')).json());
load();
$('formFilter').append(...F.forms().map(f => el('option', { value: f.id, textContent: `${F.icon[f.id] ?? ''} ${F.shortHi[f.id] ?? f.id}` })));
refresh(); route();
fetch('/api/health').then(r => r.json()).then(h => { $('banner').hidden = !!h.ai; }).catch(() => { $('banner').hidden = false; });
