# ASHA form questions for the app

Questions and fields taken from official NHM and MoHFW formats that ASHAs and ANMs fill in. The same content is in `asha-forms.json` for Claude Code to use directly.

- **Spoken question (Hindi)** is what the app asks aloud only if she didn't already say it.
- Fields marked *computed* are never asked; the app works them out.
- **Required** fields are the ones the app asks for before saving.


## Pregnancy registration

**Register:** RCH register, Pregnant Women section (PW-1)  
**When:** Once, as early as possible (ideally within 12 weeks).

| Field | Spoken question (Hindi) | Type | Required | Source |
|---|---|---|---|---|
| Pregnant woman's name | गर्भवती महिला का नाम क्या है? | text | Yes | RCH |
| Husband's name<br><sub>Write 'Not applicable' if not disclosed.</sub> | पति का नाम क्या है? | text |  | RCH |
| Age | उनकी उम्र कितनी है? | number (years) | Yes | RCH |
| Mobile number (self, husband or family)<br><sub>Mandatory in the RCH register. Use made-up numbers in the demo.</sub> | मोबाइल नंबर क्या है? उनका, पति का या घर में किसी का? | phone | Yes | RCH |
| Last menstrual period (LMP) | आखिरी माहवारी किस तारीख को हुई थी? | date | Yes | RCH |
| Expected date of delivery | *computed: lmp_date + 280 days* | date |  | RCH |
| Weeks pregnant at registration | *computed: completed weeks from lmp_date to today* | number (weeks) |  | RCH |
| Registered within 12 weeks | *computed: weeks_at_registration <= 12* | boolean |  | RCH |
| Weight at registration | उनका वज़न कितना है? | number (kg) |  | RCH |
| Total number of pregnancies including this one | यह कौन सी बार गर्भ है? | number |  | RCH |
| Complications in the last two pregnancies<br><sub>ask when total_pregnancies > 1</sub> | पिछली डिलीवरी में कोई दिक्कत हुई थी? जैसे दौरे, ज़्यादा खून बहना, ऑपरेशन, बच्चा मरा पैदा हुआ? | multi_choice: convulsions, bleeding before delivery APH, high bp PIH, repeated abortion, stillbirth, congenital anomaly, caesarean, blood transfusion, twins, obstructed labour, bleeding after delivery PPH, other, none |  | RCH |
| Past illness<br><sub>The RCH manual says HIV-positive status is never written in the register. Do not store it; mark high risk and refer instead.</sub> | क्या उन्हें पहले से कोई बीमारी है? जैसे टीबी, शुगर, बीपी, दिल की बीमारी, दौरे, दमा? | multi_choice: tb, diabetes, hypertension, heart disease, epilepsy, asthma, hepatitis b, other, none |  | RCH |
| Where she plans to deliver | डिलीवरी कहाँ कराने का सोचा है? | choice: district hospital, chc, phc, sub centre, other public, accredited private, other private, home |  | RCH |
| MCP card given | क्या उन्हें माँ-बच्चा सुरक्षा कार्ड (MCP कार्ड) मिल गया? | boolean |  | ANCREG |

## Pregnancy check-up (ANC) visit

**Register:** RCH register, PW-2 (ANC visits)  
**When:** 4 visits: 1st within 12 weeks, 2nd at 14-26 weeks, 3rd at 28-34 weeks, 4th from 36 weeks to term. At least 4 weeks apart.

