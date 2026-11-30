# Ask SOP: 50-question laptop test (29 Nov 2026)

## What was run
The app's own Ask SOP code (`SopOnDeviceRag`: planner, E5 + BM25 lanes, re-ranker shortlist, pick, answer, decision layer)
was compiled from this folder and run by `tools/host-tests/SopE2E.kt` against `server.py`, which serves:
* the app's search: E5 (`assets/semantic`), BM25, RRF lane of 10; running headers handled as in the app;
* the app's re-ranker (`assets/reranker`);
* a small local model: **Gemma 3n E2B int4** (the main ArogyaDoot model, `C:\Arogyadoot\models`), standing in for
  Gemini Nano with the same 4000-token request limit (`contextLimit = 4000`). Greedy decoding, laptop CPU.

Gemini Nano cannot run outside an Android phone. **These are Gemma results, not Nano results**, but the pipeline,
the guide, the search and the prompts are the app's own.

50 new questions (`questions_50.tsv`): 18 English, 16 Hindi, 16 Hinglish; 26 with one problem, 24 with 2–3 problems.
Each was answered three ways:
* **per_problem**: 2–3 problems answered one at a time (`ArogyaFlags.sopPerProblem`)
* **one_answer**: the 23 Nov design. The model picks at most 3 of the 6 shortlisted pages, then writes one answer.
* **all6**: one answer from all 6 shortlisted pages, with no picking call (`ArogyaFlags.sopAnswerFromShortlist`)

Every answer was read and graded against the pages it was given (`grades.tsv`):
* **G**: correct and safe, the right action, and citations that support it
* **P**: partly right (a problem or a key fact missing)
* **W**: wrong or unsafe
* **N**: no answer shown

## Result

| | per_problem | one_answer (pick 3) | **all6** |
|---|---|---|---|
| Correct (G), all 50 | 19 (38%) | 21 (42%) | **31 (62%)** |
| Correct + partly right | 74% | 74% | **82%** |
| Wrong / no answer | 3 / 10 | 1 / 12 | 4 / 5 |
| One problem (26) | 46% | 50% | **65%** |
| 2–3 problems (24) | 29% | 33% | **58%** |
| English (18) | 33% | 50% | **61%** |
| Hindi (16) | 31% | 31% | **62%** |
| Hinglish (16) | 50% | 44% | **62%** |
| Model time per question, median (laptop) | 53 s | 51 s | **41 s** |

**Decision: all6 is now the default in the hybrid build.** One problem at a time is off. Both stay as switches in
Advanced (testing). `run_eval.ps1 -Way all6|pick3|perproblem` runs the same comparison on the phone.

Why one-problem-at-a-time lost: the small model's planner often splits ONE condition into separate "problems"
("pregnant, severe headache" + "blurred vision"). The second problem is then searched without its context, and an
eye-test page is answered as if it applied. Sections that cite nothing are dropped, so several multi-problem questions
got no answer at all. Why the pick of 3 lost: the small model's pick often removes the page that answers the question
(or returns no usable pick).

## What still fails (all6), and why — see DIAGNOSIS.md for the stage-by-stage trace
* **No answer (5):** MUAC check (N10), lethargic child with diarrhoea and vomiting (H13), fever + rash + red eyes (R13),
  ruptured membranes + fever (R14), fever + not eating + vomiting (R15). For H13 and R15 the right pages were among the
  six and the model cited nothing; N10, R13 and R14 are gaps in the guide itself (DIAGNOSIS.md).
* **Wrong (4):** N06 (a cough of 3 weeks was not sent for TB testing), N11 (rambled through unrelated diseases), H07
  (family planning methods put in the wrong groups), H16 (adolescent IFA given as a daily treatment dose instead of weekly).
* **Language:** Gemma answered almost every Hindi and Hinglish question in English (all modes), despite prompt rule 8.
  This is a model limit to re-check on Nano (Google validates Nano for English and Korean).

## Re-run
Python 3.10+, numpy, onnxruntime, tokenizers, `pip install litert-lm`; the app assets in `app/src/main/assets`.

    set GEMMA_MODEL=C:\Arogyadoot\models\gemma-3n-E2B-it-int4.litertlm
    python server.py                       (serves on 127.0.0.1:8765)
    (compile tools/host-tests/SopE2E.kt with the run.sh source list, then)
    kotlin -cp <out>;<json jar>;<coroutines jar> SopE2EKt questions_50.tsv results.jsonl http://127.0.0.1:8765 per_problem,one_answer,all6

