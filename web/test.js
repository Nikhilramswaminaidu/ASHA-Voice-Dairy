// npm test: runs ../test-sentences.json through the fallback parser and the danger rules.
import { readFileSync } from 'node:fs';
import * as Forms from './src/forms.js';
import { parse } from './src/fallbackParser.js';
import { danger, implemented } from './src/dangerRules.js';
import * as Demo from './src/demo.js';
import { formsPath } from './src/paths.js';
import { dueList, claim, upcoming, visitPay } from './public/plan.js';

const formsJson = JSON.parse(readFileSync(formsPath, 'utf8'));
Forms.init(formsJson);
const { cases } = JSON.parse(readFileSync(new URL('../test-sentences.json', import.meta.url), 'utf8'));
const t = Demo.today();
const village = Demo.patients(t);
let failed = 0;

const ids = formsJson.danger_rules.map(r => r.id).sort().join();
if (ids !== [...implemented].sort().join()) { failed++; console.log('FAIL danger rule ids differ from asha-forms.json'); }

for (const c of cases) {
  const bad = [];
  const ctx = c.context ?? {};
  const x = parse(c.text, { ...ctx, patients: village });
  if (x.form !== c.form) bad.push(`form ${x.form}, expected ${c.form}`);
  const options = village.filter(p => x.candidateIds.includes(p.id));
  if (c.patient && !options.some(p => p.name === c.patient)) bad.push(`patient ${options.map(p => p.name).join('/') || 'none'}, expected ${c.patient}`);
  const p = options.find(p => p.name === c.patient) ?? options[0];
  const all = { ...x.values, ...Forms.computed(c.form, p, t) };
  for (const [k, want] of Object.entries(c.expect)) {
    const got = all[k];
    const ok = got != null && (Forms.form(c.form).fields.find(f => f.id === k)?.type === 'multi_choice'
      ? got.split(',').sort().join() === want.split(',').sort().join() : got === want);
    if (!ok) bad.push(`${k}=${got ?? 'missing'}, expected ${want}`);
  }
  if (c.ask !== undefined) {
    const next = Forms.missing(c.form, all)[0]?.id ?? null;
    if (next !== c.ask) bad.push(`next question ${next}, expected ${c.ask}`);
  }
  const fired = danger(c.form, all);
  for (const r of c.rules ?? []) if (!fired.includes(r)) bad.push(`rule ${r} did not fire (fired: ${fired.join() || 'none'})`);
  if (c.quiet && fired.some(Forms.refers)) bad.push(`unexpected alert ${fired.join()}`);
  console.log(`${bad.length ? 'FAIL' : 'PASS'} ${c.id} ${c.title}${bad.length ? '\n     ' + bad.join('\n     ') : ''}`);
  failed += bad.length ? 1 : 0;
}

// Thresholds: the boundaries the Kotlin RulesTest checks.
const checks = [
  ['anc_visit', { bp_systolic: '140', bp_diastolic: '80' }, 'anc_high_bp', true],
  ['anc_visit', { bp_systolic: '139', bp_diastolic: '89' }, 'anc_high_bp', false],
  ['anc_visit', { hb_gm: '6.9' }, 'anc_severe_anaemia', true],
  ['anc_visit', { hb_gm: '7' }, 'anc_moderate_anaemia', true],
  ['pnc_hbnc_visit', { pads_per_day: '6' }, 'pnc_heavy_bleeding', true],
  ['pnc_hbnc_visit', { baby_temp_f: '99.1' }, 'nb_fever', true],
  ['pnc_hbnc_visit', { baby_temp_f: '94.9' }, 'nb_very_cold', true],
  ['pnc_hbnc_visit', { breathing_rate: '61' }, 'nb_breathing', true],
  ['hbyc_visit', { breaths_per_min: '50', recent_illness: 'cough_or_fast_breathing' }, 'child_fast_breathing', true],
];
for (const [form, v, id, want] of checks) {
  const got = danger(form, v, null, 6).includes(id);
  if (got !== want) { failed++; console.log(`FAIL threshold ${id} ${JSON.stringify(v)}: ${got}`); }
}
// Ported Android rules: registration computed fields, names, skip words, JSY claim, monthly family-planning visit.
const expect = (ok, what) => { checks.push(what); if (!ok) { failed++; console.log('FAIL ' + what); } };
const reg = Forms.computed('pregnancy_registration', null, Forms.epochDay('2026-11-29'), { lmp_date: '2026-10-01' });
expect(reg.edd === '2027-07-08' && reg.weeks_at_registration === '8' && reg.registered_within_12_weeks === 'yes', 'registration computed ' + JSON.stringify(reg));
const askIds = (form, v) => Forms.toAsk(form, v).map(f => f.id).join();
expect(askIds('anc_visit', { weeks_pregnant: '30' }) === 'weight_kg,bp_systolic,bp_diastolic,hb_gm,urine_albumin,foetal_movement,symptoms,twins',
  'ANC asks required + danger-rule fields: ' + askIds('anc_visit', { weeks_pregnant: '30' }));
