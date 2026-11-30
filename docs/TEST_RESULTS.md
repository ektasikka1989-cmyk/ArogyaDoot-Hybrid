# Test evidence and release acceptance

Status: measured results only. Every row says what was run, where, and on which code. Rows marked **Pending** have not
been run yet; they are filled in only from an actual run. Retrieval coverage, generated-answer quality and clinical
safety are reported separately and must not be read as one another.

## Highlights: successful demonstrations on a physical Android phone

The V4b candidate demonstrated both Gemini Nano and Firebase Cloud inference, local MCP extraction, offline Whisper decoding, quota detection with subsequent local routing, and citation support checking. These are observed individual runs, not clinical validation or a comprehensive acceptance test.

| Demonstration | Observed result |
|---|---|
| Local MCP AI extraction | Completed in 26.32 s; total card processing 42.97 s |
| Local Ask SOP | Successful run completed in 99.80 s |
| Firebase Cloud voice form filling | Completed in 41.20 s |
| Whisper initialization and decode | Approximately 3.51 s |
| Citation tokenization | 1.22 s in the recorded 29-pair call |
| Reranker parity check | 8/8 |
| Citation support | 24 statements checked; one withheld |
| Free-tier quota handling | Quota detection and subsequent local routing observed |

Detailed historical results, unsuccessful attempts and pending checks remain below for transparent evaluation. No raw patient-bearing logs are published.



## 1. Measured (laptop, 29–30 November 2026)

| Area | What was run | Result | Where / evidence |
|---|---|---|---|
| Host tests (pure Kotlin, no phone) | All 93 suites of `tools/host-tests/run.ps1` (the Linux `run.sh` now runs the same list) on the release source | 93 of 93 suites pass, 2,170 checks, 0 failures (SpelledCountTest added on 30 Nov, and the 20 suites that read forms re-run after that change); 1 check skipped (AuTest reads phone answers that are not in the repository). Corrected on 30 Nov before this run: two outdated tests (TableOcrTest expected the Groq-era wording, FormSpecsTest did not know the linked HBYC rows), two sources missing from the runner lists (AqTest and AwTest did not compile), `run.sh` 26 suites behind `run.ps1`. Before these corrections the earlier run showed 6 failing checks (TableOcr 4, FormSpecs 1, GoldMatch 1 from a test asset missing in that test folder) and 2 suites that did not compile | Laptop JVM; [host tests](../tools/host-tests/README.md) |
| Retrieval coverage | 133 questions (`tools/question_eval`), the app's E5 + BM25 lanes and re-ranker | Expected topics in the 6-passage shortlist: 131/133 after E5 + BM25 fusion (129/133 before). Retrieval only, not answer accuracy | Laptop, app assets; [method](../tools/eval/ask_sop_audit/README.md) |
| Ask SOP answers, released configuration | 50 new questions (18 English, 16 Hindi, 16 Hinglish; 26 one problem, 24 two or three) through the app's own `SopOnDeviceRag` code, search and re-ranker; **Gemma 3n E2B int4 on a laptop CPU standing in for Gemini Nano** (not Nano, not Firebase cloud), same 4,000-token request limit; graded by hand with written criteria against the passages each answer was given (one grader, not a clinician) | Fully correct 19, partly correct 19, incorrect 8, potentially unsafe 3 (N11, N15, R14), no answer 1 (passages only). Hindi questions answered in Devanagari 14/16. Median model time 48 s per question (laptop CPU, not a phone figure) | [evaluation and criteria](../tools/eval/hybrid_sop/e2e/README.md#released-configuration-answer-quality-30-nov-2026), `results_final.jsonl`, `grades_final.tsv` |
| Action label ("Refer today") | Same 50 questions: 17 emergencies, 20 information questions | Released configuration (SICK NOW off): emergencies 17/17, information questions 6/20. With the SICK NOW check on: 15/17 and 0/20; the SICK NOW rule itself changed no label (the shift came from the prompt wording), so it is off by default | `results_final.jsonl`, `results_sick_check.jsonl` |
| Citation support | 210 cited points of the released configuration scored with the app's re-ranker; 50 drawn at random checked by hand against the cited passage | Supported 26/50, partly 6/50, not supported 18/50. Passage [2] (the example number in the prompt) gets 106 of 214 citations but is the best match for 53 of 210 points | [citations](../tools/eval/hybrid_sop/e2e/README.md#citations), `citation_sample.tsv` |
| Search during planning | Fake planner / search / re-ranker (host test) | Identical answer, cards and pool with the feature on and off; no re-ranker pair read twice | `SopPrefetchTest` |
| Published APK `v1.0-hybrid` | Downloaded from the release and inspected | `ArogyaDoot-Hybrid-v1.0.apk`, 663,757,423 bytes, SHA-256 `7509fcad9b4407d0ff8921298a6d16812e077b70fa5f102be3d948dc2ecfa611`. Built from code newer than its tag commit 490ce6b and older than the 29 Nov changes; tag and APK do not match. `v1.1-hybrid` is built from a clean worktree at its own tagged commit | APK contents and strings |
| Bundled assets | APK contents compared with upstream files | English voice = Piper `en_US-lessac-medium` (byte-identical to sherpa-onnx `vits-piper-en_US-lessac-medium`); espeak-ng code is compiled into the sherpa-onnx libraries and its data is bundled. Licensing open items in [notices](../THIRD_PARTY_NOTICES.md) | SHA-256, `strings` |
| Secrets | Repository tree and full history (all branches): API-key, token and private-key patterns; key, keystore and `local.properties` files. Published APK: same patterns | None in the repository. The APK contains the Firebase Android API key and app ID (needed by the Firebase client; not a secret by design, to be restricted to the app's package and signing certificate). No Groq, OpenAI, GitHub or other keys | `git grep`, `git log -p`, `strings` on the dex files |

## 2. Earlier phone acceptance checklist (not all items completed in V4b)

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

## 3. V4b physical-phone observations (30 November 2026)

Debug APK SHA-256: `7b1b78c6aeefeb12ad16194c883570f689cad0644b80d79a39e76ebcb11ca6eb`.
Single observed runs, not controlled averages or clinical validation. Raw phone logs are not distributed for privacy.

| Measurement | V3 | V4b |
|---|---:|---:|
| MCP Nano extraction | 93.84 s | 26.32 s |
| MCP total | - | 42.97 s |
| Citation tokenization | 36.21 s | 1.22 s |
| Successful local Ask SOP | 147.65 s | 99.80 s |
| Whisper initialization and decode | approx. 5 s | approx. 3.51 s |
| Cloud voice form filling | - | 41.20 s |

Cloud quota detection and subsequent local routing were observed. One Ask SOP attempt reached its 180 s deadline after a 120 s cloud planning timeout. Reranker parity check: 8/8. Citation verification checked 24 statements and withheld one. MCP extracted 7 fields; voice form populated 11/23 fields. Field accuracy, clinical quality, quota banner/restart behavior, fresh-install acceptance, full offline airplane-mode acceptance and a full post-patch host-suite rerun remain unverified. Previous laptop results above are historical, not final Nano accuracy measurements.