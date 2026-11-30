// Port of logic/Forms.kt + the name matching from logic/Rules.kt. Pure ES module: runs in Node and the browser.
// asha-forms.json (shared with the Android app) is the source of truth for fields, questions and ask_when.

let all = [], rules = {}, watched = {};
export function init(json) {
  all = json.forms;
  rules = Object.fromEntries(json.danger_rules.map(r => [r.id, r]));
  // Fields a danger rule reads, per form (from each rule's `condition`): a blank one could hide a danger sign.
  watched = Object.fromEntries(all.map(f => [f.id, new Set(json.danger_rules.filter(r => r.applies_to.includes(f.id))
    .flatMap(r => r.condition.match(/\w+/g) ?? []).filter(w => f.fields.some(x => x.id === w)))]));
}
export const forms = () => all;
export const form = id => all.find(f => f.id === id) || all.find(f => f.id === 'anc_visit');
export const rule = id => rules[id];
export const refers = id => ['refer_urgent', 'refer_today'].includes(rules[id]?.severity);
export const asked = f => !f.computed && f.type !== 'patient_ref';

export const shortHi = { anc_visit: 'गर्भ जाँच', pnc_hbnc_visit: 'प्रसव के बाद', hbyc_visit: 'बच्चे की जाँच',
  pregnancy_registration: 'गर्भ पंजीकरण', delivery_outcome: 'प्रसव', eligible_couple_followup: 'परिवार नियोजन' };
export const icon = { anc_visit: '🤰', pnc_hbnc_visit: '🤱', hbyc_visit: '👶', pregnancy_registration: '📝',
  delivery_outcome: '🏥', eligible_couple_followup: '👪' };
export const kindsFor = { anc_visit: ['PREG'], delivery_outcome: ['PREG'], pnc_hbnc_visit: ['MOTHER'],
  hbyc_visit: ['CHILD', 'NEWBORN'], eligible_couple_followup: ['EC', 'MOTHER'] };
export const formForKind = { PREG: 'anc_visit', MOTHER: 'pnc_hbnc_visit', CHILD: 'hbyc_visit', NEWBORN: 'hbyc_visit', EC: 'eligible_couple_followup' };
export const shortEn = { pregnancy_registration: 'Registration · PW-1', anc_visit: 'ANC · PW-2', delivery_outcome: 'Delivery · PW-3',
  pnc_hbnc_visit: 'PNC / HBNC · PW-4', hbyc_visit: 'HBYC card', eligible_couple_followup: 'Eligible couple · EC' };
export const kindIcon = { PREG: '🤰', NEWBORN: '👶', CHILD: '🧒', MOTHER: '🤱', EC: '👩' };
/** Patients this form can be about (PNC -> mothers); everyone if none fit. */
export const eligible = (formId, patients) => { const k = kindsFor[formId] ?? []; const l = patients.filter(p => !k.length || k.includes(p.kind)); return l.length ? l : patients; };
export const fullName = p => (p.kind === 'CHILD' || p.kind === 'NEWBORN') ? `${p.name} (${p.family})` : p.name;

// ---------- Validation of AI / parser output (trust boundary) ----------
const yesW = ['yes', 'true', 'haan', 'han', 'ha', 'हाँ', 'हां', 'y', '1'];
const noW = ['no', 'false', 'nahi', 'nahin', 'na', 'नहीं', 'n', '0'];

/** Cleaned value, or null when it doesn't fit the field's type/options. */
export function clean(f, raw) {
  const s = String(raw ?? '').trim();
  if (!s) return null;
  const l = s.toLowerCase();
  switch (f.type) {
    case 'number': { const n = Number(s.replace(',', '.')); return Number.isFinite(n) ? String(n) : null; }
    case 'boolean': return yesW.includes(l) ? 'yes' : noW.includes(l) ? 'no' : null;
    case 'choice': return f.options.includes(l) ? l : null;
    case 'multi_choice': {
      let c = [...new Set(l.split(',').map(x => x.trim()).filter(x => f.options.includes(x)))];
      if (c.length > 1) c = c.filter(x => x !== 'none');
      return c.length ? c.join(',') : null;
    }
    case 'date': return /^\d{4}-\d{2}-\d{2}$/.test(s) ? s : null;
    case 'phone': { const d = s.replace(/\D/g, '').slice(-10); return d.length === 10 ? d : null; }
    default: return redactHiv(s);
  }
}

