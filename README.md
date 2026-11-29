# ArogyaDoot Hybrid

**Healthcare guidance should not disappear when internet connectivity does.**

An offline-first AI co-worker for India's Accredited Social Health Activists (ASHAs), combining Gemini Nano on supported Android devices with cloud Gemini through Firebase AI Logic. ArogyaDoot supports guideline-grounded assistance, record digitization, visit documentation and continuous learning.

Built for **#BuildHybridAI 2026** | Android  |  Kotlin  |  Firebase AI Logic  |  Gemini Nano  |  MIT (original code)

**[Download test APK](https://github.com/ektasikka1989-cmyk/ArogyaDoot-Hybrid/releases/download/v1.0-hybrid/ArogyaDoot-Hybrid-v1.0.apk)**  |  [Release notes](https://github.com/ektasikka1989-cmyk/ArogyaDoot-Hybrid/releases/tag/v1.0-hybrid)  |  [Judge quick start](docs/JUDGES_GUIDE.md)  |  [Test evidence](docs/TEST_RESULTS.md)  |  [Privacy](docs/PRIVACY.md)

The APK is about 664 MB. Android 8+ arm64 installation compatibility does not imply Gemini Nano support. Nano requires a compatible AICore device and initial provisioning. Use synthetic records for evaluation.

## The problem and why hybrid AI matters

ASHAs manage paper records, visits and extensive official guidelines, often with unreliable connectivity. Cloud-only assistance depends on connectivity and introduces privacy concerns. Local-only inference can face device availability and context limitations. ArogyaDoot combines local retrieval, privacy-aware routing and permitted cloud assistance.

## Features in the tagged test build

- Ask SOP: English, Hindi and Roman Hindi questions; local search of an indexed collection reported to contain 68 official guideline documents; answers with document/page citations, clarification and insufficient-evidence handling.
- MCP card digitization: local ML Kit OCR and on-device vision, with confirmation before register updates.
- Registers, ANC/HBNC/HBYC visit forms, ASHA diary, dashboard and due visits.
- Today's Practice: micro-learning with feedback, explanations and guideline citations.
- Drug-kit inventory, guided demonstration and offline Whisper speech recognition and Sherpa-ONNX Hindi/English text-to-speech.

## Hybrid architecture

```mermaid
flowchart TD
  U[ASHA input] --> R[Local guideline retrieval: E5 + BM25 + reranking]
  R --> P[Privacy-aware routing policy]
  P -->|Sensitive or local only| N[Gemini Nano via AICore]
  P -->|Eligible general or masked input| H[Firebase AI Logic hybrid preference]
  H --> N
  H --> C[Cloud Gemini]
  N --> A[Cited response and consistency checks]
  C --> A
  A --> S[Source passages and optional offline voice]
```

| Inference mode | Intended use |
|---|---|
| ONLY_ON_DEVICE | Patient card images, reviewed attachments and sensitive local processing |
| ONLY_IN_CLOUD | Eligible explicitly cloud-routed requests, including best-effort masked copies where required |
| PREFER_ON_DEVICE | Local-first eligible requests, with SDK fallback subject to availability |
| PREFER_IN_CLOUD | Cloud-first eligible requests, with SDK fallback subject to availability |

When full and masked prompts differ, the policy uses separate local-only and cloud-only requests rather than allowing an unmasked prompt to fall back automatically. Masking is not guaranteed anonymization. See [privacy limitations](docs/PRIVACY.md).

## Implementation references

The following describes the existing v1.0-hybrid source snapshot; later application commits may differ.

| File | Role |
|---|---|
| [ArogyaFirebaseHybrid.kt](app/src/main/java/com/example/arfas/ArogyaFirebaseHybrid.kt) | Firebase AI Logic GenerativeModel, OnDeviceConfig, streaming, inference source, status/download and retries |
| [ArogyaHybridPolicy.kt](app/src/main/java/com/example/arfas/ArogyaHybridPolicy.kt) | Routing policy |
| [ArogyaVisitAi.kt](app/src/main/java/com/example/arfas/ArogyaVisitAi.kt) | Ask SOP and visit AI workflows |
| [ArogyaSetupUi.kt](app/src/main/java/com/example/arfas/ArogyaSetupUi.kt) | Model setup and tests |
| [ArogyaLocalVision.kt](app/src/main/java/com/example/arfas/ArogyaLocalVision.kt) | On-device photo processing |
| [ArogyaPhotoVision.kt](app/src/main/java/com/example/arfas/ArogyaPhotoVision.kt) | Eligible medicine-label cloud processing |
| [ArogyaOnlinePolicy.kt](app/src/main/java/com/example/arfas/ArogyaOnlinePolicy.kt) | Identifier masking |
| [SopRagCiteCheck.kt](app/src/main/java/com/example/arfas/SopRagCiteCheck.kt) | Relative citation consistency checks |
| [GroqChatProvider.kt](app/src/main/java/com/example/arfas/GroqChatProvider.kt) | Retained legacy provider with competition-mode Firebase adapter |

Tagged configuration: Firebase AI Logic 18.2.0, firebase-ai-ondevice 16.0.0-beta08, App Check debug 20.1.0; Gemini Nano 4 Full Preview (stable Nano fallback where available; Preview Fast option where supported); configurable cloud model gemini-3.5-flash. The competition flag defaults to enabled. Legacy Gemma/Groq/Meta implementations remain in source; exhaustive runtime egress verification is pending.

## Knowledge base and evidence

The app bundles indexed guideline passages and performs local semantic and lexical retrieval with cross-encoder reranking. Original source PDFs may require initial download; cached PDFs can be opened offline. Citation checks are relative consistency checks, not clinical validation.

The developer previously reported expected-topic coverage in the top six for 131/133 questions after E5 + BM25 fusion (129/133 earlier). This is retrieval coverage, not answer accuracy. Current Gemini runtime and clinical validation results are not yet published. See [test evidence](docs/TEST_RESULTS.md) and [retrieval evaluation](tools/eval/ask_sop_audit/README.md).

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
6. See [host tests](tools/host-tests/README.md). Test source is not proof of passing runtime tests.

## What was built for the competition

ArogyaDoot predates the hackathon. Earlier work included the app shell, registers, forms, OCR, offline voice, guideline database and Gemma/Groq inference. Reported competition-period work includes Firebase hybrid inference migration, privacy routing, model setup and source labels, retrieval/citation improvements, MCP workflows and guided demos. See [development disclosure](docs/CHANGELOG_HACKATHON.md).

## Responsible use and limitations

This is a research prototype, not a clinically validated decision authority. Verify source passages and seek appropriate professional care. Fixed-rule newborn and post-delivery alerts are implemented; [antenatal fixed rules](docs/clinical_review/antenatal_danger_signs_DRAFT.md) remain pending clinical review in this snapshot. Sensitive text masking is best effort; use synthetic records. Nano requires compatible hardware, initial provisioning and available quota; offline responses may be slow. See [privacy](docs/PRIVACY.md) and [test evidence](docs/TEST_RESULTS.md).

## Licensing

Original code: [MIT](LICENSE). Third-party software, model weights, voices and government materials retain their respective terms. See [third-party notices](THIRD_PARTY_NOTICES.md). Redistribution clearance for all bundled assets is not yet independently established.