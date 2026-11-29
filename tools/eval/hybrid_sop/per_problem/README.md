# Ask SOP: one problem at a time (29 Nov 2026)

> **Update, same day:** the 50-question end-to-end test (`../e2e/README.md`, Gemma 3n standing in for Nano) found
> this mode answered fewer questions correctly (38%) than one answer from all 6 shortlisted pages (62%). It is now
> **off by default**; "all 6 pages" is the default. The page-coverage measurement below is still valid. It shows the
> pages reach the model, but a small model writes better from all of them in one answer.

## What changed in the app
A question with 2–3 problems ("fever, vomiting and not drinking milk") used to get ONE answer from 3 passages
(re-ranker shortlist of 6, model picks 3), so about one guideline page per problem had to fit inside Gemini Nano's
4000-token request. Now each problem is answered in its own call from the shortlist passages the existing
round-robin chose **for that problem**, and the app joins the sections under numbered headings with the citation
numbers renumbered. Search, BM25 + E5 lanes, re-ranker scoring, the shortlist of 6, the answer prompt (plus one line
naming the part to answer) and the 4500-token answer maximum are unchanged. Single-problem questions are unchanged.

Code: `SopProblemAnswers.kt` (pure, host-tested), branch in `SopOnDeviceRag.kt`, progress card in
`ArogyaSopAnswerUi.kt` (`SopLive`), working notebook `SopWorkStore.kt` (files/sop_work/*.json on the phone),
switch `ArogyaFlags.sopPerProblem` (Advanced (testing) chip "Ask SOP: one problem at a time"; eval extra
`arogya_per_problem`). Host test: `tools/host-tests/SopProblemTest.kt` (38 checks).

Offline the problems are answered one after another, and each finished problem appears on the progress card right away.
Online (Cloud first) they are answered at the same time. If the 180-second limit is reached, the problems already
answered are kept and the unfinished one is named ("Not answered in time: …").

## Measured before building (laptop, the app's own models)
`strat.py` reproduces the phone's search with the app's assets: E5 (`semantic/model.onnx`), BM25, RRF lanes of 10, and the
re-ranker (`reranker/model.onnx`, mean of question and concern logits, round-robin, shortlist 6). Questions:
the 133 questions in tools/question_eval plus the 35 in-scope hybrid test questions (`question_set_36_hybrid.tsv`,
planner-style concerns written by hand, expected-topic patterns are test-side only).

Share of questions where **every expected topic** is in the passages the model reads (strict = also about the right patient):

| | multi-problem (n=60) | single (n=108) |
|---|---|---|
| Today, if the pick keeps the re-ranker order (top 3) | 0.933 | 0.944 |
| Today with a perfect pick (best 3 of 6) | 1.000 | 0.981 |
| One problem at a time (each problem's own shortlist passages) | **1.000** | unchanged |

On the 19 multi-problem hybrid test questions alone: top 3 = 0.842 → one problem at a time = 1.000.

Reading the 36 shortlists by hand (`shortlists_36.txt`) showed the same thing. In questions 2, 8, 9, 13, 14 and 16
the first three passages miss a problem, but the right page for it is 4th to 6th and labelled for that problem. For example,
in Q8 (fever + vomiting + not drinking), the "vomits everything" danger-sign page (SAANS p14) and the "not able to drink"
page (Module 7 p22) are 5th and 6th. Q10 still has a problem with no passage of its own (swelling of feet). As before,
it is named as not found for that problem.

Prompt size per problem call (SopRagTokens estimate): median 1,454 tokens, max 2,235 of Nano's 4,000 (today's single
call: max 1,583), so each problem still gets at least 1,765 tokens for its answer.

## Not measured here (needs the phone)
* Gemini Nano's writing quality per section. The phone run must show it.
* Time: offline, each problem adds about 30–40 s of Nano time, minus the pick call (~24 s) that is no longer made for
  multi-problem questions.
* The planner's real concerns (written by Nano). This test used hand-written planner-style concerns.

## How to compare on the phone
    powershell -ExecutionPolicy Bypass -File tools\eval\hybrid_sop\run_eval.ps1 -Mode offline
    powershell -ExecutionPolicy Bypass -File tools\eval\hybrid_sop\run_eval.ps1 -Mode offline -NoBuild -OneAnswer
Results: `results/offline_perproblem_*.jsonl` (with a `problems` array per question) and `results/offline_oneanswer_*.jsonl`.

## Re-run the laptop measurement
Python 3.10+, numpy, onnxruntime, tokenizers. From this folder:

    python emb.py run          (repeat until it prints n / n)
    python pools.py s
    python bgall.py pools_s.json B
    python strat.py            (python dump.py > shortlists_36.txt for the shortlists)
