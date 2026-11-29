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

## "REFER TODAY" too often: the SICK NOW check (29 Nov 2026)
With prompt V2 the small model labelled 34 of 50 answers REFER TODAY, including 6 of the 20 questions that only ask for a
fact, a schedule or a method. Many of these labels were the first of the four labels copied from the format line.
`SopRagAnswer.SICK_FIRST_FORMAT` (switch `ArogyaFlags.sopSickCheck`, default on in the hybrid build) adds one line before
the ACTION line: **SICK NOW: YES/NO** — does her question describe a patient with a problem now? (a question about her
question, not the passages). The app then (`SopRagAnswer.splitAction`):
* shows REFER TODAY as **Information** when the model itself wrote SICK NOW: NO (the cited points are unchanged);
* takes the most urgent label when the ACTION line names several (it never picks the mildest).

Both lines come first, so a reply that is cut or stopped at a repetition loop keeps them. (Writing the label after the
points was tried first: it lost the label on such replies, including emergencies, and was dropped.)

Same 50 questions, same pages (`results_sick_check.jsonl`). Information questions = 20 questions that ask only for a
fact, schedule, dose or method; emergencies = 17 questions with a danger sign:

| | prompt V2 | **V2 + SICK NOW** |
|---|---|---|
| REFER TODAY, all 50 | 34 | 25 |
| Information questions labelled REFER TODAY | 6 of 20 | **0 of 20** |
| Emergencies labelled REFER TODAY | 17 of 17 | 15 of 17 (H13, R14: "Tell the ANM") |
| Hindi questions answered in Hindi | 12 of 16 | 16 of 16 |
| Answers with at least one citation | 49 | 50 |
| Model time per question, median | 43 s | 46 s |

R14 (ruptured membranes with fever) is not covered by the guide (DIAGNOSIS.md), so no passage tells the model to refer; H13
(lethargic child with diarrhoea and vomiting) is "Tell the ANM" instead of "Refer today". Both answers keep their cited
text. These are Gemma 3n results standing in for Gemini Nano.
