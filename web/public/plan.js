// Visits due and the incentive claim, computed from saved visits only. Port of Rules.dueList / Rules.claim (Android).
// Rates: NHM "ASHA Incentives" Annexure I, 2025-26. Fixed in code: only the register decides what she is paid.

export const RATES = {
  routine: { label: 'नियमित काम (VHND, बैठक, रजिस्टर)', en: 'Routine activities', rupees: 2000 },
  hrp_anc: { label: 'जोखिम गर्भ फ़ॉलो-अप (max 3)', en: 'High-risk pregnancy follow-up', rupees: 100 },
  hbnc: { label: 'HBNC: सब विज़िट पूरे', en: 'HBNC schedule complete', rupees: 250 },
  hbyc: { label: 'HBYC: बच्चे की घर विज़िट (max 5)', en: 'Young child home visit', rupees: 50 },
};

const ancStart = [0, 14, 28, 36], ancEnd = [12, 26, 34, 42];
const pncHome = [1, 3, 7, 14, 21, 28, 42], pncFacility = [3, 7, 14, 21, 28, 42];
const hbycMonths = [3, 6, 9, 12, 15];

/** Visits due now, most urgent first: danger-sign patients, then the longest waiting. */
export function dueList(patients, visits, today) {
  const saved = [...visits].sort((a, b) => a.day - b.day);
  const of = (p, form) => saved.filter(v => v.patientId === p.id && v.form === form);
  const doneSince = (p, form, from) => of(p, form).some(v => v.day >= from);
  return patients.map(p => {
    const risk = saved.filter(v => v.patientId === p.id).at(-1)?.danger?.length > 0;
    let due = null; // [reason, day the window opened, rupees]
    if (p.kind === 'PREG' && p.lmpDay != null) {
      const w = Math.floor((today - p.lmpDay) / 7);
      const n = ancStart.findIndex((s, i) => w >= s && w <= ancEnd[i]);
      const from = n >= 0 ? p.lmpDay + ancStart[n] * 7 : null;
      if (from != null && !doneSince(p, 'anc_visit', from)) {
        const pay = risk && of(p, 'anc_visit').filter(v => v.danger.length).length < 3 ? RATES.hrp_anc.rupees : 0;
        due = [`गर्भ जाँच ${n + 1} बाकी (${w} हफ़्ते)`, from, pay];
      }
    } else if (p.kind === 'MOTHER' && p.birthDay != null) {
      const age = today - p.birthDay, days = p.homeBirth ? pncHome : pncFacility;
      const i = days.findLastIndex(d => d <= age), until = days[i + 1] ?? 49;
      if (i >= 0 && age < until && !doneSince(p, 'pnc_hbnc_visit', p.birthDay + days[i])) {
        const pay = of(p, 'pnc_hbnc_visit').length === days.length - 1 ? RATES.hbnc.rupees : 0;
        due = [`प्रसव के बाद विज़िट — दिन ${days[i]} (माँ + बच्चा)`, p.birthDay + days[i], pay];
      }
    } else if (p.kind === 'CHILD' && p.birthDay != null) {
      const age = today - p.birthDay;
      const i = hbycMonths.findLastIndex(m => Math.floor(m * 30.4) <= age);
      const from = i >= 0 ? p.birthDay + Math.floor(hbycMonths[i] * 30.4) : null;
      const until = hbycMonths[i + 1] != null ? p.birthDay + Math.floor(hbycMonths[i + 1] * 30.4) : p.birthDay + 548;
      if (from != null && today < until && !doneSince(p, 'hbyc_visit', from))
        due = [`HBYC विज़िट — ${hbycMonths[i]} महीने`, from, of(p, 'hbyc_visit').length < 5 ? RATES.hbyc.rupees : 0];
    }
    return due && { patient: p, reason: due[0], waitingDays: Math.max(0, today - due[1]), risk, rupees: due[2] };
  }).filter(Boolean).sort((a, b) => (b.risk - a.risk) || (b.waitingDays - a.waitingDays));
}

const monthOf = d => new Date(d * 864e5).toISOString().slice(0, 7);

/** This month's claim lines; evidence = the visits that earn each line (proof for the ANM). */
export function claim(visits, patients, today) {
  const month = monthOf(today), inMonth = v => monthOf(v.day) === month;
  const saved = [...visits].sort((a, b) => a.day - b.day || a.createdAt - b.createdAt);
  const byPatient = Object.values(Object.groupBy(saved, v => v.patientId));
  const capped = (form, max, ok = () => true) => byPatient.flatMap(vs => vs.filter(v => v.form === form && ok(v)).slice(0, max)).filter(inMonth);
  const home = new Set(patients.filter(p => p.homeBirth).map(p => p.id));
  const earned = {
    hrp_anc: capped('anc_visit', 3, v => v.danger.length > 0),
    hbnc: byPatient.map(vs => vs.filter(v => v.form === 'pnc_hbnc_visit')[home.has(vs[0].patientId) ? 6 : 5]).filter(Boolean).filter(inMonth),
    hbyc: capped('hbyc_visit', 5),
  };
  return Object.entries(RATES).map(([type, r]) => {
    const evidence = earned[type] ?? [];
    const count = type === 'routine' ? 1 : evidence.length;
    return { type, ...r, count, evidence, amount: r.rupees * count };
  });
}

export const earnedOn = (lines, day) => lines.reduce((s, l) => s + l.rupees * l.evidence.filter(v => v.day === day).length, 0);
