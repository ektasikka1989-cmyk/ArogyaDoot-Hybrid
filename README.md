# ArogyaDoot Hybrid

**An offline-first AI co-worker for India's ASHA health workers.** Gemini Nano on the phone and Gemini in the cloud,
through **Firebase AI Logic hybrid inference**, answer health questions from official government guidelines with page
citations, read MCP card photos into registers, and fill official forms — in Hindi, Roman Hindi and English.

Built for **#BuildHybridAI 2026** (Firebase AI Logic hybrid inference hackathon). Platform: **Android**.

---

## Why hybrid

India has about 10 lakh ASHA workers. They work in villages where the network is often absent, and they handle
patient data that should not leave the phone. ArogyaDoot is offline-first; Firebase AI Logic decides, per request,
where the AI runs:

| Request | Where it runs | Why |
|---|---|---|
| Reading an MCP card photo, extracting a person's details, a question about an attached record | **Gemini Nano only** (`ONLY_ON_DEVICE`) | Patient data never leaves the phone |
| Visit notes and form filling (patient details) | **Phone gets the full note** (`ONLY_ON_DEVICE`); **the cloud gets only a copy with names, village, IDs and phone numbers removed** (`ONLY_IN_CLOUD`) | Privacy without losing the cloud when it helps |
| Ask SOP guidance, sections, translation, quizzes, messages | **`PREFER_ON_DEVICE`** (Local first) or **`PREFER_IN_CLOUD`** (Cloud first), the app's existing setting | Works with no network; uses the cloud when it is there |

Every answer shows which model wrote it: *"On-phone model (offline): Gemini Nano"* or
*"Gemini gemini-3.5-flash via Firebase (online)"*.

```mermaid
flowchart LR
  Q[ASHA: voice or text, Hindi / English] --> R[On-phone search of official guidelines<br/>E5 + BM25 fused, cross-encoder re-ranker]
  R --> P[ArogyaHybridPolicy<br/>privacy + Local/Cloud first]
  P -->|ONLY_ON_DEVICE / PREFER_ON_DEVICE| N[Gemini Nano 4<br/>on this phone, AICore]
  P -->|ONLY_IN_CLOUD / PREFER_IN_CLOUD| C[Gemini cloud<br/>via Firebase AI Logic]
  N --> A[Cited answer + ACTION line<br/>citations checked by the app]
  C --> A
  A --> T[Offline Hindi / English voice]
```

## How Firebase AI Logic is used (where to look in the code)

| File | What it does |
|---|---|
| [`ArogyaFirebaseHybrid.kt`](app/src/main/java/com/example/arfas/ArogyaFirebaseHybrid.kt) | The only class that calls Firebase AI Logic: `Firebase.ai(GenerativeBackend.googleAI()).generativeModel(…, onDeviceConfig = OnDeviceConfig(mode, maxOutputTokens, modelOption))`, streaming, which side answered (`inferenceSource`), Gemini Nano status / download / warm-up (`onDeviceExtension`), `BUSY` back-off, App Check debug provider |
| [`ArogyaHybridPolicy.kt`](app/src/main/java/com/example/arfas/ArogyaHybridPolicy.kt) | Pure Kotlin routing rules above (host-tested: `tools/host-tests/HybridPolicyTest.kt`) |
| [`ArogyaVisitAi.kt`](app/src/main/java/com/example/arfas/ArogyaVisitAi.kt) | `route()` (about 15 AI features) and Ask SOP (plan, pick, answer) call the provider; same prompts and checks as before |
| [`ArogyaSetupUi.kt`](app/src/main/java/com/example/arfas/ArogyaSetupUi.kt) | Setup: Gemini Nano status, download and an offline test; cloud Gemini test |
| [`ArogyaLocalVision.kt`](app/src/main/java/com/example/arfas/ArogyaLocalVision.kt) | Photos of cards and registers: Gemini Nano reads the image on the phone (text + one image); these photos never go online |
| [`ArogyaPhotoVision.kt`](app/src/main/java/com/example/arfas/ArogyaPhotoVision.kt) | Medicine-label photos only, when the ASHA presses *Read online*: cloud Gemini reads the label |
| [`GroqChatProvider.kt`](app/src/main/java/com/example/arfas/GroqChatProvider.kt) | The older voice assistant's online requests are sent to cloud Gemini through the same provider (no other cloud AI service is called) |

- SDKs: `com.google.firebase:firebase-ai:18.2.0`, `firebase-ai-ondevice:16.0.0-beta08`, `firebase-appcheck-debug:20.1.0`.
- On-device model: **Gemini Nano 4 Full [Preview]** (`OnDeviceModelOption.PREVIEW`); falls back to the stable Nano on phones that have only that.
- Cloud model: `gemini-3.5-flash` (configurable), thinking level LOW; the app's answer budgets are kept (thinking gets its own room).
- App Check is integrated: every Firebase AI Logic request carries an App Check token from the debug provider (debug tokens are accepted by the competition rules). During judging, enforcement for Firebase AI Logic is set to **monitoring** in the Firebase console, so the cloud works on judges' phones whose debug tokens are not registered; it is switched back to **enforced** after judging. The API key is restricted to the Android app `com.arogyadoot.hybrid`.

## Features

- **Ask SOP**: questions in Hindi, Roman Hindi or English → on-phone search of 68 official ASHA guideline documents →
  short answer with an ACTION line (refer today / tell the ANM / care at home) and [n] citations to document and page;
  opens the original PDF page; asks one clarifying question when the guideline depends on age or weight; says so when
  the guidelines do not cover the question.
  Every cited sentence is checked on the phone by the re-ranker: when a different passage clearly says it, the line is
  marked "(not in [1]; see [2])" so the ASHA can open the right page; nothing is removed or rewritten.
  Before a question goes to the cloud, phone numbers, e-mails and names from the ASHA's register are removed from it.
