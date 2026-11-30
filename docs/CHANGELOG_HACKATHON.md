# Hackathon development disclosure

ArogyaDoot existed before the submission period starting 11 November 2026. The earlier work included the app shell, registers, forms, OCR, offline voice, guideline database and Gemma/Groq inference.

The developer reports competition-period work on Firebase AI Logic hybrid inference, Gemini Nano/cloud Gemini, privacy routing, App Check, model setup, inference labels, retrieval and citation improvements, MCP card workflows and guided demos.

The published [source snapshot](https://github.com/ektasikka1989-cmyk/ArogyaDoot-Hybrid/commit/490ce6b6c04bcbeb994ace4be1336eed97ac3a70) is dated 28 November 2026. It establishes the available implementation, not the individual creation date of each feature. Retain earlier dated development records for eligibility review. Later documentation commits do not replace the tagged APK or establish new runtime results.

## Application changes after the 28 November snapshot (29 November 2026)

Application code integrated on top of the documentation commits (see `git log`):
- Ask SOP answers from the re-ranker's 6 best passages in one call (the separate passage-picking call was removed); answer prompt V2 for small models; a SICK NOW line meant to stop "Refer today" on questions with no sick patient (switched off by default on 30 Nov, see below); the worker's own words searched and re-ranked while the planner runs; search models loaded at start-up. The relative citation-check step (`SopRagCiteCheck`) had been removed on 28 Nov, when the owner asked for the Ask SOP engine and answer prompt to be identical to the main ArogyaDoot app, which has no such step.
- Every hybrid Gemini request streams, stops when its answer is complete and has per-step time limits.
- MCP card reading: printed-row rules plus Gemini Nano (stream stops when its JSON is complete); card and ID photos stay on the phone.
- Demo and Settings name Gemini Nano / cloud Gemini throughout; the Settings cloud test calls Firebase AI Logic.
- Laptop evaluation tools and results (`tools/eval/hybrid_sop`) and new host tests.

The `v1.0-hybrid` APK (SHA-256 `7509fcad…fa611`) was built on 29 November from code newer than its tag commit 490ce6b and older than these changes; see [test evidence](TEST_RESULTS.md). The next release is tagged at its own source commit.

## Pre-release acceptance review (30 November 2026)

- The SICK NOW check is **off by default** (switch kept in Advanced). Re-measured on the same 50 questions: with it, 2 of 17 emergencies lost "Refer today" (H13, R14), and the rule itself never changed a label (no answer had SICK NOW: NO with "Refer today"); the drop on information questions came from the changed prompt wording, not from the rule. With it off, the app uses the prompt that labelled all 17 emergencies "Refer today" (and 6 of 20 information questions).
- Answers in the released configuration graded with written criteria; citations checked statement by statement on a random sample ([evaluation](../tools/eval/hybrid_sop/e2e/README.md)).
- Host tests: two outdated tests updated to the current app (Hybrid wording, linked HBYC rows); the Linux runner `run.sh` brought back in line with `run.ps1` (it had fallen behind by 14 sources and 26 suites).
- English voice identified (Piper `en_US-lessac-medium`); its training-data licence, the GPL espeak-ng code compiled into the sherpa-onnx libraries and the government-document permissions are recorded as unresolved in the [notices](../THIRD_PARTY_NOTICES.md).
- Release process: the APK is built from a clean worktree at the tagged commit, hashed twice and recorded with its signing certificate before anything is pushed.
- Voice form (phone test): counts that speech-to-text writes as words ("four full meals", "three pads") now fill their rows; before, the fixed rules and the check on the AI's numbers read digits only, so these rows stayed empty even when Gemini Nano had them right (`SpelledCountTest`).

## V4b final candidate (30 November 2026)

- Reduced repeated tokenizer work with a prefix index and Viterbi backpointers; batched citation support and retained citation safeguards.
- Removed speculative voice decoding and automatic startup AI self-tests; retained progress UI and retrieval prefetch.
- Serialized local inference, separated explicit Cloud and device requests, and added persistent free-quota pause with retry UI.
- Shortened MCP extraction instructions and stopped local streaming on completed structured output.
- Release candidate uses the already tested debug APK without rebuilding. Public application source is transferred onto the cleaned public history; private development history is not merged. See test evidence for measured improvements and failures.