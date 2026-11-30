// Rule-based extraction used when no AI key is set or the AI call fails ("provider": "fallback").
// Handles Roman Hindi (demo buttons, typed text) and Devanagari (Chrome hi-IN speech) by romanizing first.
// ponytail: keyword rules for the demo forms only; the AI path covers free speech properly.
import { form as getForm, asked, clean, romanize, matchPatients, kindsFor, formForKind, isYes, isNo, skip } from './forms.js';

// Light spelling normalisation so "wazan" / "वज़न" / "wajan", "teen" / "तीन" compare equal.
const nw = w => w.toLowerCase().replace(/w/g, 'v').replace(/ee/g, 'i').replace(/aa/g, 'a').replace(/oo/g, 'u')
  .replace(/([a-z])\1+/g, '$1').replace(/(?<=[^aeiou\d.])a$/, '');
const alt = words => words.map(w => w.split(' ').map(nw).join(' ')).join('|');

// Spoken numbers. ponytail: the common words only (BP, weight, counts); add the rest of 1-99 if real speech needs it.
const NUM = Object.fromEntries(Object.entries({
  ek: 1, do: 2, teen: 3, char: 4, paanch: 5, chhe: 6, saat: 7, aath: 8, nau: 9, das: 10, gyarah: 11, barah: 12,
  pandrah: 15, bees: 20, pachchis: 25, tees: 30, paintis: 35, chalis: 40, pachas: 50, pachpan: 55, saath: 60,
  sattar: 70, pachattar: 75, assi: 80, pachasi: 85, nabbe: 90, dedh: 1.5, dhai: 2.5,
}).map(([k, v]) => [nw(k), v]));

