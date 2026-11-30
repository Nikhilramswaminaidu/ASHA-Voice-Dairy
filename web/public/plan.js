// Visits due and the incentive claim, computed from saved visits only. Port of Rules.dueList / Rules.claim (Android).
// Rates: NHM "ASHA Incentives" Annexure I, 2025-26. Fixed in code: only the register decides what she is paid.

export const RATES = {
  routine: { label: 'नियमित काम (VHND, बैठक, रजिस्टर)', en: 'Routine activities', rupees: 2000 },
  jsy: { label: 'JSY: गर्भ जाँच + संस्थागत प्रसव (गाँव)', en: 'JSY: ANC + institutional delivery (rural)', rupees: 600 },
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
    } else if ((p.kind === 'CHILD' || p.kind === 'NEWBORN') && p.birthDay != null) {
      const age = today - p.birthDay;
      const i = hbycMonths.findLastIndex(m => Math.floor(m * 30.4) <= age);
      const from = i >= 0 ? p.birthDay + Math.floor(hbycMonths[i] * 30.4) : null;
      const until = hbycMonths[i + 1] != null ? p.birthDay + Math.floor(hbycMonths[i + 1] * 30.4) : p.birthDay + 548;
      if (from != null && today < until && !doneSince(p, 'hbyc_visit', from))
        due = [`HBYC विज़िट — ${hbycMonths[i]} महीने`, from, of(p, 'hbyc_visit').length < 5 ? RATES.hbyc.rupees : 0];
    } else if (p.kind === 'EC') {
      // Any day this month is on time: never "waiting", so it sorts after health check-ups.
      if (!doneSince(p, 'eligible_couple_followup', monthStart(today))) due = ['परिवार नियोजन — इस महीने का विज़िट', today, 0];
    }
    return due && { patient: p, reason: due[0], waitingDays: Math.max(0, today - due[1]), risk, rupees: due[2] };
  }).filter(Boolean).sort((a, b) => (b.risk - a.risk) || (b.waitingDays - a.waitingDays));
}

const monthStart = d => { const x = new Date(d * 864e5); return Math.round(Date.UTC(x.getUTCFullYear(), x.getUTCMonth(), 1) / 864e5); };
const monthOf = d => new Date(d * 864e5).toISOString().slice(0, 7);

/** This month's claim lines; evidence = the visits that earn each line (proof for the ANM). */
export function claim(visits, patients, today) {
  const month = monthOf(today), inMonth = v => monthOf(v.day) === month;
  const saved = [...visits].sort((a, b) => a.day - b.day || a.createdAt - b.createdAt);
  const byPatient = Object.values(Object.groupBy(saved, v => v.patientId));
  const capped = (form, max, ok = () => true) => byPatient.flatMap(vs => vs.filter(v => v.form === form && ok(v)).slice(0, max)).filter(inMonth);
  const home = new Set(patients.filter(p => p.homeBirth).map(p => p.id));
  const earned = {
    jsy: saved.filter(v => v.form === 'delivery_outcome' && v.values.delivery_place && v.values.delivery_place !== 'home' && inMonth(v)),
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

/** Money still to come from work already started: "Pooja Sharma — HBNC 2/6 visit -> ₹250". */
export function upcoming(visits, patients) {
  const anc = p => visits.filter(v => v.patientId === p.id && v.form === 'anc_visit' && (p.lmpDay == null || v.day >= p.lmpDay)).length;
  const n = (p, form) => visits.filter(v => v.patientId === p.id && v.form === form).length;
  return patients.flatMap(p => {
    if (p.kind === 'PREG') return [{ patient: p, what: 'JSY', done: Math.min(anc(p), 4), need: 4, rupees: RATES.jsy.rupees }]; // paid at a facility delivery
    if (p.kind === 'MOTHER') { const need = p.homeBirth ? 7 : 6, done = n(p, 'pnc_hbnc_visit'); return done < need ? [{ patient: p, what: 'HBNC', done, need, rupees: RATES.hbnc.rupees }] : []; }
    if (p.kind === 'CHILD') { const done = n(p, 'hbyc_visit'); return done < 5 ? [{ patient: p, what: 'HBYC', done, need: 5, rupees: RATES.hbyc.rupees * (5 - done) }] : []; }
    return [];
  });
}

/** Every visit of this month with the rupees it earned (same rules as [claim]); if 0, what it counts towards. */
export function visitPay(visits, patients, today) {
  const lines = claim(visits, patients, today), coming = upcoming(visits, patients);
  const towards = { anc_visit: 'JSY', pregnancy_registration: 'JSY', pnc_hbnc_visit: 'HBNC', hbyc_visit: 'HBYC' };
  return visits.filter(v => monthOf(v.day) === monthOf(today)).sort((a, b) => b.day - a.day || b.createdAt - a.createdAt).map(v => {
    const earned = lines.filter(l => l.evidence.some(e => e.id === v.id)), p = patients.find(x => x.id === v.patientId);
    const rupees = earned.reduce((a, l) => a + l.rupees, 0);
    const next = coming.find(u => u.patient.id === v.patientId && u.what === towards[v.form]);
    const note = earned.length ? earned.map(l => l.label).join(', ')
      : next ? `${next.what} ${next.done}/${next.need} → ₹${next.rupees}${next.what === 'JSY' ? ' अस्पताल में प्रसव पर / at institutional delivery' : ''}`
      : v.form === 'anc_visit' && p?.kind === 'MOTHER' && v.day > p.birthDay ? 'सूची में प्रसव हो चुका है, नाम जाँचें / listed as already delivered, check the name'
      : towards[v.form] === 'JSY' ? 'JSY का हिस्सा / part of JSY'
      : v.form === 'eligible_couple_followup' ? `नियमित ₹${RATES.routine.rupees} में शामिल / part of the routine amount`
      : 'अलग राशि नहीं / no separate payment';
    return { visit: v, rupees, note };
  });
}

export const planSpeech = (due, name) => !due.length ? 'आज कोई विज़िट बाकी नहीं है।' : `${due.length} विज़िट बाकी हैं। ` +
  due.map((d, i) => `${i + 1}. ${name(d.patient)}${d.risk ? ', जोखिम वाली' : ''}, ${d.reason}${d.rupees ? `, ${d.rupees} रुपये मिलेंगे` : ''}।`).join(' ');

export const moneySpeech = lines => `इस महीने अब तक ${lines.reduce((a, l) => a + l.amount, 0)} रुपये बनेंगे। ` +
  lines.filter(l => l.count > 0).map(l => `${l.label}: ${l.amount} रुपये।`).join(' ');

/** The monthly claim as plain text for the ANM / ASHA facilitator: totals plus each earning visit as proof. */
export function claimText(lines, name, month) {
  const total = lines.reduce((a, l) => a + l.amount, 0);
  return [`ASHA protsahan rashi daava / Incentive claim - ${month}`, 'Gaon: Rampur (demo data)', '',
    ...lines.filter(l => l.amount > 0).flatMap(l => [`${l.en}: ${l.count} x Rs ${l.rupees} = Rs ${l.amount}`,
      ...l.evidence.map(v => `  - ${new Date(v.day * 864e5).toISOString().slice(0, 10)}  ${name(v.patientId)}`), '']),
    `Kul / Total: Rs ${total}`, 'ANM / ASHA facilitator kripya satyapit karein (verify) aur PFMS bhugtan ke liye block ko bhejein.'].join('\n');
}
