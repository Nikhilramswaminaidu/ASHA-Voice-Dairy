// Port of Rules.danger() from the Android app (logic/Rules.kt), same thresholds. Fixed rules in code, never the AI.
// Never diagnose: a rule only leads to "tell the ANM / call 108". Messages and severity come from asha-forms.json.

const num = (v, k) => (v[k] == null || v[k] === '' || Number.isNaN(Number(v[k]))) ? null : Number(v[k]);
const codes = (v, k) => (v[k] ?? '').split(',').filter(Boolean);
const hasAny = (v, k, ...c) => codes(v, k).some(x => c.includes(x));
const anyExceptNone = (v, k) => codes(v, k).some(x => x !== 'none');

/** Ids of the rules that fire. v = recorded values + computed fields. */
export function danger(form, v, prevBabyWeight = null, ageMonths = null) {
  const out = [];
  const rule = (id, fires) => { if (fires) out.push(id); };
  const sys = num(v, 'bp_systolic') ?? 0, dia = num(v, 'bp_diastolic') ?? 0;
  const highBp = sys >= 140 || dia >= 90;
  const day = num(v, 'visit_day');
  if (form === 'anc_visit') {
    const hb = num(v, 'hb_gm');
    rule('anc_high_bp', highBp);
    rule('anc_preeclampsia', highBp && (v.urine_albumin === '2_plus_or_more' ||
      hasAny(v, 'symptoms', 'severe_headache', 'blurred_vision', 'swelling_hands_face')));
    rule('anc_severe_anaemia', hb != null && hb < 7);
    rule('anc_moderate_anaemia', hb != null && hb >= 7 && hb < 11);
    rule('anc_bleeding_convulsions', hasAny(v, 'symptoms', 'vaginal_bleeding', 'convulsions'));
    rule('anc_foetal_movement', ['decreased', 'absent'].includes(v.foetal_movement));
    rule('anc_other_high_risk', hasAny(v, 'symptoms', 'foul_discharge', 'severe_abdominal_pain') || v.twins === 'yes');
  } else if (form === 'delivery_outcome') {
    const bw = num(v, 'birth_weight_kg');
    rule('nb_very_low_weight', bw != null && bw < 1.8);
    rule('nb_low_weight', bw != null && bw >= 1.8 && bw < 2.5);
    rule('birth_not_cried', v.cried_at_birth === 'no');
  } else if (form === 'pnc_hbnc_visit') {
    const fever = num(v, 'mother_fever'), w = num(v, 'baby_weight_kg'), temp = num(v, 'baby_temp_f');
    rule('pnc_heavy_bleeding', (num(v, 'pads_per_day') ?? 0) > 5);
    rule('pnc_sepsis', fever != null && (fever > 102 || (fever > 100 && v.foul_discharge === 'yes')));
    rule('pnc_mother_danger', anyExceptNone(v, 'mother_danger_signs'));
    rule('nb_very_low_weight', w != null && day != null && day <= 2 && w < 1.8);
    rule('nb_low_weight', w != null && w >= 1.8 && w < 2.5);
    rule('nb_no_weight_gain', w != null && prevBabyWeight != null && day != null && day > 7 && w <= prevBabyWeight);
    rule('nb_fever', temp != null && temp > 99);
    rule('nb_very_cold', temp != null && temp < 95);
    rule('nb_cold', temp != null && temp >= 95 && temp < 97);
    rule('nb_breathing', (num(v, 'breathing_rate') ?? 0) > 60 || v.chest_indrawing === 'yes');
    const j = v.jaundice;
    rule('nb_jaundice', j === 'palms_and_soles' || (j != null && j !== 'none' && day != null && (day <= 1 || day > 14)));
    rule('nb_feeding', v.feeding_stopped === 'yes' || ['weak', 'absent'].includes(v.cry));
    rule('nb_local_infection', (v.cord != null && v.cord !== 'normal') || v.skin_pustules === 'more_than_10_or_large_boil');
    rule('nb_danger_signs', anyExceptNone(v, 'baby_danger_signs'));
    rule('nb_not_enough_milk', num(v, 'urine_times') != null && num(v, 'urine_times') < 6);
  } else if (form === 'hbyc_visit') {
    const bpm = num(v, 'breaths_per_min');
    rule('child_danger_signs', anyExceptNone(v, 'child_danger_signs'));
    rule('child_fast_breathing', bpm != null && ageMonths != null && ((ageMonths < 12 && bpm >= 50) || (ageMonths >= 12 && bpm >= 40)));
    rule('child_severe_underweight', v.growth_zone === 'red' || v.muac_zone === 'red');
    rule('child_underweight', v.growth_zone === 'yellow');
    rule('child_diarrhoea', hasAny(v, 'recent_illness', 'diarrhoea'));
  } else if (form === 'eligible_couple_followup') {
    rule('ec_pregnant', v.pregnancy_test === 'positive');
  }
  return out;
}

/** Every rule id implemented above; the test checks this matches asha-forms.json exactly. */
export const implemented = ['anc_high_bp', 'anc_preeclampsia', 'anc_severe_anaemia', 'anc_moderate_anaemia',
  'anc_bleeding_convulsions', 'anc_foetal_movement', 'anc_other_high_risk', 'pnc_heavy_bleeding', 'pnc_sepsis',
  'pnc_mother_danger', 'nb_very_low_weight', 'nb_low_weight', 'nb_no_weight_gain', 'nb_fever', 'nb_cold', 'nb_very_cold',
  'nb_breathing', 'nb_jaundice', 'nb_feeding', 'nb_local_infection', 'nb_danger_signs', 'nb_not_enough_milk',
  'birth_not_cried', 'child_danger_signs', 'child_fast_breathing', 'child_severe_underweight', 'child_underweight',
  'child_diarrhoea', 'ec_pregnant'];