| Field | Spoken question (Hindi) | Type | Required | Source |
|---|---|---|---|---|
| Which pregnant woman | आप किसके घर गईं? | patient_ref | Yes | RCH |
| Date of visit | *computed: today unless she says otherwise* | date |  | RCH |
| Completed weeks of pregnancy | *computed: from lmp_date* | number (weeks) |  | RCH |
| ANC visit number (1-4) | *computed: from weeks_pregnant window* | number |  | RCH |
| Weight | उनका वज़न कितना था? | number (kg) | Yes | RCH |
| Blood pressure, upper number<br><sub>Parse '150 by 100', '150 over 100', 'dedh sau by sau' into systolic and diastolic.</sub> | बीपी कितना था? ऊपर वाला नंबर? | number (mmHg) | Yes | RCH |
| Blood pressure, lower number | और नीचे वाला नंबर? | number (mmHg) | Yes | RCH |
| Haemoglobin | खून की जाँच में एचबी कितना आया? | number (g/dl) |  | RCH |
| Urine albumin (protein) | पेशाब की जाँच में प्रोटीन (एल्ब्यूमिन) आया? | choice: absent, present, 2 plus or more, not done |  | RCH |
| Urine sugar | पेशाब में शुगर आई? | choice: absent, present, not done |  | RCH |
| Tetanus injection given today<br><sub>Sources name TT; current programmes use Td. Label it as your state does.</sub> | आज टिटनेस का टीका लगा? पहला, दूसरा या बूस्टर? | choice: tt1, tt2, booster, not given, not applicable |  | RCH |
| Folic acid tablets given<br><sub>ask when weeks_pregnant <= 12</sub> | फोलिक एसिड की कितनी गोलियाँ दीं? | number |  | RCH |
| Iron (IFA) tablets given<br><sub>ask when weeks_pregnant > 12; Normal course is 100 tablets (1 a day). If Hb 9-11, 200 tablets (2 a day).</sub> | आयरन की कितनी गोलियाँ दीं? | number |  | RCH |
| Baby's movements<br><sub>ask when weeks_pregnant >= 20; The RCH manual gives no start week; 20 weeks is an assumption.</sub> | बच्चा पेट में ठीक से हिलता-डुलता है? | choice: normal, increased, decreased, absent |  | RCH |
| Warning symptoms | कोई तकलीफ़ है? जैसे खून आना, तेज़ सिरदर्द, धुंधला दिखना, हाथ-मुँह पर सूजन, दौरे, बदबूदार पानी, तेज़ पेट दर्द, बुखार? | multi_choice: vaginal bleeding, severe headache, blurred vision, swelling hands face, convulsions, foul discharge, severe abdominal pain, fever, none | Yes | RCH |
| Twins known | क्या जुड़वाँ बच्चे बताए गए हैं? | boolean |  | RCH |
| Family planning choice after delivery<br><sub>ask when anc_number == 3</sub> | डिलीवरी के बाद कौन सा परिवार नियोजन तरीका अपनाना चाहेंगी? | choice: ppiucd, female sterilisation pps, male sterilisation, condom, traditional, other, cant decide, none |  | RCH |
| Referred to a facility | क्या उन्हें अस्पताल भेजा? | boolean |  | RCH |
| Referral facility<br><sub>ask when referred == yes</sub> | किस अस्पताल भेजा? | choice: phc, chc, district hospital, private, other |  | RCH |

## Delivery and newborn at birth

**Register:** RCH register, PW-3  
**When:** Once, after delivery.