- **Registers by photo**: MCP card photo → on-phone OCR (ML Kit, Devanagari + Latin) + Gemini Nano → immunisation,
  ANC and growth records; official MCP card pages drawn as printed; registers, ASHA diary and cards stay in sync.
- **Visits and forms**: voice or typed notes → official form columns (HBNC, HBYC, ANC); danger signs flagged by fixed rules.
- **Offline voice**: Whisper (whisper.cpp) speech to text; Sherpa-ONNX Hindi and English text to speech.
- **Dashboard, due visits, drug-kit stock, Today's Practice** (micro-learning from the guide), guided demo.

## Measured results

- Retrieval (on-phone search, 133 test questions in `tools/question_eval`): all expected topics in the 6-passage
  shortlist for 131 of 133 questions after fusing E5 with BM25 (129 before); method and scripts in
  [`tools/eval/ask_sop_audit`](tools/eval/ask_sop_audit).
- Gemini answer quality on the same questions: being measured; results will be added here.

## Build and run

Requirements: Android Studio (or JDK 17+), Android SDK 36, a phone with Android 8.0+ (arm64).
On-device Gemini Nano needs a supported phone (for example Pixel 9/10, Galaxy S25/S26) — see
[ML Kit GenAI device support](https://developers.google.com/ml-kit/genai).

1. **Models** (search and voice, about 480 MB, not in Git):
   `powershell -ExecutionPolicy Bypass -File tools\fetch_models.ps1` (Windows) or `bash tools/fetch_models.sh`.
2. **Firebase**: create a Firebase project, add an Android app `com.arogyadoot.hybrid`, enable **AI Logic → Gemini
   Developer API** (free Spark plan), and add to `local.properties` (never committed):
   ```
   firebase.apiKey=...
   firebase.appId=1:...:android:...
   firebase.projectId=...
   gemini.cloudModel=gemini-3.5-flash
   ```
3. **Build and install**: `gradlew.bat assembleDebug`, then `adb install -r app\build\outputs\apk\debug\app-debug.apk`.
4. **App Check**: open the app once; copy the debug token from Logcat (`DebugAppCheckProvider`) and add it in
   Firebase → Security → App Check → Apps → Manage debug tokens (register the app with Play Integrity first).
5. **Gemini Nano 4 preview**: Settings → Developer options → **AICore Settings** → *Enable AICore Developer Preview*,
   download *Gemini Nano 4 Full* in the AICore app over Wi-Fi
   ([guide](https://developers.google.com/ml-kit/genai/aicore-dev-preview)). Then ArogyaDoot Hybrid → Setup → step 1 →
   *Test Gemini Nano* in airplane mode.
6. Host tests (no phone): `tools/host-tests/run.ps1` or `run.sh`.

## Testing instructions for judges

- A signed test APK is attached to the GitHub Release. It installs as **ArogyaDoot Hybrid** next to any other app.
- On a phone with Gemini Nano 4 (AICore Developer Preview on): turn on airplane mode, open **Ask SOP**, ask
  *"8 month pregnant woman has bleeding, what to do?"* → answer labelled *Gemini Nano (offline)* with citations.
- With internet and **Settings → Cloud first**: the same question is answered by cloud Gemini, with the same citations.
- Cloud Gemini works on any phone that installs the test APK (App Check is in monitoring mode during judging, see above).
  With no internet, or on a phone without Gemini Nano, the app says which side answered or why one could not.

## What was built during the submission period (from 11 Nov 2026) and what existed before

ArogyaDoot started before the hackathon. **Before 11 Nov 2026** it had: the Android app shell, registers and visit
forms, ML Kit OCR, offline Whisper voice and Sherpa-ONNX TTS, the guide database, and offline answers with Gemma 3n
(LiteRT-LM) plus Groq online.

**During the submission period:**
- **Firebase AI Logic hybrid inference (this repository)**: Gemini Nano + cloud Gemini replace Gemma 3n and Groq in
  every AI feature; privacy routing (`ArogyaHybridPolicy`); Gemini Nano status/download/test in Setup; App Check;
  answer labels.
- Ask SOP rebuilt: per-concern search, cross-encoder re-ranking, model picking, cited answers with an ACTION line,
  clarification and "not found" decisions, original-PDF opening; hybrid E5 + BM25 retrieval (measured).
- Official MCP card pages drawn as printed, consolidated card view, card-photo reading fixes, registers ↔ cards ↔
  ASHA diary correlation, guided demo with three workflows, bilingual interface.

## Responsible use

- ArogyaDoot supports, and does not replace, a health worker's training or a doctor's judgement. It is not a medical device.
- Answers come only from official guideline passages found on the phone, with page citations the worker can open;
  an answer that cites nothing is not shown. Danger-sign alerts use fixed rules, not AI.
- Patient details from photos, cards and attachments are processed only on the phone; cloud requests carry guideline
  passages and questions with personal identifiers removed. Registers are encrypted on the phone (Android Keystore).
- Clinical review of the antenatal danger-sign rules is pending ([draft](docs/clinical_review/antenatal_danger_signs_DRAFT.md)).

## Licences

- ArogyaDoot code: [MIT](LICENSE).
- Models (downloaded separately): multilingual-e5-small (MIT), cross-encoder/mmarco-mMiniLMv2-L12-H384-v1 (Apache-2.0),
  Whisper via whisper.cpp (MIT), Sherpa-ONNX voices (Apache-2.0). Gemini Nano and Gemini are used through Firebase AI
  Logic under Google's terms.
- Guide content: official Government of India documents (MoHFW, NHM, NHSRC), cited by document and page in every answer.
