# ArogyaDoot Hybrid

**Healthcare guidance should not disappear when internet connectivity does.**

An offline-first AI co-worker for India's Accredited Social Health Activists (ASHAs), combining Gemini Nano on supported Android devices with cloud Gemini through Firebase AI Logic. ArogyaDoot supports guideline-grounded assistance, record digitization, visit documentation and continuous learning.

Built for **#BuildHybridAI 2026** | Android  |  Kotlin  |  Firebase AI Logic  |  Gemini Nano  |  MIT (original code)

**[Download the v1.2-hybrid test APK](https://github.com/ektasikka1989-cmyk/ArogyaDoot-Hybrid/releases/download/v1.2-hybrid/ArogyaDoot-Hybrid-v1.2-debug.apk)** ([release page and SHA-256](https://github.com/ektasikka1989-cmyk/ArogyaDoot-Hybrid/releases/tag/v1.2-hybrid))  |  [All releases](https://github.com/ektasikka1989-cmyk/ArogyaDoot-Hybrid/releases)  |  [Judge quick start](docs/JUDGES_GUIDE.md)  |  [Test evidence](docs/TEST_RESULTS.md)  |  [Privacy](docs/PRIVACY.md)

The APK is a **debug-signed test build** (Android debug certificate, not Play-signed; Android may warn before installing it), built and tested in the development worktree before the public source transfer; the public tag records the transferred application source, not a fresh build; its size and SHA-256 are in the `.sha256` and `BUILD_INFO.txt` files attached to the release. Earlier releases stay available for traceability. Android 8+ arm64 installation compatibility does not imply Gemini Nano support. Nano requires a compatible AICore device and initial provisioning. Use synthetic records for evaluation.

## What we achieved during BuildHybridAI 2026

ArogyaDoot's competition-period work integrates Gemini Nano and Firebase AI Logic into an existing ASHA application, with explicit local/cloud routing, privacy-aware processing, quota-aware fallback, statement-level citation support checks, optimized MCP extraction, and responsive voice and AI workflows.

**Measured improvements on a physical phone (V3 to V4b):**

| Workflow | V3 | V4b | Reduction |
|---|---:|---:|---:|
| MCP AI extraction | 93.84 s | 26.32 s | 72% |
| Citation tokenization | 36.21 s | 1.22 s | 97% |
| Successful local Ask SOP | 147.65 s | 99.80 s | 32% |

These individual runs demonstrate substantial improvements, not controlled benchmark averages. Both Nano and Firebase Cloud inference were observed. Detailed methodology, remaining acceptance checks and historical results are in [test evidence](docs/TEST_RESULTS.md).

## The problem and why hybrid AI matters

ASHAs manage paper records, visits and extensive official guidelines, often with unreliable connectivity. Cloud-only assistance depends on connectivity and introduces privacy concerns. Local-only inference can face device availability and context limitations. ArogyaDoot combines local retrieval, privacy-aware routing and permitted cloud assistance.

## Features in the tagged test build

- Ask SOP: English, Hindi and Roman Hindi questions; local search of 68 official guideline documents (5,389 indexed passages in the bundled `ASHA_Health_Guide_v2.db`); one answer from the re-ranker's 6 best passages with document/page citations, a coloured action line (Refer today / Tell the ANM / Care at home / Information), clarification and insufficient-evidence handling.
- MCP card digitization: local ML Kit OCR (Latin + Devanagari); dated vaccines matched to the card's printed rows by fixed rules, then Gemini Nano (on the phone only) adds names, birth date and weights; every value must appear in the card's text and is confirmed before register updates.
- Registers, ANC/HBNC/HBYC visit forms, ASHA diary, dashboard and due visits.
- Today's Practice: micro-learning with feedback, explanations and guideline citations.
- Drug-kit inventory and guided demonstration.
- Offline speech recognition: whisper.cpp with the multilingual Whisper base model (ggml, f16). Read-aloud: English and Hindi with the phone's own Android text-to-speech engine (offline when an offline voice for that language is installed on the phone; no voice is bundled).

## Hybrid architecture

```mermaid
flowchart TD
  U[ASHA input] --> R[Local guideline retrieval: E5 + BM25 + reranking]
  R --> P[Privacy-aware routing policy]
  P -->|Sensitive or local only| N[Gemini Nano via AICore]
  P -->|Eligible general or masked input| H[Explicit Firebase AI Logic routing]
  H --> N
  H --> C[Cloud Gemini]
  N --> A[Cited response; an answer citing none of its passages is withheld]
  C --> A
  A --> S[Source passages and optional offline voice]
```

| Inference mode | Intended use |
|---|---|
| ONLY_ON_DEVICE | Patient card images, reviewed attachments and sensitive local processing |
| ONLY_IN_CLOUD | Eligible explicitly cloud-routed requests, including best-effort masked copies where required |
| Local first | Explicit device-only attempt followed by eligible cloud-only fallback |
| Cloud first | Explicit cloud-only attempt followed by device-only fallback |

When full and masked prompts differ, the policy uses separate local-only and cloud-only requests rather than allowing an unmasked prompt to fall back automatically. Masking is not guaranteed anonymization. See [privacy limitations](docs/PRIVACY.md).

Local Gemini responses stream and can stop when complete; explicit Cloud requests use direct non-streaming Firebase AI Logic generation. Free-tier quota errors pause Cloud attempts and trigger eligible Nano fallback; a manual Retry Cloud control clears the pause. See the test evidence for observed timings.

## Implementation references

Files in the current source:

| File | Role |
|---|---|
| [ArogyaFirebaseHybrid.kt](app/src/main/java/com/example/arfas/ArogyaFirebaseHybrid.kt) | Firebase AI Logic GenerativeModel, OnDeviceConfig, streaming, inference source, status/download and retries |
| [ArogyaHybridPolicy.kt](app/src/main/java/com/example/arfas/ArogyaHybridPolicy.kt) | Routing policy |
| [ArogyaVisitAi.kt](app/src/main/java/com/example/arfas/ArogyaVisitAi.kt) | Ask SOP and visit AI workflows |
| [ArogyaSetupUi.kt](app/src/main/java/com/example/arfas/ArogyaSetupUi.kt) | Model setup and tests |
| [ArogyaLocalVision.kt](app/src/main/java/com/example/arfas/ArogyaLocalVision.kt) | On-device photo processing |
| [ArogyaPhotoVision.kt](app/src/main/java/com/example/arfas/ArogyaPhotoVision.kt) | Eligible medicine-label cloud processing |
| [ArogyaOnlinePolicy.kt](app/src/main/java/com/example/arfas/ArogyaOnlinePolicy.kt) | Identifier masking |
| [SopOnDeviceRag.kt](app/src/main/java/com/example/arfas/SopOnDeviceRag.kt) | Ask SOP pipeline: planner, E5 + BM25 lanes, re-ranker shortlist, answer, decision |
| [SopRagAnswer.kt](app/src/main/java/com/example/arfas/SopRagAnswer.kt) | Answer prompts (V2 for small models; optional SICK NOW line, off by default) and action-label parsing |
| [SopRagDecision.kt](app/src/main/java/com/example/arfas/SopRagDecision.kt) | Answer decision: an answer that cites none of its passages is not shown |
| [ArogyaStreamStop.kt](app/src/main/java/com/example/arfas/ArogyaStreamStop.kt) | When a streamed reply is complete; what a reply cut by a time limit keeps |
| [GroqChatProvider.kt](app/src/main/java/com/example/arfas/GroqChatProvider.kt) | Retained legacy provider with competition-mode Firebase adapter |

Configuration (app/build.gradle.kts): Firebase AI Logic `firebase-ai` 18.2.0, `firebase-ai-ondevice` 16.0.0-beta08, App Check debug provider 20.1.0; Gemini Nano 4 Full Preview when the phone has it, otherwise the stable Nano (the app checks whether Preview Fast is available and logs it, but no request uses it); configurable cloud model (source default `gemini-3.5-flash`; tested configuration reported `gemini-3.6-flash`). Search and re-ranking: ONNX Runtime 1.27.0 with int8 (dynamically quantized) multilingual-e5-small and mmarco-mMiniLMv2-L12-H384-v1. The competition flag (`ArogyaFlags.googleHybrid`) defaults to enabled. Legacy Gemma/Groq/Meta code and native libraries (LiteRT-LM, llama.cpp/ggml, ARCore/Filament) remain in the source and the APK but are not called for AI answers while the flag is on (this build hides the Gemma model installer); exhaustive runtime egress verification is pending.

## Knowledge base and evidence

The app bundles indexed guideline passages and performs local semantic and lexical retrieval with cross-encoder reranking. While the planner call runs, the worker's own words are already searched and re-ranked (same results, less waiting). Original source PDFs may require initial download; cached PDFs can be opened offline. Answers must cite supplied passages. A statement-level cross-encoder support check also flags or withholds weakly supported content; this is not a guarantee of factual or clinical correctness. Measured on 50 randomly drawn cited statements (laptop, Gemma standing in for Nano): 26 supported by the cited passage, 6 partly, 18 not ([evaluation](tools/eval/hybrid_sop/e2e/README.md#citations)). This is not clinical validation.

Measured, laptop only (details in [test evidence](docs/TEST_RESULTS.md)):
- Retrieval: expected topics in the 6-passage shortlist for 131 of 133 questions after E5 + BM25 fusion (129 before). This is retrieval coverage, not answer accuracy ([method](tools/eval/ask_sop_audit/README.md)).
- Answers: 50 new questions (English, Hindi, Hinglish; one and several problems) through the app's own Ask SOP code with **Gemma 3n E2B standing in for Gemini Nano** (Nano runs only on a phone), released configuration, graded by hand against the passages each answer was given: 19 fully correct, 19 partly correct, 8 incorrect, 3 potentially unsafe, 1 no answer. Action line: "Refer today" on 17 of 17 emergencies and on 6 of 20 information questions ([evaluation](tools/eval/hybrid_sop/e2e/README.md)).
- V4b physical-phone runs demonstrated Gemini Nano and Firebase Cloud inference: MCP AI extraction 26.32 s (72% lower than V3), citation tokenization 1.22 s (97% lower), successful local Ask SOP 99.80 s (32% lower), and successful Cloud form filling 41.20 s. These are individual observed runs; see [test evidence](docs/TEST_RESULTS.md) for the full results.

## Install and evaluate

See [judge quick start](docs/JUDGES_GUIDE.md). Install the test APK, complete Setup, provision Nano on a supported device, and test local inference in airplane mode. Reconnect and test cloud-first, then disconnect and check fallback behavior. Observe actual model labels. Cloud access depends on connectivity, Firebase configuration, quota and service availability.

## Build from source

For the tagged source: Android Studio, JDK 21 Gradle daemon toolchain, Android SDK 36 minor API level 1, NDK 27.0.12077973, arm64 Android device. See [device support](https://developers.google.com/ml-kit/genai) and [Nano preview setup](https://developers.google.com/ml-kit/genai/aicore-dev-preview).

1. Download model assets (~507 MB compressed): Windows `powershell -ExecutionPolicy Bypass -File tools\fetch_models.ps1` or Linux `bash tools/fetch_models.sh`. The scripts validate the expected SHA-256 digest.
2. Create a Firebase project and register Android application `com.arogyadoot.hybrid`. Enable Firebase AI Logic (Gemini Developer API) and configure App Check following current Firebase documentation. Set these values in untracked `local.properties`:

   ```properties
   firebase.apiKey=YOUR_PROJECT_API_KEY
   firebase.appId=YOUR_FIREBASE_APP_ID
   firebase.projectId=YOUR_PROJECT_ID
   gemini.cloudModel=gemini-3.5-flash
   ```

3. Windows: `gradlew.bat assembleDebug`; then `adb install -r app\build\outputs\apk\debug\app-debug.apk`. On Linux use `./gradlew assembleDebug`.
4. For a local debug build, register the generated App Check debug token in your own Firebase project; never publish the token. Debug App Check and monitoring are development/evaluation settings, not production security. Actual public judge access and console enforcement must be verified separately.
5. Provision Nano using AICore Setup on a supported phone. Use Setup to check availability and test on-device/cloud inference.
6. See [host tests](tools/host-tests/README.md) (pure Kotlin, no phone). They check app logic only, not on-device or cloud runtime behaviour.

## What was built for the competition

ArogyaDoot predates the hackathon. Earlier work included the app shell, registers, forms, OCR, offline voice, guideline database and Gemma/Groq inference. Reported competition-period work includes Firebase hybrid inference migration, privacy routing, model setup and source labels, retrieval/citation improvements, MCP workflows and guided demos. See [development disclosure](docs/CHANGELOG_HACKATHON.md).

## Responsible use and limitations

This is a research prototype, not a clinically validated decision authority. Verify source passages and seek appropriate professional care. Fixed-rule newborn and post-delivery alerts are implemented; [antenatal fixed rules](docs/clinical_review/antenatal_danger_signs_DRAFT.md) remain pending clinical review in this snapshot. Sensitive text masking is best effort; use synthetic records. Nano requires compatible hardware and initial provisioning; offline responses may be slow. See [privacy](docs/PRIVACY.md) and [test evidence](docs/TEST_RESULTS.md).

## Licensing

Original code: [MIT](LICENSE). Third-party software, model weights, voices and government materials retain their respective terms. See [third-party notices](THIRD_PARTY_NOTICES.md). Redistribution clearance for all bundled assets is not yet independently established.