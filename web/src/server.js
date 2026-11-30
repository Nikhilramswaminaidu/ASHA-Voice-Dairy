// ASHA Voice Diary web demo server. Serves the app, and POST /api/extract turns a transcript into visit values.
// AI keys stay here (env vars); the browser never sees them. No key or an AI error -> the built-in parser.
import express from 'express';
import Anthropic from '@anthropic-ai/sdk';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import * as Forms from './forms.js';
import { parse as fallback } from './fallbackParser.js';
import { formsPath } from './paths.js';

const formsText = readFileSync(formsPath, 'utf8');
Forms.init(JSON.parse(formsText));

const env = process.env;
const GEMINI_MODEL = env.GEMINI_MODEL || 'gemini-3.5-flash-lite';
const provider = env.AI_PROVIDER === 'claude' && env.ANTHROPIC_API_KEY ? 'claude' : env.GEMINI_API_KEY ? 'gemini' : null;
const claude = provider === 'claude' ? new Anthropic({ apiKey: env.ANTHROPIC_API_KEY, timeout: 20_000, maxRetries: 1 }) : null;

// ---------- Same prompt and output schema as the Android app (ai/Ai.kt, object Prompt) ----------
const RULES = `You fill an official Indian health register form for an ASHA (village health worker) from what she said.
Input is spoken Hindi mixed with English and regional words, transcribed by a machine, and may contain
transcription errors. Infer the intended words.

Glossary: sujan = swelling, khoon ki kami = anaemia, teeka = vaccine, pet dard = abdominal pain,
bukhar = fever, doodh nahi pee raha = not feeding, sir dard = headache, dhundhla dikhna = blurred vision,
khoon aana = bleeding, dauri / daura = convulsions, thanda = cold, tez saans = fast breathing,
peela / peeliya = jaundice, ulti = vomiting, dast = diarrhoea, khansi = cough, wazan = weight, goli = tablet,
mahine = months, hafte = weeks, naal = umbilical cord, aanwal = placenta, beta = male, beti = female,
operation se = caesarean, ghar par = home, sarkari aspatal = district hospital / chc / phc as said.

Numbers may be spoken any way: "dedh sau by sau" = 150/100, "150 over 100" = 150/100,
"ek sau pachaas" = 150, "sava sau" = 125, "dhai" = 2.5, "saade teen" = 3.5, "pachpan kilo" = 55.

Choosing form_id (a visit fills exactly one form):
- pregnancy_registration: a newly found pregnancy being registered (new woman, LMP, "naya registration").
- anc_visit: check-up of a pregnant woman (BP, weight, Hb, iron tablets during pregnancy).
- delivery_outcome: she reports a delivery that happened (date, place, normal/operation, baby born).
- pnc_hbnc_visit: home visit after delivery to the mother and newborn (pads, baby temperature, feeding, cord).
- hbyc_visit: home visit to a young child of 3-15 months (growth, feeding, vaccines, ORS, MUAC).
- eligible_couple_followup: monthly family-planning visit to a married woman (method in use, missed period).

Values (one entry per field she clearly said or that follows directly from what she said):
- field: a field id of the chosen form only. value: as a string.
- number: digits only, in the unit shown ("55", "2.5", "98.6"). Fahrenheit for temperature.
- boolean: "yes" or "no". Use "no" only when she said so ("sujan nahi hai" -> no swelling).
- choice: exactly one option code. multi_choice: option codes joined by commas, or "none" if she said
  there is no such problem ("koi takleef nahi" -> symptoms "none").
- date: YYYY-MM-DD; resolve "kal" / "parso" / "das din pehle" from Today. phone: the digits said.
- Never fill computed fields; they are not listed. Never record HIV status, even if said.
- Do not invent values. If she didn't say it, leave the field out.
- "pata nahi" / "maloom nahi" / "yaad nahi" about a field means its value is exactly "unknown", and it is about that
  field only. It is never "no", "none", "absent", "normal" or "not_done". Examples:
  "albumin ka pata nahi" -> urine_albumin "unknown"; "peshab ki jaanch ka pata nahi" -> urine_albumin "unknown";
  "albumin test nahi hua, pata nahi" -> urine_albumin "unknown"; "albumin test nahi hua" -> urine_albumin "not_done";
  "judwa ka pata nahi" -> twins "unknown". Symptoms not mentioned at all -> leave symptoms out, not "none".

Other output:
- patient_name_heard: ALWAYS the person's name if she says one anywhere in the speech, as she said it
  ("" only if no name at all). For pregnancy_registration also put that woman's name in woman_name.
  patient_ids: ids from the patient list that could match phonetically (Sunita / Suneeta / Sunitha are
  the same); empty for a new registration.
- unclear_part: if one part of the speech is garbled and matters, a 2-5 word Roman-Hindi description of it
  (e.g. "BP wala hissa"); else "".
- If a CURRENT FORM is given, keep that form_id and return only fields the new speech gives or corrects.

FORMS (field id (type, unit): options — label):`;

