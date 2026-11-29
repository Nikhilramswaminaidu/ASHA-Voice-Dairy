// Made-up demo village, same as DemoData in the Android app. No real names, Aadhaar or phone numbers.
// t = today as an epoch day; all dates are relative to it.

export const patients = t => [
  { id: 1, name: 'Sunita Devi', family: 'Ramesh ka parivaar', kind: 'PREG', lmpDay: t - 212 },
  { id: 2, name: 'Sunita Kumari', family: 'Suresh ka parivaar', kind: 'PREG', lmpDay: t - 125 },
  { id: 3, name: 'Rekha Yadav', family: 'Mohan ka parivaar', kind: 'PREG', lmpDay: t - 65 },
  { id: 4, name: 'Pooja Sharma', family: 'Vinod ka parivaar', kind: 'MOTHER', birthDay: t - 7 },
  { id: 5, name: 'Pooja ka beta', family: 'Pooja Sharma', kind: 'NEWBORN', birthDay: t - 7, motherId: 4 },
  { id: 6, name: 'Anita Verma', family: 'Rakesh ka parivaar', kind: 'MOTHER', birthDay: t - 3, homeBirth: true },
  { id: 7, name: 'Anita ki beti', family: 'Anita Verma', kind: 'NEWBORN', birthDay: t - 3, homeBirth: true, motherId: 6 },
  { id: 8, name: 'Raju', family: 'Meena Kumari ka beta', kind: 'CHILD', birthDay: t - 95 },
  { id: 9, name: 'Meena Kumari', family: 'Raju ki maa', kind: 'EC' },
  { id: 10, name: 'Golu', family: 'Geeta Devi ka beta', kind: 'CHILD', birthDay: t - 186 },
  { id: 11, name: 'Geeta Devi', family: 'Golu ki maa', kind: 'EC' },
  { id: 12, name: 'Kamla Singh', family: 'Ajay ka parivaar', kind: 'PREG', lmpDay: t - 255 },
  { id: 13, name: 'Lakshmi Bai', family: 'Shankar ka parivaar', kind: 'MOTHER', birthDay: t - 30 },
  { id: 14, name: 'Lakshmi ka beta', family: 'Lakshmi Bai', kind: 'NEWBORN', birthDay: t - 30, motherId: 13 },
  { id: 15, name: 'Savitri Devi', family: 'Ramu ka parivaar', kind: 'PREG', lmpDay: t - 160 },
];

const date = d => new Date(d * 864e5).toISOString().slice(0, 10);
let n = 0;
const v = (t, patientId, ago, form, values, danger = []) =>
  ({ id: ++n, patientId, day: t - ago, createdAt: (t - ago) * 864e5, form, values, danger });

export const visits = t => (n = 0, [
  v(t, 1, 35, 'anc_visit', { anc_number: '2', weeks_pregnant: '25', weight_kg: '54', bp_systolic: '120', bp_diastolic: '80',
    ifa_tablets: '100', foetal_movement: 'normal', symptoms: 'none' }),
  v(t, 3, 10, 'anc_visit', { anc_number: '1', weeks_pregnant: '7', weight_kg: '48', bp_systolic: '110', bp_diastolic: '70',
    folic_acid_tablets: '30', symptoms: 'none' }),
  v(t, 15, 5, 'anc_visit', { anc_number: '2', weeks_pregnant: '22', weight_kg: '52', bp_systolic: '118', bp_diastolic: '76',
    hb_gm: '9.5', ifa_tablets: '200', foetal_movement: 'normal', symptoms: 'none' }, ['anc_moderate_anaemia']),
  v(t, 4, 7, 'delivery_outcome', { delivery_date: date(t - 7), delivery_place: 'phc', conducted_by: 'staff_nurse',
    delivery_type: 'normal', live_births: '1', baby_sex: 'male', term: 'full_term', cried_at_birth: 'yes',
    birth_weight_kg: '2.9', breastfed_within_1h: 'yes', birth_doses: 'bcg,opv_0,hep_b_0,vitamin_k' }),
  v(t, 4, 4, 'pnc_hbnc_visit', { visit_day: '3', pads_per_day: '3', mother_danger_signs: 'none', baby_temp_f: '98.4',
    feeding: '9', feeding_stopped: 'no', chest_indrawing: 'no', jaundice: 'none', cord: 'normal', baby_danger_signs: 'none' }),
  v(t, 13, 2, 'pnc_hbnc_visit', { visit_day: '28', pads_per_day: '1', mother_danger_signs: 'none', baby_weight_kg: '3.6',
    baby_temp_f: '98.6', feeding: '10', feeding_stopped: 'no', chest_indrawing: 'no', jaundice: 'none', baby_danger_signs: 'none' }),
  v(t, 11, 33, 'eligible_couple_followup', { living_children: '1 beta', youngest_child_age: '5 mahine',
    contraceptive_in_use: 'oral_pills', pregnancy_suspected: 'no' }),
]);

/** Today as a local epoch day (the browser's clock, not UTC). */
export const today = () => Math.floor((Date.now() - new Date().getTimezoneOffset() * 6e4) / 864e5);
