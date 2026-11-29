// The voice loop: speak -> transcribe (browser) -> extract (server) -> ask missing -> read back -> confirm -> save.
// Nothing is saved until she says "haan" or taps the button. Danger signs are fixed rules (dangerRules.js), never AI.
import * as F from '/src/forms.js';
import { danger } from '/src/dangerRules.js';
import * as Demo from '/src/demo.js';
import { dueList, claim, earnedOn } from './plan.js';

const $ = id => document.getElementById(id);
const DEMOS = [ // same sentences as test-sentences.json (a, b, c)
  ['🤰 ANC विज़िट', 'ANC visit', 'Sunita Devi ke ghar gayi thi, wajan 58 kilo, BP 120 by 80, HB 11.5 aaya, iron ki 30 goliyan di, bachcha theek se hil raha hai, koi taklif nahi.'],
  ['⚖️ वज़न छूटा', 'Weight missing', 'Haan toh aaj subah na, woh Sunita Devi didi ke yahan gayi thi, unka BP check kiya, ek sau tees by pachasi tha, aur baaki sab theek hai.'],
  ['🚨 खतरा', 'Danger signs', 'Sunita ke ghar gayi, BP 160 by 110, bahut tez sar dard hai aur dhundhla dikh raha hai, wajan 60 kilo.'],
];

// ---------- Storage: localStorage, seeded with the demo village ----------
const KEY = 'asha-demo-v1';
let db;
function load() {
  try { db = JSON.parse(localStorage.getItem(KEY)); } catch { db = null; }
  if (!db) { const t = Demo.today(); db = { patients: Demo.patients(t), visits: Demo.visits(t) }; persist(); }
}
const persist = () => localStorage.setItem(KEY, JSON.stringify(db));
const patient = id => db.patients.find(p => p.id === id);

// ---------- Speaking: always show the text too ----------
let voice = null;
const pickVoice = () => { voice = speechSynthesis.getVoices().find(v => v.lang.replace('_', '-').startsWith('hi')) ?? null; };
if ('speechSynthesis' in window) { pickVoice(); speechSynthesis.onvoiceschanged = pickVoice; }
function say(hi, en = '') {
  $('say').textContent = hi;
  $('sayEn').textContent = en;
  if (!('speechSynthesis' in window)) return;
  speechSynthesis.cancel();
  const u = new SpeechSynthesisUtterance(hi.replace(/[✓✅⚠️🚨🎤]/gu, ''));
  u.lang = 'hi-IN'; if (voice) u.voice = voice;
  speechSynthesis.speak(u);
}

// ---------- The visit loop ----------
let s = fresh();
function fresh() { return { stage: 'idle', form: null, values: {}, patient: null, candidates: [], asking: null, skipped: new Set(), pending: '' }; }
const all = () => ({ ...s.values, ...F.computed(s.form, s.patient, Demo.today()) });
const SKIP_ALL = /sab chh?od|baaki chh?od|baki chh?od|\bbas\b|सब छोड|बाकी छोड|\bबस\b/i;
const SKIP_ONE = /chh?od|skip|pata nahi|nahi pata|aage|baad me|छोड|स्किप|पता नहीं|नहीं पता|आगे|बाद में/i;

async function extract(text, extra = {}) {
  const res = await fetch('/api/extract', { method: 'POST', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ text, patients: db.patients, today: new Date(Demo.today() * 864e5).toISOString().slice(0, 10), ...extra }) });
  if (!res.ok) throw new Error('extract ' + res.status);
  return res.json();
}