const SYSTEM = RULES + '\n' + Forms.forms().map(f => `\n## ${f.id} — ${f.title}\n` + f.fields.filter(Forms.asked).map(x =>
  `- ${x.id} (${x.type}${x.unit ? ', ' + x.unit : ''}${x.required ? ', required' : ''})` +
  (x.options?.length ? ': ' + x.options.join('|') : '') + ` — ${x.label}`).join('\n')).join('\n');

const SCHEMA = {
  type: 'object', additionalProperties: false,
  properties: {
    form_id: { type: 'string', enum: Forms.forms().map(f => f.id) },
    patient_name_heard: { type: 'string' },
    patient_ids: { type: 'array', items: { type: 'integer' } },
    values: { type: 'array', items: { type: 'object', additionalProperties: false,
      properties: { field: { type: 'string', enum: [...new Set(Forms.forms().flatMap(f => f.fields.filter(Forms.asked).map(x => x.id)))] },
        value: { type: 'string' } }, required: ['field', 'value'] } },
    unclear_part: { type: 'string' },
  },
  required: ['form_id', 'patient_name_heard', 'patient_ids', 'values', 'unclear_part'],
};

async function gemini(user) {
  const res = await fetch(`https://generativelanguage.googleapis.com/v1beta/models/${GEMINI_MODEL}:generateContent`, {
    method: 'POST', signal: AbortSignal.timeout(20_000),
    headers: { 'x-goog-api-key': env.GEMINI_API_KEY, 'Content-Type': 'application/json' },
    body: JSON.stringify({
      systemInstruction: { parts: [{ text: SYSTEM }] },
      contents: [{ role: 'user', parts: [{ text: user }] }],
      generationConfig: { temperature: 0, responseMimeType: 'application/json', responseJsonSchema: SCHEMA },
    }),
  });
  if (!res.ok) throw new Error(`Gemini ${res.status}`);
  const parts = (await res.json()).candidates[0].content.parts;
  return parts.filter(p => !p.thought && p.text).at(-1).text; // thinking models may send thought parts first
}

async function anthropic(user) {
  const msg = await claude.messages.create({
    model: 'claude-haiku-5-5',
    max_tokens: 4000,
    system: [{ type: 'text', text: SYSTEM, cache_control: { type: 'ephemeral' } }],
    output_config: { effort: 'low', format: { type: 'json_schema', schema: SCHEMA } },
    messages: [{ role: 'user', content: user }],
  });
  if (msg.stop_reason === 'refusal') throw new Error('Claude refused');
  return msg.content.filter(b => b.type === 'text').map(b => b.text).join('');
}

/** Ai.kt Prompt.parse: keep the current form, drop unknown fields, validate every value in code. */
function parseAi(raw, form, current) {
  const o = JSON.parse(raw);
  const spec = Forms.form(form || o.form_id);
  return { form: spec.id, ...Forms.mergeAi(spec.id, o.values ?? [], current), heardName: o.patient_name_heard ?? '',
    candidateIds: o.patient_ids ?? [], unclear: o.unclear_part ?? '' };
}

const app = express();
app.use(express.json({ limit: '100kb' }));
app.use(express.static(fileURLToPath(new URL('../public', import.meta.url))));
// Pure logic modules shared with the browser (no secrets in them).
for (const m of ['forms.js', 'dangerRules.js', 'demo.js']) app.get(`/src/${m}`, (_, res) => res.sendFile(fileURLToPath(new URL(m, import.meta.url))));
app.get('/forms.json', (_, res) => res.type('json').send(formsText));
app.get('/api/health', (_, res) => res.json({ ok: true, ai: provider, model: provider === 'claude' ? 'claude-haiku-5-5' : provider ? GEMINI_MODEL : 'fallback' }));

app.post('/api/extract', async (req, res) => {
  const { text = '', form = null, current = {}, asking = null, patients = [], today = '' } = req.body ?? {};
  if (typeof text !== 'string' || !text.trim() || text.length > 2000) return res.status(400).json({ error: 'text required' });
  if (provider) {
    try {
      const user = `Today: ${today}\nPATIENT LIST (id: name, family, kind):\n` +
        patients.map(p => `${p.id}: ${p.name}, ${p.family}, ${p.kind}`).join('\n') +
        (form ? `\nCURRENT FORM: ${form}\nCURRENT VALUES: ${JSON.stringify(current)}` : '') + `\nNEW SPEECH FROM ASHA: ${text}`;
      const raw = provider === 'claude' ? await anthropic(user) : await gemini(user);
      return res.json({ ...parseAi(raw, form, current), provider });
    } catch (e) {
      console.warn(`AI failed, using the built-in parser: ${e.message}`);
    }
  }
  res.json(fallback(text, { form, current, asking, patients }));
});

const port = Number(env.PORT) || 3000;
app.listen(port, '0.0.0.0', () => console.log(`ASHA Voice Diary web on http://localhost:${port} (AI: ${provider ?? 'none, Demo Mode'})`));