/** HIV status is never stored, even if said (Pending.redactHiv): the word and what follows it are dropped. */
export const redactHiv = text => text.replace(/(?<![\p{L}\p{M}])(?:h\.?\s?i\.?\s?v|aids|एच\s?आई\s?वी|एचआइवी|एड्स)(?![\p{L}\p{M}])(?:\s+(?:test|टेस्ट|status|स्टेटस|report|रिपोर्ट|positive|पॉज़िटिव|पॉजिटिव|negative|नेगेटिव|nikla|निकला|aaya|आया|hai|है|tha|था|ka|का|ki|की)(?![\p{L}\p{M}]))*/giu, '[…]');

/** Ai.kt Prompt.parse: AI values on top of [current], each validated; "unknown" blanks the field (not asked again). */
export function mergeAi(formId, entries, current) {
  const unknown = entries.filter(e => String(e.value).trim().toLowerCase() === 'unknown').map(e => e.field);
  const values = { ...current };
  for (const e of entries) {
    const f = form(formId).fields.find(x => x.id === e.field && asked(x));
    const c = f && !unknown.includes(f.id) ? clean(f, e.value) : null;
    if (c != null) values[f.id] = c;
  }
  for (const id of unknown) delete values[id];
  return { values, unknown };
}

// ---------- Computed fields (never asked). Days are epoch days. ----------
const hbycMonths = [3, 6, 9, 12, 15];
const iso = d => new Date(d * 864e5).toISOString().slice(0, 10);
export const epochDay = s => Math.round(Date.parse(s + 'T00:00:00Z') / 864e5);
export function computed(formId, p, day, v = {}) {
  const out = { visit_date: iso(day) };
  if (formId === 'pregnancy_registration' && v.lmp_date) {
    const lmp = epochDay(v.lmp_date), weeks = Math.floor((day - lmp) / 7);
    out.edd = iso(lmp + 280);
    out.weeks_at_registration = String(weeks);
    out.registered_within_12_weeks = weeks <= 12 ? 'yes' : 'no';
  }
  if (formId === 'anc_visit' && p?.lmpDay != null) {
    const w = Math.floor((day - p.lmpDay) / 7);
    out.weeks_pregnant = String(w);
    out.anc_number = String(w <= 12 ? 1 : w <= 26 ? 2 : w <= 34 ? 3 : 4);
  }
  if (formId === 'pnc_hbnc_visit' && p?.birthDay != null) out.visit_day = String(day - p.birthDay);
  if (formId === 'hbyc_visit' && p?.birthDay != null) {
    const m = Math.floor((day - p.birthDay) / 30.4);
    out.visit_month = String(hbycMonths.reduce((a, b) => Math.abs(b - m) < Math.abs(a - m) ? b : a));
  }
  return out;
}

// ---------- "ask_when": tiny evaluator for `field op value` ----------
export function askWhenOk(f, v) {
  if (!f.ask_when) return true;
  const m = f.ask_when.trim().match(/^(\w+)\s*(<=|>=|==|>|<|in|includes)\s*(.+)$/);
  if (!m) return true;
  const [, left, op, rightRaw] = m;
  const have = v[left];
  if (have == null) return false; // unknown -> don't ask the dependent question
  const right = rightRaw.trim().replace(/^'|'$/g, '');
  if (op === 'in') return right.replace(/[[\]]/g, '').split(',').map(x => x.trim()).includes(have);
  if (op === 'includes') return have.split(',').includes(right);
  if (op === '==') return have === right;
  const a = Number(have), b = Number(right);
  if (Number.isNaN(a) || Number.isNaN(b)) return false;
  return { '<=': a <= b, '>=': a >= b, '>': a > b, '<': a < b }[op];
}

/** Required, askable fields with no value yet. */
export const missing = (formId, v) => form(formId).fields.filter(f => asked(f) && f.required && !(f.id in v) && askWhenOk(f, v));

/** What the voice loop asks back: required fields plus every field a danger rule reads, in register order. */
export const important = (formId, f) => f.required || watched[formId]?.has(f.id);
export const toAsk = (formId, v) => form(formId).fields.filter(f => asked(f) && important(formId, f) && !(f.id in v) && askWhenOk(f, v));

export function pretty(f, value) {
  if (f.type === 'boolean') return value === 'yes' ? 'haan' : 'nahi';
  if (f.type === 'choice' || f.type === 'multi_choice') return value.split(',').map(x => x.replace(/_/g, ' ')).join(', ');
  if (f.type === 'number') return value + (f.unit ? ' ' + f.unit : '');
  return value;
}

