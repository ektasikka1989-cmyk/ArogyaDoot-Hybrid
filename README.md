# ArogyaDoot Hybrid
## Watch ArogyaDoot in Action

[Watch the Official ArogyaDoot Hybrid AI Hackathon Demo](https://youtu.be/gTHtBxITIKg)

This demonstration covers MCP card digitisation,
voice-assisted visit documentation, Ask SOP with
official citations, and hybrid AI using Gemini Nano
and Firebase AI Logic.


**Healthcare guidance should not disappear when internet connectivity does.**

An offline-first AI co-worker for India's Accredited Social Health Activists (ASHAs), combining Gemini Nano on supported Android devices with cloud Gemini through Firebase AI Logic. ArogyaDoot supports guideline-grounded assistance, record digitization, visit documentation and continuous learning.

Built for **#BuildHybridAI 2026** | Android  |  Kotlin  |  Firebase AI Logic  |  Gemini Nano  |  MIT (original code)

**[Download the v1.2-hybrid test APK](https://github.com/ektasikka1989-cmyk/ArogyaDoot-Hybrid/releases/download/v1.2-hybrid/ArogyaDoot-Hybrid-v1.2-debug.apk)** ([release page and SHA-256](https://github.com/ektasikka1989-cmyk/ArogyaDoot-Hybrid/releases/tag/v1.2-hybrid))  |  [All releases](https://github.com/ektasikka1989-cmyk/ArogyaDoot-Hybrid/releases)  |  [Judge quick start](docs/JUDGES_GUIDE.md)  |  [Test evidence](docs/TEST_RESULTS.md)  |  [Privacy](docs/PRIVACY.md)

The APK is a **debug-signed test build** (Android debug certificate, not Play-signed; Android may warn before installing it), built and tested in the development worktree before the public source transfer; the public tag records the transferred application source, not a fresh build; its size and SHA-256 are in the `.sha256` and `BUILD_INFO.txt` files attached to the release. Earlier releases stay available for traceability. Android 8+ arm64 installation compatibility does not imply Gemini Nano support. Nano requires a compatible AICore device and initial provisioning. Use synthetic records for evaluation.

<!-- judge-media-v1 -->
![ArogyaDoot product film title](docs/images/demo/hero.jpg)

**[Explore the visual demonstration](docs/DEMO_SHOWCASE.md)** | **[Download the app](https://github.com/ektasikka1989-cmyk/ArogyaDoot-Hybrid/releases/tag/v1.2-hybrid)**

## A day in the field, supported by AI

<table><tr><td width="50%"><img src="docs/images/demo/mcp-select.jpg" width="240" alt="MCP card selection"><br><b>1. Select a paper MCP card</b></td><td width="50%"><img src="docs/images/demo/mcp-review.jpg" width="240" alt="Review extracted values"><br><b>2. Review local extraction before saving</b></td></tr><tr><td><img src="docs/images/demo/voice-note.jpg" width="240" alt="Voice observations"><br><b>3. Dictate visit observations</b></td><td><img src="docs/images/demo/ask-sop.jpg" width="240" alt="Illustrative Ask SOP interface with updated model label"><br><b>4. Ask for guideline-grounded assistance</b></td></tr><tr><td><img src="docs/images/demo/source-pdf.jpg" width="240" alt="Official training module page"><br><b>5. Open the supporting official guideline</b></td><td><img src="docs/images/demo/practice-feedback.jpg" width="240" alt="Practice questions and feedback"><br><b>6. Reinforce knowledge through daily practice</b></td></tr></table>

Frames from the 2:57 guided demonstration film, except the Ask SOP illustration whose model label was updated to show the current interface. Its answer is from the earlier demo, not a verified Gemini Nano output. These images illustrate workflows; see the test evidence for actual v1.2 runs.

## Potential impact and scale

ArogyaDoot brings paper-to-digital documentation, guideline discovery and learning into the same mobile workflow. For ASHAs, this can reduce repetitive data entry and make guidance easier to find. For families, structured records and due-visit tracking can support continuity of care. For health programmes, local-first processing and multilingual interactions offer a design that could be adapted to other community-health workflows without assuming permanent connectivity. These are intended benefits, not measured patient outcomes.

## A frontline healthcare co-worker â€” not just a chatbot

ASHAs support communities of roughly 1,000â€“2,000 people, depending on the setting. ArogyaDoot brings their paper records, household visits, official guidelines and learning activities into one Android workflow. Its core design goal is to keep assistance available where connectivity cannot be taken for granted.

![Illustrated ASHA challenges and ArogyaDoot responses](docs/images/asha-challenges.svg)

## Experience the complete ASHA workflow

![Illustrated daily workflow](docs/images/asha-workflow.svg)

| Field task | ArogyaDoot capability |
|---|---|
| Prepare household visits | Beneficiary registers, due-visit dashboard and diary |
| Read existing paper records | MCP card OCR, Gemini Nano extraction and confirmation |
| Document observations | Offline Whisper transcription and AI-assisted structured forms |
| Find relevant guidance | Ask SOP across 68 official documents and 5,389 indexed passages; document/page citations |
| Continue care | ANC, HBNC and HBYC forms, immunization tracking, follow-ups and medicine inventory |
| Learn continuously | Today's Practice: select an answer, receive feedback, read explanations and guideline references |

## Why hybrid AI is essential

![Illustrated hybrid routing and privacy boundaries](docs/images/hybrid-privacy.svg)

```mermaid
flowchart TD
    U[ASHA task] --> P{Privacy and task policy}
    P -->|Sensitive photo| O[Local OCR and Nano]
    P -->|Eligible AI request| R{Connectivity and preference}
    R -->|Offline or local first| N[Gemini Nano]
    R -->|Cloud first and available| C[Firebase AI Logic / Cloud Gemini]
    C -->|Failure or quota exhausted| N
    N -->|Eligible connected fallback| C
    O --> V[Worker review]
    N --> V
    C --> V
    K[Local official knowledge base] --> S[Local retrieval and citation support for Ask SOP]
    S --> N
    S --> C
    V --> D[Guidance or confirmed record update]
```

### Offline versus connected

| Capability | Offline | Connected |
|---|---|---|
| Ask SOP | Gemini Nano | Nano or Cloud Gemini |
| Guideline retrieval and citation support | Local | Local |
| MCP and patient photos | Local OCR and Nano | Remain local |
| Speech recognition | Offline Whisper | Offline Whisper |
| AI-assisted visit forms | Gemini Nano | Eligible Nano or Cloud |
| Registers, diary, dashboard, immunization tracking | Available | Available |
| Today's Practice and medicine inventory | Available | Available |
| English and Hindi read-aloud | Installed offline voices | Installed offline voices |

On-device generation requires a compatible phone with Nano provisioned. Original PDFs may need an initial download; indexed passages are bundled locally.

### Multilingual and accessible

Ask in English, Hindi or Roman Hindi/Hinglish. Voice input reduces typing, and English/Hindi read-aloud supports workers who prefer listening. For example: â€œWhat are newborn danger signs?â€, â€œà¤¨à¤µà¤œà¤¾à¤¤ à¤¶à¤¿à¤¶à¥ à¤•à¥‡ à¤–à¤¤à¤°à¥‡ à¤•à¥‡ à¤²à¤•à¥à¤·à¤£ à¤•à¥à¤¯à¤¾ à¤¹à¥ˆà¤‚?â€ or â€œBacche me khatre ke lakshan kya hain?â€

### Privacy-aware by design

Patient card and ID photos follow local-only processing. Eligible cloud text uses best-effort masking where required; masking is not guaranteed anonymization. Worker confirmation precedes extracted record updates. Cloud quota handling pauses unavailable cloud requests and enables eligible Nano fallback. See [privacy details](docs/PRIVACY.md).

### What we built during the competition

The existing ArogyaDoot foundation was transformed into a Google hybrid AI application: Gemini Nano and Firebase AI Logic integration, explicit local/cloud routing, model setup and inference labels, quota-aware fallback, citation support checks, optimized extraction and retrieval, responsive AI workflows and physical-phone testing. See [development disclosure](docs/CHANGELOG_HACKATHON.md).

### See it in action

Start with the [judge quick start](docs/JUDGES_GUIDE.md) and [downloadable release](https://github.com/ektasikka1989-cmyk/ArogyaDoot-Hybrid/releases/tag/v1.2-hybrid). Successful physical-phone demonstrations and measured engineering improvements are summarized in [test evidence](docs/TEST_RESULTS.md). The diagrams above are illustrations, not app screenshots.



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

## More real workflow screens

To help judges understand the complete field workflow, additional real app screens extracted from the demonstration video are available here:

- [Additional workflow screens](docs/WORKFLOW_SHOWCASE.md)

### Workflow at a glance

| Step | What the worker does | Visual |
|---|---|---|
| Start from the dashboard | Review the day, connectivity state and actions | ![Dashboard](docs/images/demo/workflow-home-actions.jpg) |
| Select the beneficiary | Search the person or household being visited | ![People search](docs/images/demo/workflow-people-search.jpg) |
| Record the visit | Open the structured form and enter details | ![Visit form](docs/images/demo/workflow-visit-form.jpg) |
| Use voice assistance | Speak naturally to help fill the form | ![Voice fill](docs/images/demo/workflow-voice-fill.jpg) |
| Ask SOP | Get official guidance with citations | ![Ask SOP entry](docs/images/demo/workflow-ask-sop-entry.jpg) |