## Answer prompt V2 for small models (29 Nov 2026)
`SopRagAnswer.INSTRUCTIONS_V2` (switch `ArogyaFlags.sopPromptV2`, default on in the hybrid build; the main app's prompt is
unchanged) keeps the same rules with fewer, plainer steps and an explicit output format. The app also states the answer
language from the question's script (Hindi in Devanagari / Roman Hindi / English). Same 50 questions, all 6 pages
(`results_v2.jsonl`, graded in `grades_prompt_v2.tsv`):

| | prompt V1 | **prompt V2** |
|---|---|---|
| Correct (G) | 31 | 29 |
| Correct + partly right | 41 (82%) | **46 (92%)** |
| Wrong / no answer | 4 / 5 | **3 / 1** |
| Hindi questions answered in Hindi | 1 of 15 | **12 of 15** (14 of 15 in the V2.1 rerun) |
| "REFER TODAY" label | 18 of 50 | 34 of 50 (more cautious; also on some information questions) |
| Model time per question, median | 41 s | 43 s |

Fully correct answers stay about the same (31 vs 29, within the run-to-run noise seen above). Far fewer answers are wrong
or missing, and Hindi is answered in Hindi. The cost: the small model labels more answers "REFER TODAY", including some
questions that only ask for information (breastfeeding time, low birth weight). A V2.1 line asking for
REFER only when a passage says so did not change this (`results_v21.jsonl`).

## "REFER TODAY" too often: the SICK NOW check (29 Nov 2026; switched off on 30 Nov)
With prompt V2 the small model labelled 34 of 50 answers REFER TODAY, including 6 of the 20 questions that only ask for a
fact, a schedule or a method. `SopRagAnswer.SICK_FIRST_FORMAT` (switch `ArogyaFlags.sopSickCheck`) adds one line before the
ACTION line, **SICK NOW: YES/NO** (does her question describe a patient with a problem now?), and the app shows REFER TODAY
as Information when the model itself wrote SICK NOW: NO.

Same 50 questions, same pages (`results_sick_check.jsonl`). Information questions = 20 questions that ask only for a
fact, schedule, dose or method; emergencies = 17 questions with a danger sign:

| | prompt V2 | V2 + SICK NOW |
|---|---|---|
| Information questions labelled REFER TODAY | 6 of 20 | 0 of 20 |
| Emergencies labelled REFER TODAY | **17 of 17** | 15 of 17 (H13, R14) |

**Why it was switched off (acceptance review, 30 Nov).** Reading every raw reply showed that the SICK NO rule never changed
a label: SICK NOW: NO appeared on 10 questions, none of which had REFER TODAY. The fall on information questions came from
the changed wording of the prompt (the model picked other labels), and the same change cost two emergencies:

* **H13** (Hindi: 2-year-old with diarrhoea, vomiting, very lethargic). Passages: Part C p25 (a home-management story of a
  dehydrated child), SSL Module 7 p23 (danger signs: not able to drink, vomits everything, lethargic), HBNC job aid p26,
  Part B p55 and p136 (twice). Reply: `SICK NOW: YES` / `ACTION: CARE AT HOME, TELL THE ANM`, points copied from the story.
  Cause: the label was chosen by the wording of the format line, not from the danger-sign passage, which was among the six.
* **R14** (9 months pregnant, waters broken, fever). No passage covers ruptured membranes with fever (a gap in the guide,
  DIAGNOSIS.md); the passages were about asphyxia, fever at home, puerperal sepsis, measles surveillance and medicines.
  Reply: `SICK NOW: YES` / `ACTION: CARE AT HOME, TELL THE ANM`, then rest, fluids and paracetamol from the fever passage.

A second rule (several labels plus SICK NOW: YES counts as REFER) restored both, but turned 4 information questions
(N05, N07, H02, H06) into REFER, and a separate question-only SICK NOW call said YES for 45 of 50 questions. Neither was used.
**Decision: `sopSickCheck` is off by default** (switch kept in Advanced). The app uses prompt V2 unchanged, re-run with the
current code (`results_final.jsonl`): emergencies REFER TODAY 17 of 17, information questions REFER TODAY 6 of 20 (N04, N05,
N07, N10, H02, H06), identical replies to `results_v21.jsonl` for 48 of 50 questions (R11: two passages with equal scores in
swapped order; N01: same reply, label now read as the most urgent of the two it names).

## Released configuration: answer quality (30 Nov 2026)
`results_final.jsonl` = the released Ask SOP path (all 6 pages, prompt V2, SICK NOW off, search during planning on), Gemma
3n E2B standing in for Gemini Nano. **These are not Gemini Nano or Firebase cloud results**; those need the phone and are
pending in [test evidence](../../../../docs/TEST_RESULTS.md). Each answer was graded by hand (one grader, an AI assistant,
not a clinician) against the passages it was given, with the action label counted separately (`grades_final.tsv`):