| Field | Spoken question (Hindi) | Type | Required | Source |
|---|---|---|---|---|
| Mother | किसकी डिलीवरी हुई? | patient_ref | Yes | RCH |
| Date of delivery | डिलीवरी किस तारीख को हुई? | date | Yes | RCH |
| Time of delivery | किस समय हुई? | time |  | RCH |
| Place of delivery | डिलीवरी कहाँ हुई? | choice: district hospital, chc, phc, sub centre, accredited private, private, home, other | Yes | RCH |
| Who conducted it | डिलीवरी किसने कराई? | choice: anm, lhv, doctor, staff nurse, relative, other |  | RCH |
| Type of delivery | नॉर्मल हुई या ऑपरेशन से? | choice: normal, assisted, caesarean | Yes | RCH |
| Complications during delivery | डिलीवरी में कोई दिक्कत हुई? ज़्यादा खून, आँवल न निकलना? | multi_choice: pph heavy bleeding, retained placenta, obstructed, prolapsed cord, other, none |  | RCH |
| Number of live births | कितने बच्चे जीवित पैदा हुए? | number | Yes | RCH |
| Number of stillbirths | *computed: * | number |  | RCH |
| Baby's sex | बेटा हुआ या बेटी? | choice: male, female | Yes | RCH |
| Full term or preterm | बच्चा पूरे दिनों का था या जल्दी पैदा हुआ? | choice: full term, preterm |  | RCH |
| Cried immediately at birth | पैदा होते ही बच्चा रोया था? | boolean | Yes | RCH |
| Birth weight | बच्चे का वज़न कितना था? | number (kg) | Yes | RCH |
| Breastfed within 1 hour | एक घंटे के अंदर माँ का दूध पिलाया? | boolean | Yes | RCH |
| Visible birth defect | बच्चे में कोई जन्मजात कमी दिखी? जैसे कटा होंठ, टेढ़ा पैर? | choice: cleft lip palate, neural tube defect, club foot, hydrocephalus, imperforate anus, downs syndrome, other, none |  | RCH |
| Birth vaccines and vitamin K | जन्म के टीके लगे? बीसीजी, पोलियो की ज़ीरो खुराक, हेपेटाइटिस बी, विटामिन के? | multi_choice: bcg, opv 0, hep b 0, vitamin k, none |  | RCH |

## Home visit after delivery: mother and newborn (PNC / HBNC)

**Register:** RCH register PW-4 / PW-4A and the HBNC home visit format  
**When:** Home birth: days 1, 3, 7, 14, 21, 28, 42. Facility birth: days 3, 7, 14, 21, 28, 42. Sick, SNCU-discharged or low-birth-weight babies get extra visits at 3, 6, 9, 12 months.