/** Spoken read-back in register order; BP said as "150 by 100". */
export function summary(formId, v, name) {
  const parts = [name];
  for (const f of form(formId).fields.filter(f => asked(f) && f.id in v)) {
    if (f.id === 'bp_systolic') parts.push(`BP ${v.bp_systolic} by ${v.bp_diastolic ?? '?'}`);
    else if (f.id === 'bp_diastolic') { if (!('bp_systolic' in v)) parts.push(`BP neeche ${v[f.id]}`); }
    else if (f.id === 'woman_name') { /* already the name */ }
    else parts.push(`${f.label}: ${pretty(f, v[f.id])}`);
  }
  return parts.join(', ');
}

// ---------- Devanagari -> rough Roman, phonetic name matching (Rules.kt) ----------
const cons = { क: 'k', ख: 'kh', ग: 'g', घ: 'gh', ङ: 'n', च: 'ch', छ: 'chh', ज: 'j', झ: 'jh', ञ: 'n', ट: 't', ठ: 'th', ड: 'd',
  ढ: 'dh', ण: 'n', त: 't', थ: 'th', द: 'd', ध: 'dh', न: 'n', प: 'p', फ: 'ph', ब: 'b', भ: 'bh', म: 'm', य: 'y', र: 'r',
  ल: 'l', व: 'v', श: 'sh', ष: 'sh', स: 's', ह: 'h', ळ: 'l' };
const vowels = { अ: 'a', आ: 'aa', इ: 'i', ई: 'ee', उ: 'u', ऊ: 'oo', ऋ: 'ri', ए: 'e', ऐ: 'ai', ओ: 'o', औ: 'au', ऑ: 'o' };
const signs = { 'ा': 'aa', 'ि': 'i', 'ी': 'ee', 'ु': 'u', 'ू': 'oo', 'ृ': 'ri', 'े': 'e', 'ै': 'ai', 'ो': 'o', 'ौ': 'au',
  'ॉ': 'o', 'ं': 'n', 'ँ': 'n', 'ः': 'h' };

/** "सुनीता" -> "suneetaa"; other text unchanged. ponytail: no schwa deletion; matching is fuzzy anyway. */
export function romanize(text) {
  const t = text.normalize('NFD').replace(/़/g, '');
  let out = '';
  for (let i = 0; i < t.length; i++) {
    const c = t[i], next = t[i + 1];
    if (cons[c]) { out += cons[c]; if (next === undefined || (!signs[next] && next !== '्')) out += 'a'; }
    else if (vowels[c]) out += vowels[c];
    else if (signs[c]) out += signs[c];
    else if (c === '्') { /* virama */ }
    else if (c >= '०' && c <= '९') out += String(c.charCodeAt(0) - 0x966);
    else out += c;
  }
  return out;
}

export const phoneticKey = w => romanize(w).toLowerCase().replace(/[^a-z]/g, '')
  .replace(/th/g, 't').replace(/dh/g, 'd').replace(/ph/g, 'f').replace(/sh/g, 's').replace(/bh/g, 'b')
  .replace(/kh/g, 'k').replace(/gh/g, 'g').replace(/chh/g, 'ch').replace(/w/g, 'v').replace(/ee/g, 'i')
  .replace(/oo/g, 'u').replace(/y/g, 'i').replace(/(.)\1+/g, '$1').replace(/[aeiou]+$/, '');

const stop = ['ka', 'ki', 'ke', 'ji', 'ghar', 'gayi', 'thi', 'beta', 'beti', 'baccha', 'bachcha', 'parivaar', 'ya', 'the', 'mein', 'maa'];
const stopKeys = new Set([...stop, 'gaee', 'gayee', 'maan', 'yahaan', 'bachche', 'aaj', 'main', 'maine', 'mila', 'mili', 'milne',
  'se', 'hai', 'tha', 'naam', 'shrimati', 'mrs', 'didi', 'bhabhi', 'aunty', 'unka', 'unki', 'uska', 'uski'].map(phoneticKey));

function lev(a, b) {
  const d = Array.from({ length: b.length + 1 }, (_, i) => i);
  for (let i = 1; i <= a.length; i++) {
    let prev = d[0]; d[0] = i;
    for (let j = 1; j <= b.length; j++) {
      const tmp = d[j];
      d[j] = Math.min(d[j] + 1, d[j - 1] + 1, prev + (a[i - 1] === b[j - 1] ? 0 : 1));
      prev = tmp;
    }
  }
  return d[b.length];
}
const same = (a, b) => a === b || (a.length > 3 && b.length > 3 && lev(a, b) <= 1);
/** The name part of what she said: "काजल के घर गई थी" -> "काजल". Fillers, honorifics and numbers dropped. */
export const nameOnly = heard => heard.split(/\s+/).map(w => w.replace(/^[,.?!।]+|[,.?!।]+$/g, ''))
  .filter(w => /\p{L}/u.test(w) && !stop.includes(w.toLowerCase()) && (k => k.length > 1 && !stopKeys.has(k))(phoneticKey(w)))
  .slice(0, 2).map(w => w[0].toUpperCase() + w.slice(1)).join(' ');
