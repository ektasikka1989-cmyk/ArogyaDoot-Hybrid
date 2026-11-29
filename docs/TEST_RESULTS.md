# Test evidence and release acceptance

Status: measured results only. Every row says what was run, where, and on which code. Rows marked **Pending** have not
been run yet; they are filled in only from an actual run. Retrieval coverage, generated-answer quality and clinical
safety are reported separately and must not be read as one another.

## 1. Measured (29 November 2026)

| Area | What was run | Result | Where / evidence |
|---|---|---|---|
| Host tests (pure Kotlin, no phone) | All 66 suites in `tools/host-tests/run.sh`, on the current source and on the source from before the 29 Nov changes | No new failure. FormSpecs 64/65, GoldMatch 1 failure and TableOcr 72/76 fail identically on both: a missing asset in the test folder and checks that still expect the earlier Groq-era wording. New suites: StreamStopTest 22/22, SopPrefetchTest 24/24, SopProblemTest 48/48, CardSalvageTest 8/8, AskSopV3Test 84/84, HybridPolicyTest 13/13, SopHybridTest 9/9, DemoTourTest 70/70 | Laptop JVM; [host tests](../tools/host-tests/README.md) |
| Retrieval coverage | 133 questions (`tools/question_eval`), the app's E5 + BM25 lanes and re-ranker | Expected topics in the 6-passage shortlist: 131/133 after E5 + BM25 fusion (129/133 before) | Laptop, app assets; [method](../tools/eval/ask_sop_audit/README.md) |
| Ask SOP end to end (generated answers) | 50 new questions (18 English, 16 Hindi, 16 Hinglish; 26 one problem, 24 two or three) through the app's own `SopOnDeviceRag` code, search and re-ranker; **Gemma 3n E2B int4 on a laptop CPU standing in for Gemini Nano**, same 4,000-token request limit | One answer from the 6 best pages, prompt V2: 46/50 correct or partly right, 29 fully correct, 3 wrong, 1 no answer (each answer graded by hand against the pages it was given). Hindi questions answered in Hindi: 12 of 15 graded (V2) | [evaluation](../tools/eval/hybrid_sop/e2e/README.md), [stage diagnosis](../tools/eval/hybrid_sop/e2e/DIAGNOSIS.md) |
| Action label ("Refer today") | Same 50 questions, prompt V2 vs V2 + SICK NOW check | "Refer today" on information questions: 6/20 → 0/20. On emergencies: 17/17 → 15/17 (H13 and R14 show "Tell the ANM"; R14 is not covered by the guide). Hindi questions answered in Devanagari (automatic count over the 16 Hindi questions): 12/16 → 16/16; answers with at least one citation 50/50; median model time 43 s → 46 s (laptop) | `results_v2.jsonl`, `results_sick_check.jsonl` |
| Search during planning | Fake planner / search / re-ranker (host test) | Identical answer, cards and pool with the feature on and off; no re-ranker pair read twice | `SopPrefetchTest` |
| Published APK `v1.0-hybrid` | Downloaded from the release and inspected | `ArogyaDoot-Hybrid-v1.0.apk`, 663,757,423 bytes, SHA-256 `7509fcad9b4407d0ff8921298a6d16812e077b70fa5f102be3d948dc2ecfa611`. Its code contains the 29 Nov demo audit and build fix but not the later changes (card time limit, request time limits, search during planning, SICK NOW). The tag `v1.0-hybrid` points to the earlier source commit 490ce6b, so tag and APK do not match; the next release is tagged at its own source commit | APK contents and strings |
| Secrets | Repository tree and full history (all branches): API-key, token and private-key patterns; key, keystore and `local.properties` files. Published APK: same patterns | None in the repository. The APK contains the Firebase Android API key and app ID (needed by the Firebase client; not a secret by design, to be restricted to the app's package and signing certificate). No Groq, OpenAI, GitHub or other keys | `git grep`, `git log -p`, `strings` on the dex files |

## 2. Pending (phone)

Fill each row from an actual run: date, APK SHA-256, source commit, phone, Android and AICore versions, Nano model and
status, network state, the model label shown, latency, expected and observed result, failures.

| Test | Result |
|---|---|
| Fresh installation of the release APK | Pending |
| Gemini Nano offline answer (airplane mode), with label and latency | Pending |
| Firebase cloud answer (Cloud first), with label and latency | Pending |
| Automatic hybrid fallback (Cloud first, then no internet) | Pending |
| Phone without Gemini Nano (cloud only; offline message) | Pending |
| Ask SOP answer quality and citations on Gemini Nano and cloud Gemini | Pending |
| MCP card digitization (time, fields, register update) | Pending |
| Register updates and persistence after restart | Pending |
| Today's Practice | Pending |
| Offline voice (Whisper speech to text; read aloud) | Pending |
| Guided demonstration end to end | Pending |
| Privacy routing (card/ID photos stay local; cloud text scrubbed) | Pending |
| Crashes and performance | Pending |
| Clinical validation | Pending (antenatal danger-sign rules await clinical review) |

[Host test instructions](../tools/host-tests/README.md)  |  [Retrieval methodology](../tools/eval/ask_sop_audit/README.md)  |  [Ask SOP evaluation](../tools/eval/hybrid_sop/e2e/README.md)