/** Romanize, normalise and turn number words into digits: "ek sau tees by pachasi" -> "130 by 85". */
export function normalise(text) {
  const out = [];
  let cur = null;
  const flush = () => { if (cur != null) out.push(String(cur)); cur = null; };
  for (const raw of romanize(text).split(/\s+/)) {
    const w = nw(raw.replace(/^[,.?!।"']+|[,.?!।"']+$/g, ''));
    if (!w) continue;
    if (w === 'sau') cur = (cur ?? 1) * 100;
    else if (w in NUM) { if (cur != null && cur % 100 === 0 && NUM[w] < 100) cur += NUM[w]; else { flush(); cur = NUM[w]; } }
    else { flush(); out.push(w); }
  }
  flush();
  return ' ' + out.join(' ') + ' ';
}

const N = '(\\d+(?:\\.\\d+)?)';
const find = (t, re) => t.match(new RegExp(re))?.[1];
/** Keyword said with "nahi" within the next few words: "sujan nahi hai", "pasli nahi dhasti". */
const negated = (t, kw) => new RegExp(`(?:${kw})(?:\\s+\\S+){0,2}?\\s+(?:nahi|nahin|nai)\\b`).test(t);
const said = (t, kw) => new RegExp(`\\b(?:${kw})`).test(t);

const SYMPTOMS = [
  [['sar dard', 'sir dard', 'sardard', 'sirdard'], 'severe_headache'],
  [['dhundhla', 'dhundla', 'dhundhala', 'dhundhali'], 'blurred_vision'],
  [['khoon a', 'khun a', 'khoon nikal', 'bleeding'], 'vaginal_bleeding'],
  [['daure', 'daura', 'dauri', 'fits'], 'convulsions'],
  [['sujan', 'soojan', 'sujaan'], 'swelling_hands_face'],
  [['bukhar'], 'fever'],
];
const NONE_SAID = alt(['koi taklif nahi', 'koi takleef nahi', 'koi dikkat nahi', 'koi pareshani nahi', 'sab theek', 'sab thik']);

function rules(formId, t) {
  const v = {};
  const weight = find(t, `(?:${alt(['wajan', 'wazan', 'vajan', 'weight'])})\\D{0,15}?${N}`) ?? find(t, `${N}\\s*(?:kilo|kg)\\b`);
  if (formId === 'anc_visit') {
    const bp = t.match(/(\d{2,3})\s*(?:by|bay|bai|over|upar|\/)\s*(\d{2,3})/);
    if (bp) { v.bp_systolic = bp[1]; v.bp_diastolic = bp[2]; }
    if (weight) v.weight_kg = weight;
    v.hb_gm = find(t, `\\b(?:hb|h b|echabi|hemoglobin|himoglobin)\\D{0,10}?${N}`);
    v.ifa_tablets = find(t, `(?:${alt(['iron', 'ifa', 'ayaran'])})\\D{0,12}?(\\d+)`) ?? find(t, `(\\d+)\\s*(?:\\S+\\s+)?(?:gol|tablet)`);
    const sym = SYMPTOMS.filter(([kw]) => said(t, alt(kw)) && !negated(t, alt(kw))).map(s => s[1]);
    v.symptoms = sym.length ? sym.join(',') : said(t, NONE_SAID) ? 'none' : null;
    if (said(t, 'hil')) v.foetal_movement = negated(t, 'hil') ? 'absent' : /\bkam\b.{0,15}hil|hil\S*\s+(?:\S+\s+)?kam\b/.test(t) ? 'decreased' : 'normal';
  }
  if (formId === 'pnc_hbnc_visit') {
    if (weight) v.baby_weight_kg = weight;
    v.pads_per_day = find(t, `(\\d+)\\s*(?:pad|kapd)`);
    v.baby_temp_f = find(t, `(?:temperature|temp|tapman|tapaman)\\D{0,12}?(\\d{2,3}(?:\\.\\d)?)`);
    v.feeding = find(t, `(\\d+)\\s*bar\\s*(?:\\S+\\s+)?dudh`) ?? find(t, `dudh\\D{0,12}?(\\d+)\\s*bar`);
    const stopKw = 'dudh\\s+(?:pina\\s+)?(?:kam|band)';
    if (said(t, stopKw)) v.feeding_stopped = negated(t, stopKw) ? 'no' : 'yes';
    if (said(t, 'pasli')) v.chest_indrawing = negated(t, 'pasli') ? 'no' : 'yes';
    const yellow = alt(['peela', 'pila', 'piliya', 'peeliya']);
    if (said(t, yellow)) v.jaundice = negated(t, yellow) ? 'none' : said(t, alt(['hatheli', 'talve', 'talva'])) ? 'palms_and_soles' : 'face_or_body';
  }
  if (formId === 'hbyc_visit') {
    if (weight) v.weight_kg = weight;
    v.growth_zone = said(t, alt(['green', 'hara', 'hari'])) ? 'green' : said(t, alt(['yellow', 'peela', 'peeli'])) ? 'yellow' : said(t, alt(['red', 'laal'])) ? 'red' : null;
    const bf = alt(['maa ka doodh']);
    if (said(t, bf)) v.breastfeeding = negated(t, bf) ? 'no' : 'yes';
    if (said(t, 'tik')) v.immunisation_up_to_date = negated(t, 'tik\\S*(?:\\s+lag\\S*)?') ? 'no' : 'yes';
    v.complementary_meals = find(t, `(\\d+)\\s*bar\\s*khan`);
    if (said(t, 'ors')) v.ors_given = negated(t, 'ors') ? 'no' : 'yes';
  }
  return v;
}

/** A short answer to the question for [field]: "58", "haan", "koi nahi". */
function answer(f, text, t) {
  if (f.type === 'number') return t.match(/\d+(?:\.\d+)?/)?.[0];
  if (f.type === 'boolean') return isNo(text) || said(t, 'nahi') ? 'no' : isYes(text) ? 'yes' : null;
  const no = isNo(text) || said(t, 'nahi|koi nahi|kuch nahi');
  if (f.type === 'multi_choice' && no) return 'none';
  if (f.type === 'choice') return f.options.find(o => said(t, o.split('_')[0])) ?? (no ? f.options.find(o => o === 'none' || o === 'normal') : null);
  return null;
}

/**
 * Same result shape as the AI path. [form] = current form (null on the first sentence), [asking] = field id the app
 * just asked about, [patients] = the demo village from the browser.
 */
export function parse(text, { form = null, current = {}, asking = null, patients = [] } = {}) {
  text = text.replace(/^[\s\S]*\nJawab: |^(?:Dobara bola|Sudhaar) \([^)]*\): /, ''); // her words only, not our question
  const dontKnow = skip(text) === 'one';
  // ponytail: drops the two words before "pata nahi" ("hilne ka pata nahi"); the AI path understands whole clauses.
  const t = normalise(text).replace(/(?:(?!\d)\S+ ){0,2}(?:pata?|malum|yad) (?:hi )?nahin?(?= )/g, '');
  let formId = form, candidateIds = [];
  if (!formId) {
    if (said(t, alt(['register', 'registration', 'panjikaran', 'naya']))) formId = 'pregnancy_registration';
    else if (said(t, alt(['delivery', 'prasav hua', 'janam hua']))) formId = 'delivery_outcome';
    const matches = matchPatients(text, formId ? patients.filter(p => (kindsFor[formId] ?? []).includes(p.kind)) : patients);
    candidateIds = matches.map(p => p.id);
    // "Pooja" = Pooja and "Pooja ka beta": the newborn is seen on the mother's PNC visit.
    const kinds = [...new Set(matches.map(p => p.kind))].filter((k, _, a) => !(k === 'NEWBORN' && a.includes('MOTHER')));
    if (kinds.length === 1) candidateIds = matches.filter(p => p.kind === kinds[0]).map(p => p.id);
    if (!formId && kinds.length === 1) formId = formForKind[kinds[0]];
  }
  if (!formId) return { form: null, values: {}, heardName: '', candidateIds, unclear: '', provider: 'fallback' };

  const spec = getForm(formId);
  const raw = rules(formId, t);
  const f = asking && spec.fields.find(x => x.id === asking);
  if (f && raw[f.id] == null && !dontKnow) raw[f.id] = answer(f, text, t);
  const fresh = {};
  for (const x of spec.fields.filter(asked)) {
    const c = raw[x.id] == null ? null : clean(x, raw[x.id]);
    if (c != null) fresh[x.id] = c;
  }
  return { form: formId, values: { ...current, ...fresh }, heardName: '', candidateIds, unclear: '', provider: 'fallback' };
}