async function handle(text) {
  text = text.trim();
  if (!text) return;
  $('live').hidden = false; $('live').textContent = '🗣️ ' + text;
  try {
    if (s.stage === 'idle') return onFirst(await extract(s.pending ? s.pending + ' ' + text : text), text);
    if (s.stage === 'which') return pick(F.matchPatients(text, s.candidates)[0]);
    if (s.stage === 'ask') {
      if (SKIP_ALL.test(text)) { missingNow().forEach(f => s.skipped.add(f.id)); return next(); }
      if (SKIP_ONE.test(text)) { s.skipped.add(s.asking); return next(); }
      const x = await extract(text, { form: s.form, current: s.values, asking: s.asking });
      if (x.values[s.asking] == null) s.skipped.add(s.asking); // not understood: don't loop on the same question
      s.values = x.values; return next();
    }
    if (s.stage === 'confirm') {
      if (F.isYes(text)) return save();
      if (F.isNo(text) && text.split(/\s+/).length <= 2) { s.stage = 'correct'; showConfirm(false); return say('क्या बदलना है? बोलिए।', 'What should change? Say it.'); }
    }
    // 'correct', or a correction said straight away ("nahi, BP 124 by 82 tha")
    const x = await extract(text, { form: s.form, current: s.values });
    s.values = x.values; return next();
  } catch (e) {
    console.error(e);
    say('सर्वर से जुड़ नहीं पाए। फिर से कोशिश करें।', 'Could not reach the server. Try again.');
  }
}

function onFirst(x, text) {
  if (!x.form) { s.pending = (s.pending + ' ' + text).trim(); return say('किसके घर गईं? नाम बोलिए।', 'Whose home did you visit? Say the name.'); }
  s.pending = '';
  if (!F.SUPPORTED.includes(x.form))
    return say(`"${F.shortHi[x.form] ?? x.form}" का फ़ॉर्म अभी सिर्फ़ Android ऐप में है।`, 'This form is in the Android app only (web demo: ANC, PNC/HBNC, HBYC).');
  s.form = x.form; s.values = x.values;
  $('live').textContent += `   · ${x.provider === 'fallback' ? 'built-in parser' : x.provider}`;
  const eligible = db.patients.filter(p => F.kindsFor[s.form].includes(p.kind));
  let options = x.heardName ? F.matchPatients(x.heardName, eligible) : [];
  if (!options.length) options = eligible.filter(p => x.candidateIds.includes(p.id));
  if (!options.length) options = F.matchPatients(text, eligible);
  if (options.length === 1) return pick(options[0]);
  s.stage = 'which'; s.candidates = options.length ? options : eligible;
  showChoices(s.candidates);
  say(options.length ? `कौन सी? ${options.map(F.fullName).join(' या ')}?` : 'यह नाम सूची में नहीं मिला। किसके घर गईं?',
      options.length ? 'Which one? Tap or say the name.' : 'Name not in the village list. Tap or say who.');
}

function pick(p) {
  if (!p) return say('समझ नहीं आया। नाम पर टैप करें।', 'Not understood. Tap the name.');
  s.patient = p; showChoices([]); next();
}

const missingNow = () => F.missing(s.form, all()).filter(f => !s.skipped.has(f.id));
function next() {
  const m = missingNow();
  if (m.length) { s.stage = 'ask'; s.asking = m[0].id; showConfirm(false); return say(m[0].ask_hi, `Missing: ${m[0].label}`); }
  s.stage = 'confirm'; s.asking = null; showConfirm(true);
  say(`${F.summary(s.form, s.values, F.fullName(s.patient))}।\nसही है? सेव करूँ?`, 'Read-back. Correct? Say "haan" or tap Yes to save.');
}

function save() {
  const t = Demo.today(), v = all();
  const prev = db.visits.filter(x => x.patientId === s.patient.id && x.form === 'pnc_hbnc_visit' && x.values.baby_weight_kg).at(-1);
  const ageMonths = s.patient.birthDay != null ? Math.floor((t - s.patient.birthDay) / 30.4) : null;
  const fired = danger(s.form, v, prev ? Number(prev.values.baby_weight_kg) : null, ageMonths);
  db.visits.push({ id: Date.now(), patientId: s.patient.id, day: t, createdAt: Date.now(), form: s.form, values: v, danger: fired });
  persist();
  const name = F.fullName(s.patient);
  s = fresh();
  showConfirm(false); refresh();
  say(`✓ ${name} की विज़िट सेव हो गई।`, 'Saved to the register.');
  if (fired.length) showAlert(fired);
}

