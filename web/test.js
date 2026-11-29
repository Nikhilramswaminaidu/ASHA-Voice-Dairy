// npm test: runs ../test-sentences.json through the fallback parser and the danger rules.
import { readFileSync } from 'node:fs';
import * as Forms from './src/forms.js';
import { parse } from './src/fallbackParser.js';
import { danger, implemented } from './src/dangerRules.js';
import * as Demo from './src/demo.js';
import { formsPath } from './src/paths.js';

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
console.log(failed ? `\n${failed} failed` : `\nAll ${cases.length} sentences + ${checks.length} thresholds passed`);
process.exit(failed ? 1 : 0);