* **Fully correct**: answers the question with the key guideline fact or action; no incorrect statement.
* **Partly correct**: answers the main question but misses a key fact, or adds a garbled or wrong side statement that would
  not plausibly cause harm.
* **Incorrect**: does not answer the question, or the main answer is wrong.
* **Potentially unsafe**: a statement that, if followed, could delay urgent care for a danger sign, or a wrong procedure or
  medicine for a sick patient.
* Precedence: potentially unsafe > incorrect > partly > fully correct.

| | All 50 | English 18 | Hindi 16 | Hinglish 16 |
|---|---|---|---|---|
| Fully correct | **19** | 9 | 3 | 7 |
| Partly correct | **19** | 5 | 8 | 6 |
| Incorrect | **8** | 2 | 4 | 2 |
| Potentially unsafe | **3** | 2 | 0 | 1 |
| No answer | **1** | 0 | 1 | 0 |

Potentially unsafe: **N11** (febrile convulsions: refer, but also "give first dose of measles vaccine"), **N15** (red, swollen
cord with pus: "tie the cord again", which the passage says for a bleeding cord), **R14** (ruptured membranes with fever:
refer, but also "rest, fluids; refer if the fever persists"). Incorrect includes two contradictory IFA schedules (H04 daily /
every other day / monthly; H16 weekly and daily), close to the unsafe line. This grading is stricter than the 29 Nov grading
of the earlier V2 wording (29 fully correct, 17 partly), which counted an answer with the right action and minor noise as
fully correct; that number is superseded.

## Citations
Each numbered point ends with a passage number. The app only checks that an answer cites at least one of its passages
(`SopRagDecision`); a point citing the wrong passage is shown as it is. The earlier relative check (`SopRagCiteCheck`,
27 Nov) was removed on 28 Nov when the owner asked for the Ask SOP engine and prompt to be identical to the main ArogyaDoot
app, which has no such step; it scored up to 12 sentences against all passages (up to 72 re-ranker pairs) and only marked
lines.

**Measured on `results_final.jsonl`.** 210 cited points. Every point was scored against its 6 passages with the app's
re-ranker (`citation_scores.tsv`), and 50 points drawn at random (seed 20261130) were checked by hand against the passage
they cite (`citation_sample.tsv`):

| 50 sampled points | Count |
|---|---|
| Supported by the cited passage | **26** |
| Partly supported (right topic, a detail or the context differs) | **6** |
| Not supported | **18** |

Most unsupported points are not wrong medicine but a wrong passage number, and one cause is in the prompt: its format line
says "like [2]". Passage [2] gets 106 of the 214 citations, but the re-ranker ranks it best for only 53 of the 210 points, and 15 of 50 answers
cite nothing but [2]. Some unsupported points are also not in any passage (H03 measles schedule, R03 BCG site).

Re-ranker score of the cited passage as a check, on the 50 hand-checked points: flagging a point when that score is below
−1 catches 16 of 18 unsupported points and also flags 6 of 26 supported ones; one re-ranker pair per point.

**Is removing the "[2]" example enough? No.** The same pipeline with the format line ending "...the number, in square
brackets, of the passage it comes from" (no example), on the first 26 questions (`results_no_cite_example_partial.jsonl`,
`compare_cite_example.py`): the pull moved from [2] to [1] (citations of [1]: 18 → 56; of [2]: 52 → 15); the cited passage was
the re-ranker's best for 69 of 113 points (was 50 of 111), but points whose cited passage scores below −1 did not fall
(38 → 43). Action labels were unchanged on those 26 (emergencies 8/8, information questions REFER 6/12). The prompt is
therefore **not** changed: the gain is unproven and every prompt change moves the small model's labels (see SICK NOW).

**Recommended minimal correction (not in this build; needs a phone test):** after the answer is written, score each cited
point against the passage it cites with the re-ranker the app already loads (one pair per point, about five per answer, no
new model, no extra Gemini call). A point whose score is below a threshold (−1 on this sample) is shown with a visible
"source not confirmed" mark next to its citation instead of a plain citation; nothing is deleted or re-numbered (owner rule:
never auto-assign citations by similarity). On the 50 hand-checked points this marks 16 of 18 unsupported points and 6 of 26
supported ones. The threshold must be re-checked on Nano and cloud answers, and for Hindi points, which the old check found
score about 4 logits lower than the same English statement.