// ---------- UI pieces ----------
function showConfirm(on) { $('confirm').hidden = !on; }
function showChoices(list) {
  $('choices').hidden = !list.length;
  $('choices').replaceChildren(...list.slice(0, 6).map(p => btn(`${F.icon[s.form] ?? '👤'} ${F.fullName(p)}`, () => pick(p))));
}
function btn(text, onclick, cls = 'btn') { const b = document.createElement('button'); b.className = cls; b.textContent = text; b.onclick = onclick; return b; }

function showAlert(ids) {
  const refer = ids.some(F.refers);
  $('alert').classList.toggle('advise', !refer);
  $('alertTitle').textContent = refer ? 'खतरे का संकेत' : 'ध्यान दें';
  $('alertMsgs').replaceChildren(...ids.map(id => Object.assign(document.createElement('p'), { className: 'msg', textContent: F.rule(id).say_hi })));
  $('alert').hidden = false;
  say(ids.map(id => F.rule(id).say_hi).join(' '), refer ? 'Danger sign. Refer to the ANM today or call 108.' : 'Advice for this visit.');
}
$('alertOk').onclick = () => { $('alert').hidden = true; };

// ---------- Mic: webkitSpeechRecognition, hi-IN, continuous, live interim text ----------
const SR = window.SpeechRecognition || window.webkitSpeechRecognition;
let rec = null, heard = '';
function noMic(msg) {
  $('micText').textContent = 'नीचे लिखें'; $('micSub').textContent = msg;
  $('typed').focus();
}
$('mic').onclick = () => {
  if (!SR) return noMic('Speech recognition not available here: type below (Chrome/Edge needed for voice)');
  if (rec) return rec.stop();
  speechSynthesis?.cancel();
  heard = '';
  rec = new SR(); rec.lang = 'hi-IN'; rec.continuous = true; rec.interimResults = true;
  rec.onresult = e => {
    let fin = '', interim = '';
    for (const r of e.results) (r.isFinal ? (fin += r[0].transcript + ' ') : (interim += r[0].transcript));
    heard = fin;
    $('live').hidden = false; $('live').innerHTML = '';
    $('live').append('🗣️ ' + fin, Object.assign(document.createElement('i'), { textContent: interim }));
    if (s.stage === 'confirm' && F.isYes(fin)) rec.stop(); // "haan" ends listening at once
  };
  rec.onerror = e => { if (e.error === 'not-allowed' || e.error === 'service-not-allowed') noMic('Mic permission denied: type below'); };
  rec.onend = () => { rec = null; setMic(false); if (heard.trim()) handle(heard); };
  rec.start(); setMic(true);
};
function setMic(on) {
  $('mic').classList.toggle('on', on);
  $('micIcon').textContent = on ? '⏹️' : '🎤';
  $('micText').textContent = on ? 'सुन रही हूँ… रुकने के लिए दबाएँ' : 'बोलें';
  $('micSub').textContent = on ? 'Listening… tap to stop' : 'Tap to speak';
}

$('typeForm').onsubmit = e => { e.preventDefault(); const v = $('typed').value; $('typed').value = ''; handle(v); };
$('yes').onclick = () => save();
$('no').onclick = () => handle('nahi');
$('demoButtons').replaceChildren(...DEMOS.map(([hi, en, text], i) => {
  const b = btn('', () => { s = fresh(); showChoices([]); showConfirm(false); handle(text); }, i === 2 ? 'danger' : '');
  b.append(hi, Object.assign(document.createElement('small'), { textContent: en }));
  return b;
}));
$('reset').onclick = () => { if (confirm('डेमो गाँव रीसेट करें? सेव की हुई विज़िट हट जाएँगी।\nReset demo village?')) { localStorage.removeItem(KEY); location.reload(); } };