expect(!askIds('anc_visit', { weeks_pregnant: '10' }).includes('foetal_movement'), 'ask_when still applies (no foetal movement before 20 weeks)');
expect(askIds('eligible_couple_followup', { pregnancy_suspected: 'yes' }).includes('pregnancy_test') && !askIds('pregnancy_registration', {}).includes('past_illness'),
  'EC asks the pregnancy test when suspected; registration skips optional history');
expect(Forms.redactHiv('wajan 55 HIV positive hai BP 120 by 80') === 'wajan 55 […] BP 120 by 80' && Forms.redactHiv('एचआईवी टेस्ट नेगेटिव आया वज़न 55') === '[…] वज़न 55'
  && Forms.redactHiv('archive theek') === 'archive theek', 'HIV status is never stored');
const pages = readFileSync(new URL('./public/index.html', import.meta.url), 'utf8');
for (const c of cases.filter(c => c.demo)) expect(pages.includes(`data-demo="${c.text}"`), `home page has demo sentence ${c.id}`);
expect(Forms.nameOnly('काजल के घर गई थी') === 'काजल', 'nameOnly Devanagari');
expect(!Forms.firstNameFits('Priya Kumari', village.find(p => p.name === 'Sunita Kumari')) &&
  Forms.firstNameFits('सुनीता देवी', village.find(p => p.name === 'Sunita Devi')), 'surname alone is not a match');
expect(Forms.skip('छोड़ो') === 'one' && Forms.skip('sab chhodo') === 'all' && Forms.skip('58 kilo') === null, 'skip words');
for (const a of ['पता नहीं है', 'पता नही है', 'मुझे नहीं पता', 'टेस्ट नहीं हुआ तो पता नहीं', 'मालूम नही', 'याद नहीं', 'yaad nahi', "I don't know", 'आई डोंट नो', 'kuch pata hi nahi'])
  expect(Forms.skip(a) === 'one', `"${a}" leaves the answer blank`);
