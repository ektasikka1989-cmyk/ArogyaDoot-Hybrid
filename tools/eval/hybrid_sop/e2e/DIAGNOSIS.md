# Where Ask SOP goes wrong: stage-by-stage diagnosis (29 Nov 2026)

Run: 50 questions, the app's own code with "all 6 pages" (`results_50.jsonl`, mode all6), Gemma 3n E2B standing in for
Gemini Nano. For each of the 19 answers that were not fully correct, the passage in the guide that answers the question
was found by hand. Then each step was checked: is the passage in the guide? Did a search lane find it? Did the re-ranker keep it
in the 6? Did the model use it? (`lanes.py`, `kbfind.py` in this folder.)

| Stage where it went wrong | Count | Questions | Evidence |
|---|---|---|---|
| **Model writing the answer** | **12** | N02, N06, N11, H02, H07, H13, H14, H15, H16, R06, R07, R15 | The right passage was among the 6 given to the model. Examples: H16, AMB p27 says "Adolescent weekly blue tablet", and the model wrote "daily for 3 months"; N06, Induction p60 says "cough for two weeks or more is a suspect for TB … referred", and the model gave a generic cough checklist; H13 and R15, the danger-sign pages (SSL M7 p23, SAANS p14) were given and the model wrote nothing it could cite. |
| **Knowledge base: content missing** | 3 | N10 MUAC, R14 waters broken + fever, R13 fever + rash + red eyes | Only 2 passing mentions of MUAC in the guide, no procedure. Nothing on leaking or ruptured membranes with fever. Measles appears only as a surveillance case definition (Immunization Handbook p167). |
| **Knowledge base: passage mixes topics** | 1 | R10 newborn cold + not feeding | The newborn danger-sign list (Part B p55, chunk 55:80) starts with breast refusal and crying, under the carried-over heading "Key Messages". No lane finds it for "newborn cold, not feeding". |
| **Planner rewrite + own-words rule** | 2 | N04 IFA in pregnancy, N17 TB | The planner dropped the key detail ("pregnant"; "3 weeks"). The right passage is in the worker's-own-words lane (rank 7; ranks 5 and 8), but that lane is searched only when a concern's best E5 score is below 0.86, and these were 0.896 / 0.893. |
| **Search** | 1 | N18 pregnant, fever with chills | The malaria pages (Induction p64, SSL M7 p62) are not in any lane. They don't mention pregnancy. |
| **Re-ranker** | **0** | | Whenever the right passage reached the re-ranker, it was kept in the 6. |

**Search + re-ranking put a correct passage in front of the model for 43 of 50 questions (86%).** About 4 of 50
(8%) cannot be answered from this guide. The largest loss is the small model writing the answer, and it is fragile:
in the test below, a slightly different set of 6 pages flipped 13 answers, some better and some worse.

## Tried: always search the worker's own words (`alwaysOwnWords`)
50 questions again with the own-words lane always added (`results_all6q.jsonl`). It fixed N04, N17, N06, N02, H07, H16
and R15, but broke N01, N16, H04, H09, H11, R09, R07 and R10 (often a Hindi page displaced an English one for Hindi/Hinglish
questions). Correct answers went from 31 to 32 of 50, which is within the noise. On the 168-question retrieval set with hand-written concerns it was
slightly worse (single-problem: 98.1% → 96.3%). **Not adopted**; the switch stays off (default false).

## Knowledge-base gaps for whoever maintains the guide
* MUAC measurement for SAM (procedure, red/yellow/green cut-offs, what the ASHA does).
* Premature/prolonged rupture of membranes and fever in late pregnancy (refer urgently).
* Measles/rash with fever in a child: what the ASHA does (only a surveillance definition exists).
* Passages that mix topics: the newborn danger-sign list (Part B p55) should be its own passage. 2,580 of 3,804 passages
  carry a heading from an earlier page (see the heading analysis).