// ---------- Lists computed from saved visits ----------
const date = d => new Date(d * 864e5).toLocaleDateString('hi-IN', { day: 'numeric', month: 'short' });
function item(title, sub, pills = [], risk = false) {
  const d = document.createElement('div'); d.className = 'item' + (risk ? ' risk' : '');
  d.append(Object.assign(document.createElement('b'), { textContent: title }), Object.assign(document.createElement('small'), { textContent: sub }));
  if (pills.length) { const p = document.createElement('div'); p.className = 'pills'; p.append(...pills.map(([t, c]) => Object.assign(document.createElement('span'), { className: 'pill ' + (c ?? ''), textContent: t }))); d.append(p); }
  return d;
}
const SCREENS = {
  plan() {
    const due = dueList(db.patients, db.visits, Demo.today());
    return ['📋 बाकी विज़िट', 'Visits due, most urgent first', due.length ? due.map(d => item(`${F.fullName(d.patient)}`, d.reason, [
      ...(d.risk ? [['⚠️ जोखिम / high risk', 'danger']] : []),
      ...(d.waitingDays >= 7 ? [[`⏰ ${d.waitingDays} दिन से बाकी`]] : []),
      ...(d.rupees ? [[`💰 ₹${d.rupees} मिलेगा`, 'money']] : []),
    ], d.risk)) : [item('✅ आज कोई विज़िट बाकी नहीं', 'Nothing due today')]];
  },
  money() {
    const t = Demo.today(), lines = claim(db.visits, db.patients, t), total = lines.reduce((a, l) => a + l.amount, 0);
    const box = document.createElement('div'); box.className = 'total';
    box.append(Object.assign(document.createElement('small'), { textContent: 'इस महीने का दावा / This month\'s claim' }),
      Object.assign(document.createElement('div'), { className: 'fig', textContent: `₹${total}` }),
      Object.assign(document.createElement('small'), { textContent: `☀️ आज की कमाई / earned today: ₹${earnedOn(lines, t)}` }));
    return ['💰 पैसा', 'Computed from the register: NHM ASHA incentive rates 2025-26. Not editable.', [box,
      ...lines.map(l => item(`${l.label}: ₹${l.amount}`, `${l.en} · ${l.count} × ₹${l.rupees}`,
        l.evidence.map(v => [`${date(v.day)} ${F.fullName(patient(v.patientId))}`, 'money'])))]];
  },
  alerts() {
    const list = db.visits.filter(v => v.danger.length).sort((a, b) => b.createdAt - a.createdAt);
    return ['🚨 अलर्ट', 'Danger signs from saved visits: refer to ANM / call 108', list.length ? list.map(v => item(
      `${F.fullName(patient(v.patientId))} · ${date(v.day)}`, v.danger.map(id => F.rule(id).say_hi).join(' '),
      v.danger.map(id => [id.replace(/_/g, ' '), F.refers(id) ? 'danger' : 'money']), v.danger.some(F.refers))) : [item('✅ कोई अलर्ट नहीं', 'No danger signs')]];
  },
  register() {
    const list = [...db.visits].sort((a, b) => b.createdAt - a.createdAt);
    return ['📒 रजिस्टर', `${list.length} saved visits · one record fills every register`, list.map(v => item(
      `${F.icon[v.form] ?? '📄'} ${F.fullName(patient(v.patientId))}`, `${F.shortHi[v.form] ?? v.form} · ${date(v.day)}`,
      [[F.summary(v.form, v.values, '').replace(/^, /, '')], ...(v.danger.length ? [['⚠️ ' + v.danger.length + ' alert', 'danger']] : [['✓ saved', 'ok']])],
      v.danger.some(F.refers)))];
  },
};
function go(name) {
  $('home').hidden = name !== 'home'; $('list').hidden = name === 'home';
  if (name !== 'home') { const [title, sub, body] = SCREENS[name](); $('listTitle').textContent = title; $('listSub').textContent = sub; $('listBody').replaceChildren(...body); }
  scrollTo(0, 0);
}
document.querySelectorAll('[data-go]').forEach(b => b.onclick = () => go(b.dataset.go));

function refresh() {
  const t = Demo.today();
  $('nDue').textContent = dueList(db.patients, db.visits, t).length;
  $('nMoney').textContent = '₹' + claim(db.visits, db.patients, t).reduce((a, l) => a + l.amount, 0);
  $('nAlerts').textContent = db.visits.filter(v => v.danger.some(F.refers)).length;
  $('nVisits').textContent = db.visits.length;
}

// ---------- Start ----------
F.init(await (await fetch('/forms.json')).json());
load(); refresh();
fetch('/api/health').then(r => r.json()).then(h => { $('banner').hidden = !!h.ai; }).catch(() => { $('banner').hidden = false; });