| Field | Spoken question (Hindi) | Type | Required | Source |
|---|---|---|---|---|
| Mother | किसके घर गईं? | patient_ref | Yes | RCH |
| Day after birth | *computed: days since delivery_date* | number |  | RCH |
| Pads or cloths changed per day<br><sub>More than 5 pads a day, or more than one thick cloth soaked, means heavy bleeding (Module 6).</sub> | माँ दिन में कितने पैड या कपड़े बदल रही है? | number | Yes | M6 |
| Mother has fever | माँ को बुखार है? थर्मामीटर में कितना आया? | number (°F) |  | HBNCLEAF |
| Foul-smelling discharge | नीचे से बदबूदार पानी आ रहा है? | boolean |  | M6 |
| Mother's danger signs | माँ को दौरे, बेहोशी, अजीब बोलना, तेज़ सिरदर्द, धुंधला दिखना, साँस में तकलीफ़ या तेज़ पेट दर्द है? | multi_choice: fits or abnormal speech, unconscious, severe headache blurred vision, difficulty breathing, severe abdominal pain, none | Yes | RCH |
| Mother's full meals in 24 hours<br><sub>From the Module 6 home visit form (Annexe 6, p.70); not verified verbatim. Advise more food if fewer than 4.</sub> | माँ दिन में कितनी बार पूरा खाना खा रही है? | number |  | M6 |
| Breastfeeding problems | दूध पिलाने में कोई दिक्कत? दूध नहीं आ रहा, कम लगता है, निप्पल फटे, स्तन में दर्द या सूजन? | multi_choice: no milk, feels insufficient, cracked nipples, painful or engorged breasts, none |  | M6 |
| Iron tablets given to mother | माँ को आयरन की कितनी गोलियाँ दीं? | number |  | RCH |
| Family planning method adopted<br><sub>ask when visit_day >= 42</sub> | कोई परिवार नियोजन तरीका अपनाया? | choice: iucd, condom, female sterilisation, male sterilisation, none, other |  | RCH |
| Baby's weight<br><sub>ask when visit_day in [1,2,7,14,21,28,42]</sub> | बच्चे का वज़न कितना है? | number (kg) | Yes | M6 |
| Baby's temperature | बच्चे का तापमान कितना है? | number (°F) | Yes | M6 |
| Baby feeding<br><sub>Expected 8-10 feeds in 24 hours. Ask whether feeding is less or has stopped.</sub> | बच्चा ठीक से दूध पी रहा है? दिन-रात में कितनी बार? | number | Yes | M6 |
| Feeding less or stopped | क्या बच्चे ने दूध पीना कम कर दिया या बंद कर दिया? | boolean | Yes | M6 |
| Times baby passed urine in 24 hours<br><sub>Fewer than 6 times a day suggests not enough milk (Module 6 p.55).</sub> | बच्चा दिन में कितनी बार पेशाब करता है? | number |  | M6 |
| Breaths per minute | बच्चे की एक मिनट में कितनी साँसें गिनीं? | number (per minute) |  | HBNCLEAF |
| Chest indrawing | साँस लेते समय पसली अंदर धँसती है? | boolean | Yes | HBNCLEAF |
| Yellow skin or eyes | बच्चे की त्वचा या आँखें पीली हैं? हथेली और तलवे भी पीले हैं? | choice: none, face or body, palms and soles | Yes | HBNCLEAF |
| Umbilical cord | नाल ठीक है? खून, मवाद, लाली या सूजन? | choice: normal, bleeding, pus or redness or swelling |  | HBNCLEAF |
| Eyes | आँखें ठीक हैं? मवाद या सूजन? | choice: normal, pus, swollen with pus |  | M6 |
| Skin pustules | त्वचा पर फुंसियाँ हैं? दस से ज़्यादा? | choice: none, fewer than 10, more than 10 or large boil |  | HBNCLEAF |
| Cry | बच्चा कैसे रोता है? ज़ोर से, धीमे, या बिल्कुल नहीं? | choice: normal, weak, absent |  | M6 |
| Other baby danger signs | बच्चा सुस्त है, ढीला पड़ा है, दौरे पड़ते हैं, पेट फूला और बार-बार उल्टी, होंठ नीले, या कहीं से खून? | multi_choice: lethargic or limp, convulsions, abdominal distension with vomiting, bluish lips or tongue, bleeding any site, pallor, none | Yes | HBNCLEAF |
| Referred | क्या माँ या बच्चे को अस्पताल भेजा? | boolean |  | RCH |

## Young child home visit (HBYC)

**Register:** HBYC home visit card  
**When:** At 3, 6, 9, 12 and 15 months.