for (const a of ['नहीं', 'कुछ नहीं', 'जाँच नहीं हुई', 'नहीं, सूजन नहीं है']) expect(Forms.skip(a) === null, `"${a}" is an answer, not a skip`);
// The built-in parser must never read the question's own words as the answer.
for (const id of ['anc_visit', 'pnc_hbnc_visit', 'hbyc_visit']) for (const f of Forms.toAsk(id, { weeks_pregnant: '30' })) {
  const v = parse(`Sawal (${f.id}): ${f.ask_hi}\nJawab: पता नही है`, { form: id, asking: f.id }).values;
  expect(!Object.keys(v).length, `built-in parser: unknown ${id}.${f.id} stays blank, got ${JSON.stringify(v)}`);
}
expect(parse('Sawal (symptoms): सूजन या सिरदर्द?\nJawab: सूजन है', { form: 'anc_visit', asking: 'symptoms' }).values.symptoms === 'swelling_hands_face', 'built-in parser still reads the answer');
const spoken = parse('वजन 55 किलो बच्चे के हिलने का पता नहीं', { form: 'anc_visit' }).values;
expect(spoken.weight_kg === '55' && !('foetal_movement' in spoken), 'unknown inside a sentence stays blank: ' + JSON.stringify(spoken));
const mg = Forms.mergeAi('anc_visit', [{ field: 'urine_albumin', value: 'unknown' }, { field: 'twins', value: 'Unknown' }, { field: 'weight_kg', value: '55' }], { urine_albumin: 'absent', hb_gm: '9' });
expect(JSON.stringify(mg) === JSON.stringify({ values: { hb_gm: '9', weight_kg: '55' }, unknown: ['urine_albumin', 'twins'] }), 'AI "unknown" blanks the field: ' + JSON.stringify(mg));
expect(Forms.command('aaj kiske ghar jaana hai') === 'plan' && Forms.command('kitna paisa bana') === 'money', 'voice commands');
const deliv = { id: 99, patientId: 12, day: t, createdAt: t * 864e5, form: 'delivery_outcome', values: { delivery_place: 'phc' }, danger: [] };
const jsy = vs => claim(vs, village, t).find(l => l.type === 'jsy').amount;
expect(jsy([...Demo.visits(t), deliv]) - jsy(Demo.visits(t)) === 600, 'JSY Rs 600 for an institutional delivery');
expect(jsy([...Demo.visits(t), { ...deliv, values: { delivery_place: 'home' } }]) === jsy(Demo.visits(t)), 'no JSY for a home delivery');
expect(dueList(village, Demo.visits(t), t).some(d => d.patient.id === 11), 'EC Geeta Devi due this month');
const ec = { id: 98, patientId: 11, day: t, createdAt: 0, form: 'eligible_couple_followup', values: {}, danger: [] };
expect(!dueList(village, [...Demo.visits(t), ec], t).some(d => d.patient.id === 11), "EC not due after this month's visit");

// Every saved visit shows in the incentive section: the rupees it earned, or what it counts towards.
const mk = (patientId, form, dangerIds = [], values = {}) => ({ id: 97, patientId, day: t, createdAt: t * 864e5, form, values, danger: dangerIds });
const payOf = v => visitPay([...Demo.visits(t), v], village, t).find(r => r.visit.id === 97);
expect(payOf(mk(12, 'anc_visit', ['anc_high_bp'])).rupees === 100, 'high-risk ANC visit earns Rs 100');
expect(payOf(mk(8, 'hbyc_visit')).rupees === 50, 'HBYC visit earns Rs 50');
expect(payOf(mk(12, 'anc_visit')).rupees === 0 && payOf(mk(12, 'anc_visit')).note.includes('JSY') && payOf(mk(12, 'anc_visit')).note.includes('600'), 'normal ANC counts towards JSY Rs 600');
expect(payOf(mk(4, 'pnc_hbnc_visit')).note.includes('HBNC 2/6'), 'PNC visit shows HBNC progress: ' + payOf(mk(4, 'pnc_hbnc_visit')).note);
expect(payOf(mk(6, 'anc_visit')).note.includes('delivered'), 'ANC for a woman listed as delivered is pointed out');
expect(payOf(mk(9, 'eligible_couple_followup')).note.includes('2000'), 'family-planning visit is part of the routine amount');
const paid = visitPay(Demo.visits(t), village, t).reduce((a, r) => a + r.rupees, 0);
expect(paid + 2000 === claim(Demo.visits(t), village, t).reduce((a, l) => a + l.amount, 0), 'per-visit rupees add up to the claim');
expect(upcoming([mk(12, 'anc_visit')], village).some(u => u.patient.id === 12 && u.done === 1 && u.rupees === 600), 'pregnant woman is in still-to-earn');

console.log(failed ? `\n${failed} failed` : `\nAll ${cases.length} sentences + ${checks.length} rule checks passed`);
process.exit(failed ? 1 : 0);