const keys = s => s.split(/\s+/).filter(w => !stop.includes(w.toLowerCase())).map(phoneticKey);

/** Patients whose name/family words best match what she said. More than one = ask her which. */
export function matchPatients(heard, patients) {
  const words = romanize(heard).split(/[\s,.?!।]+/).filter(w => !stop.includes(w.toLowerCase())).map(phoneticKey)
    .filter(w => w.length > 1 && !stopKeys.has(w));
  if (!words.length) return [];
  // Own name counts double: "Raju" means Raju, not his mother whose family label is "Raju ki maa".
  const scored = patients.map(p => {
    const own = keys(p.name), fam = keys(p.family);
    return [p, words.reduce((s, w) => s + (own.some(k => same(w, k)) ? 2 : fam.some(k => same(w, k)) ? 1 : 0), 0)];
  }).filter(x => x[1] > 0);
  const best = Math.max(0, ...scored.map(x => x[1]));
  return scored.filter(x => x[1] === best).map(x => x[0]);
}

/** The first word of the heard name must fit the patient: "Priya Kumari" is not "Sunita Kumari" just by surname. */
export function firstNameFits(heard, p) {
  const first = nameOnly(heard ?? '').split(' ')[0];
  return !first || matchPatients(first, [p]).length > 0;
}

// ---------- Yes / no ----------
const norm = t => ' ' + t.toLowerCase().replace(/[^\p{L}\p{M}\p{N} ]/gu, ' ').replace(/\s+/g, ' ').trim() + ' ';
const noWords = [' nahi ', ' nahin ', ' nai ', ' na ', ' galat ', ' no ', ' नहीं ', ' नही ', ' गलत '];
const yesWords = [' haan ', ' han ', ' ha ', ' haa ', ' sahi ', ' theek ', ' thik ', ' ok ', ' okay ', ' yes ', ' bilkul ',
  ' हाँ ', ' हां ', ' हा ', ' सही ', ' ठीक ', ' बिल्कुल ', ' बिलकुल ', ' जी ', ' ओके ', ' save ', ' सेव ', ' correct ', ' करेक्ट '];
export const isNo = t => noWords.some(w => norm(t).includes(w));
export const isYes = t => !isNo(t) && yesWords.some(w => norm(t).includes(w));

// ---------- Skipping a question, voice commands (Rules.skip / Rules.command) ----------
const skipAll = ['sab chhod', 'sab chod', 'baaki chhod', 'baki chhod', ' bas ', 'save kar', 'सब छोड', 'बाकी छोड', ' बस ', 'सेव कर'];
const skipOne = ['silent', 'साइलेंट', 'skip', 'chhod', 'chod', 'pata nahi', 'nahi pata', 'nahin pata', 'maloom nahi', 'malum nahi', 'pata hi nahi', 'nahi maloom', 'nahi malum', 'yaad nahi', 'nahi yaad', 'don t know', 'dont know', 'no idea', 'not sure',
  'next', 'aage', 'baad me', 'छोड', 'स्किप', 'पता नही', 'पता ही नही', 'नही पता', 'नहीं पता', 'मालूम नही', 'नही मालूम', 'नहीं मालूम', 'याद नही', 'नही याद', 'नहीं याद', 'डोंट नो', 'डोन्ट नो', 'नो आइडिया', 'आगे', 'बाद में', 'नेक्स्ट'];
/** 'all' = skip the rest, 'one' = skip this question, null = an answer. */
export function skip(t) {
  const n = norm(t.normalize('NFD').replace(/़/g, '').normalize('NFC'));
  return skipAll.some(w => n.includes(w)) ? 'all' : skipOne.some(w => n.includes(w)) ? 'one' : null;
}
/** "kiske ghar jaana hai?" -> 'plan', "kitna paisa?" -> 'money'. */
export function command(t) {
  const n = norm(t);
  if (['kiske ghar', 'kis ke ghar', 'kiske yahan', 'aaj kahan', 'aaj ke visit', 'किसके घर', 'किस के घर'].some(w => n.includes(w))) return 'plan';
  if (['paisa', 'paise', 'kitna banega', 'incentive', 'kamai', 'पैसा', 'पैसे', 'कमाई'].some(w => n.includes(w))) return 'money';
  return null;
}