| Field | Spoken question (Hindi) | Type | Required | Source |
|---|---|---|---|---|
| Which child | किस बच्चे के घर गईं? | patient_ref | Yes | HBYCG |
| Visit (3, 6, 9, 12 or 15 months) | *computed: from child's date of birth* | number |  | HBYCG |
| Mother has MCP card | माँ के पास MCP कार्ड है? | boolean |  | HBYCG |
| Child's weight | बच्चे का वज़न कितना है? | number (kg) |  | HBYCG |
| Growth chart zone<br><sub>Red = severe underweight; refer to NRC. A curve falling into a lower band also needs referral.</sub> | MCP कार्ड में वज़न किस रंग में है? हरा, पीला या लाल? | choice: green, yellow, red, not recorded | Yes | HBYCG |
| Breastfeeding<br><sub>Only breast milk until 6 months.</sub> | बच्चा अभी भी माँ का दूध पी रहा है? | boolean | Yes | HBYCG |
| Meals of solid food per day<br><sub>ask when visit_month >= 6</sub> | बच्चा दिन में कितनी बार खाना खाता है? | number |  | HBYCG |
| Amount per meal<br><sub>ask when visit_month >= 6; Guide: 6 m 2-3 tbsp, 7-9 m half katori, 10-12 m 3/4 to 1 katori, 13-15 m 1 katori (job aid; 1 katori = 200 ml). The guidelines use cups (250 ml); pick one.</sub> | हर बार कितना खाता है? कितने चम्मच या कटोरी? | text |  | HBYCJA |
| Vaccines up to date for age | उम्र के हिसाब से सारे टीके लग गए? | boolean | Yes | HBYCG |
| Vitamin A given<br><sub>ask when visit_month >= 9</sub> | विटामिन ए की खुराक मिली? | boolean |  | HBYCJA |
| IFA syrup bottle given and used<br><sub>ask when visit_month >= 6; 1 ml twice a week after food; new bottle every 6 months.</sub> | आयरन सिरप की बोतल दी? हफ्ते में दो बार दे रहे हैं? | boolean |  | HBYCG |
| ORS packet given<br><sub>ask when visit_month >= 6</sub> | ओआरएस का पैकेट दिया और बनाना सिखाया? | boolean |  | HBYCG |
| Hand-washing counselled | हाथ धोने के बारे में बताया? | boolean |  | HBYCG |
| Play and communication counselled | बच्चे से खेलने और बात करने के बारे में बताया? | boolean |  | HBYCG |
| Illness in the last 15 days | पिछले 15 दिनों में दस्त, खाँसी, तेज़ साँस या बुखार हुआ? | multi_choice: diarrhoea, cough or fast breathing, fever, none |  | RCH |
| Breaths per minute<br><sub>ask when recent_illness includes cough_or_fast_breathing</sub> | एक मिनट में कितनी साँसें गिनीं? | number |  | HBYCG |
| Child danger signs | बच्चा कुछ पी नहीं पा रहा, सब उल्टी कर देता है, दौरे, बहुत सुस्त, पसली धँसना, दोनों पैरों में सूजन, या मल में खून? | multi_choice: cannot drink or feed, vomits everything, convulsions, very sleepy or unconscious, chest indrawing, swelling both feet, blood in stool, none | Yes | HBYCG |
| MUAC tape colour<br><sub>ask when visit_month >= 6</sub> | बाँह की पट्टी (MUAC) किस रंग पर आई? | choice: green, yellow, red, not measured |  | HBYCG |
| Referred to hospital | क्या बच्चे को अस्पताल भेजा? | boolean |  | HBYCG |

## Eligible couple monthly visit (family planning)

**Register:** RCH register EC-1 / EC-2 and the Eligible Couple register  
**When:** Monthly, April to March, for currently married couples where the wife is 15-44. Stops after confirmed sterilisation.

| Field | Spoken question (Hindi) | Type | Required | Source |
|---|---|---|---|---|
| Which woman | किसके घर गईं? | patient_ref | Yes | RCH |
| Living children (boys, girls) | कितने बच्चे हैं? कितने बेटे, कितनी बेटियाँ? | text |  | ECREG |
| Age of youngest child | सबसे छोटा बच्चा कितने साल या महीने का है? | text |  | ECREG |
| Family planning method in use<br><sub>Emergency pills are not a regular method.</sub> | अभी कौन सा परिवार नियोजन तरीका इस्तेमाल कर रहे हैं? | multi_choice: condom, oral pills, copper t 380a, copper t 375, female sterilisation, male sterilisation, emergency pill, none, other | Yes | RCH |
| Pregnancy suspected | क्या इस महीने माहवारी नहीं आई या गर्भ का शक है? | boolean | Yes | RCH |
| Pregnancy test result<br><sub>ask when pregnancy_suspected == yes; Positive: start pregnancy_registration.</sub> | प्रेगनेंसी जाँच की? क्या आया? | choice: positive, negative, not done |  | RCH |
| Reason for not using a method<br><sub>ask when contraceptive_in_use == none</sub> | कोई तरीका क्यों नहीं अपना रहे? | text |  | ECREG |

## Danger-sign rules (implement in code, never by the AI)

