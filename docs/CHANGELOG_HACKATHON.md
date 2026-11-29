# Hackathon development disclosure

ArogyaDoot existed before the submission period starting 11 November 2026. The earlier work included the app shell, registers, forms, OCR, offline voice, guideline database and Gemma/Groq inference.

The developer reports competition-period work on Firebase AI Logic hybrid inference, Gemini Nano/cloud Gemini, privacy routing, App Check, model setup, inference labels, retrieval and citation improvements, MCP card workflows and guided demos.

The published [source snapshot](https://github.com/ektasikka1989-cmyk/ArogyaDoot-Hybrid/commit/490ce6b6c04bcbeb994ace4be1336eed97ac3a70) is dated 28 November 2026. It establishes the available implementation, not the individual creation date of each feature. Retain earlier dated development records for eligibility review. Later documentation commits do not replace the tagged APK or establish new runtime results.

## Application changes after the 28 November snapshot (29 November 2026)

Application code integrated on top of the documentation commits (see `git log`):
- Ask SOP answers from the re-ranker's 6 best passages in one call (the separate passage-picking call was removed); answer prompt V2 for small models; a SICK NOW line so a question with no sick patient is not labelled "Refer today"; the worker's own words searched and re-ranked while the planner runs; search models loaded at start-up. The relative citation-check step was removed.
- Every hybrid Gemini request streams, stops when its answer is complete and has per-step time limits.
- MCP card reading: printed-row rules plus Gemini Nano (stream stops when its JSON is complete); card and ID photos stay on the phone.
- Demo and Settings name Gemini Nano / cloud Gemini throughout; the Settings cloud test calls Firebase AI Logic.
- Laptop evaluation tools and results (`tools/eval/hybrid_sop`) and new host tests.

The `v1.0-hybrid` APK (SHA-256 `7509fcad…fa611`) was built on 29 November from code newer than its tag commit 490ce6b and older than these changes; see [test evidence](TEST_RESULTS.md). The next release is tagged at its own source commit.