| Rule | Condition | What to do | What the app says | Source |
|---|---|---|---|---|
| anc_high_bp | `bp_systolic >= 140 or bp_diastolic >= 90` | 🟠 Refer today | बीपी बहुत ज़्यादा है। यह खतरे का संकेत है। आज ही ANM दीदी या अस्पताल भेजें। | RCH |
| anc_preeclampsia | `(bp_systolic >= 140 or bp_diastolic >= 90) and (urine_albumin == '2_plus_or_more' or symptoms has any ['severe_headache','blurred_vision','swelling_hands_face'])` | 🔴 Call 108 / refer now | बीपी ज़्यादा है और साथ में सूजन, सिरदर्द या पेशाब में प्रोटीन है। यह बहुत गंभीर है। तुरंत 108 बुलाएँ। | RCH; M6 p.30-31 |
| anc_severe_anaemia | `hb_gm < 7` | 🟠 Refer today | खून की बहुत ज़्यादा कमी है। आज ही अस्पताल भेजें। | RCH; M6 p.28 |
| anc_moderate_anaemia | `hb_gm >= 7 and hb_gm < 11` | 🟡 Advise and follow up | खून की कमी है। आयरन की दो गोली रोज़ देनी हैं और ANM दीदी को बताएँ। | RCH; M6 p.28 |
| anc_bleeding_convulsions | `symptoms has any ['vaginal_bleeding','convulsions']` | 🔴 Call 108 / refer now | खून आना या दौरे पड़ना बहुत खतरनाक है। तुरंत 108 बुलाएँ। | RCH; M6 p.30-31 |
| anc_foetal_movement | `foetal_movement in ['decreased','absent']` | 🔴 Call 108 / refer now | बच्चे का हिलना कम या बंद है। तुरंत अस्पताल ले जाएँ। | RCH; M6 p.30 |
| anc_other_high_risk | `symptoms has any ['foul_discharge','severe_abdominal_pain'] or twins == yes` | 🟠 Refer today | यह ज़्यादा जोखिम वाला गर्भ है। ANM दीदी को आज बताएँ और अस्पताल में जाँच कराएँ। | RCH |
| pnc_heavy_bleeding | `pads_per_day > 5` | 🔴 Call 108 / refer now | माँ का खून बहुत ज़्यादा बह रहा है। तुरंत 108 बुलाएँ। | M6 p.39 |
| pnc_sepsis | `mother_fever > 102 or (mother_fever > 100 and foul_discharge == yes)` | 🟠 Refer today | माँ को तेज़ बुखार और संक्रमण के लक्षण हैं। आज ही अस्पताल भेजें। | HBNCLEAF; M6 p.39 |
| pnc_mother_danger | `mother_danger_signs has any except 'none'` | 🔴 Call 108 / refer now | माँ में खतरे के लक्षण हैं। तुरंत 108 बुलाएँ। | RCH; HBNCLEAF; M6 p.39 |
| nb_very_low_weight | `birth_weight_kg < 1.8 or (visit_day <= 2 and baby_weight_kg < 1.8)` | 🔴 Call 108 / refer now | बच्चे का वज़न 1.8 किलो से कम है। तुरंत बड़े अस्पताल (SNCU) भेजें। | M6 p.46, 49; HBNCLEAF |
| nb_low_weight | `weight between 1.8 and 2.5 kg` | 🟡 Advise and follow up | बच्चे का वज़न कम है। उसे गर्म रखें, बार-बार दूध पिलाएँ और ज़्यादा बार देखने आएँ। | M6 p.46; HBNCLEAF |
| nb_no_weight_gain | `baby_weight_kg <= previous baby_weight_kg (after day 7)` | 🟠 Refer today | बच्चे का वज़न नहीं बढ़ रहा। ANM दीदी को आज बताएँ। | RCH; HBNCLEAF |
| nb_fever | `baby_temp_f > 99` | 🟠 Refer today | बच्चे को बुखार है। ज़्यादा कपड़े हों तो हटाकर आधे घंटे बाद फिर नापें। फिर भी ज़्यादा हो तो अस्पताल भेजें। | M6 p.58-60; HBNCLEAF |
| nb_cold | `baby_temp_f < 97` | 🟡 Advise and follow up | बच्चा ठंडा है। उसे माँ की छाती से चिपकाकर (कंगारू तरीके से) गर्म करें। | M6 p.58-60 |
| nb_very_cold | `baby_temp_f < 95` | 🟠 Refer today | बच्चा बहुत ठंडा है। तुरंत माँ की छाती से चिपकाकर गर्म करें और ANM दीदी को बुलाएँ। | M6 p.58-60 |
| nb_breathing | `breathing_rate > 60 or chest_indrawing == yes` | 🔴 Call 108 / refer now | बच्चे को साँस लेने में तकलीफ़ है। तुरंत अस्पताल ले जाएँ। | HBNCLEAF |
| nb_jaundice | `jaundice == 'palms_and_soles' or (jaundice != 'none' and (visit_day <= 1 or visit_day > 14))` | 🟠 Refer today | बच्चे का पीलिया खतरनाक हो सकता है। आज ही अस्पताल भेजें। | HBNCLEAF |
| nb_feeding | `feeding_stopped == yes or cry in ['weak','absent']` | 🔴 Call 108 / refer now | बच्चा दूध नहीं पी रहा या ठीक से नहीं रो रहा। यह संक्रमण का संकेत है। तुरंत अस्पताल ले जाएँ। | M6; HBNCLEAF |
| nb_local_infection | `cord != 'normal' or skin_pustules == 'more_than_10_or_large_boil'` | 🟠 Refer today | नाल या त्वचा में संक्रमण है। आज ही ANM दीदी को दिखाएँ। | HBNCLEAF |
| nb_danger_signs | `baby_danger_signs has any except 'none'` | 🔴 Call 108 / refer now | बच्चे में खतरे के लक्षण हैं। तुरंत 108 बुलाएँ। | HBNCLEAF; M6 |
| nb_not_enough_milk | `urine_times < 6` | 🟡 Advise and follow up | बच्चे को शायद पूरा दूध नहीं मिल रहा। हर दो घंटे में दूध पिलाने को कहें। | M6 p.55 |
| birth_not_cried | `cried_at_birth == no` | 🟠 Refer today | बच्चा पैदा होते ही नहीं रोया था। उसे डॉक्टर को दिखाना ज़रूरी है। | RCH |
| child_danger_signs | `child_danger_signs has any except 'none'` | 🔴 Call 108 / refer now | बच्चे में खतरे के लक्षण हैं। तुरंत अस्पताल ले जाएँ। | HBYCG Annexure 4; HBYCJA p.27 |
| child_fast_breathing | `(age_months < 12 and breaths_per_min >= 50) or (age_months >= 12 and breaths_per_min >= 40)` | 🔴 Call 108 / refer now | बच्चा तेज़ साँस ले रहा है। यह निमोनिया हो सकता है। तुरंत अस्पताल ले जाएँ। | HBYCG Annexure 4 |
| child_severe_underweight | `growth_zone == 'red' or muac_zone == 'red'` | 🟠 Refer today | बच्चे का वज़न बहुत कम है। पोषण केंद्र (NRC) भेजें। | HBYCG |
| child_underweight | `growth_zone == 'yellow'` | 🟡 Advise and follow up | बच्चे का वज़न कम है। खाने की मात्रा और बार बढ़ाएँ और आंगनवाड़ी में वज़न कराते रहें। | HBYCG |
| child_diarrhoea | `recent_illness has 'diarrhoea'` | 🟡 Advise and follow up | हर दस्त के बाद ओआरएस और 14 दिन तक रोज़ ज़िंक की गोली दें। खून आए, बुखार हो या पी न पाए तो अस्पताल ले जाएँ। | HBYCJA p.25 |
| ec_pregnant | `pregnancy_test == 'positive'` | 🔵 Next step | बधाई हो। अब गर्भवती महिला का पंजीकरण करते हैं। | RCH |

## Visit schedules

- **Pregnancy (ANC):** 1st up to 12 weeks, 2nd 14-26 weeks, 3rd 28-34 weeks, 4th 36 weeks to term.
- **After delivery (PNC/HBNC):** home birth days 1, 3, 7, 14, 21, 28, 42; facility birth days 3, 7, 14, 21, 28, 42. Low-birth-weight or SNCU babies also at 3, 6, 9, 12 months. Mother every 2 weeks after day 42 until the child is 2.
- **Young child (HBYC):** 3, 6, 9, 12, 15 months.
- **Eligible couples:** monthly.

## Incentives

Only the HBYC rate is national: ₹50 per visit, ₹250 per child for all five visits. Other incentive rates vary by state, so the app keeps them in an editable table.

## Check before the demo

- **Get the danger thresholds reviewed by someone with medical training.** They come from official training material, but this list is a summary, not clinical guidance.
- **Mother's meals per day** and some newborn items come from the Module 6 home visit form (pages 68-71), which I could only read in summary. Check those pages before using the exact wording.
- **Sources disagree in places:** newborn fever (re-check after unwrapping vs refer straight away), feeding amounts (katori vs cup), and the 2nd ANC window (13-26 vs 14-26 weeks).
- **Never record HIV status.** The RCH manual says to mark the woman high risk and refer instead.
- **Calcium and Td:** the registers I found list IFA and TT only. Add calcium and rename TT to Td if your state's current forms do.
- The children's immunisation register (CH-1 to CH-3) tables were not in the text I could read. The HBYC card and EC register cover the essentials.

## Sources

- **RCH:** [Instruction manual for ANM to record information in RCH register v1.1 (UP NHM, 2014)](https://upnrhm.gov.in/assets/site-files/downloads/Instruction_manual_for_ANM_to_record_information_in_RCH_register_version_1.1.pdf)
- **ANCREG:** [NHSRC resource material: ANC Register](https://www.nhsrcindia.org/sites/default/files/2021-04/Resource%20Material%20-%20Day%201%20Primary%20Register%20Activity%20-%20ANC%20Register_0.pdf)
- **ECREG:** [NHSRC resource material: Eligible Couple & Children Register](https://nhsrcindia.org/sites/default/files/2021-04/Resource%20Material%20-%20Day%201%20Primary%20Register%20Activity%20-%20Eligible%20Couple%20%20Children%20Register_0.pdf)
- **M6:** [ASHA Training Module 6 (MoHFW), HBNC](https://hbnc-hbyc.mohfw.gov.in/assets/document/ASHA_Training_Module_6.pdf)
- **HBNCLEAF:** [HBNC leaflet, revised (NHM Assam)](https://nhm.assam.gov.in/sites/default/files/swf_utility_folder/departments/nhm_lipl_in_oid_6/menu/document/hbnc_leaflet_revised_eng.pdf)
- **PPC:** [Post Partum Care Home Visits for Normal Babies (NHSRC)](https://nhsrcindia.org/sites/default/files/2021-05/Post%20Partum%20Care%20Home%20Visits%20For%20Normal%20Babies%20English.pdf)
- **HBYCJA:** [Job Aid for ASHA on HBYC (MoHFW, 2018)](https://hbnc-hbyc.mohfw.gov.in/assets/document/English-Job%20Aid%20for%20ASHA%20on%20HBYC.pdf)
- **HBYCG:** [HBYC Operational Guidelines (MoHFW, 2018)](https://hbnc-hbyc.mohfw.gov.in/assets/document/HBYC_Guidelines.pdf)
