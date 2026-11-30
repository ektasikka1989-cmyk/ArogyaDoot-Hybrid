# Judge quick start

**[Visual demonstration and walkthrough](DEMO_SHOWCASE.md)**

## Recommended demonstration journey

![ASHA workflow](images/asha-workflow.svg)

Use synthetic records. Start with a due visit, digitize a sample MCP card, confirm the extracted fields, dictate visit observations, ask a guideline question and open its citation, then complete Today's Practice. Show the actual model label. Demonstrate Nano with airplane mode after provisioning, and Cloud first with connectivity if quota is available. Patient card photos remain local in either mode.

1. Download `ArogyaDoot-Hybrid-v1.2-debug.apk` from the [v1.2-hybrid release](https://github.com/ektasikka1989-cmyk/ArogyaDoot-Hybrid/releases/tag/v1.2-hybrid) and compare its SHA-256 with the `.sha256` file attached there (Windows: `certutil -hashfile ArogyaDoot-Hybrid-v1.2-debug.apk SHA256`). It is a debug-signed test build (Android debug certificate), built and tested before the equivalent application source was transferred to the public release branch; Android may warn before installing it. Install on an arm64 Android 8+ test phone. Android may request permission to install from the browser. Use synthetic records only.
2. Open ArogyaDoot Hybrid and complete Setup. For local generation, check [supported devices](https://developers.google.com/ml-kit/genai) and [Nano preview instructions](https://developers.google.com/ml-kit/genai/aicore-dev-preview). Provision the model over Wi-Fi before disconnecting.
3. Select Local first, enable airplane mode and ask a general guideline question, e.g. "What are the scheduled newborn home visits?" Inspect the actual Gemini Nano label, answer and source passages.
4. Restore connectivity, select Cloud first and repeat. Inspect the actual Firebase Gemini label. Cloud access depends on project configuration, quota and availability.
5. With Cloud first selected, disconnect and repeat on a Nano-ready device. Observe actual fallback and source. On an unsupported device, evaluate cloud mode with internet; without either inference path, expect an explicit failure or source-only result, not a fabricated answer.
6. Use a synthetic MCP card for OCR and local inference, confirm fields and inspect the register. Open Today's Practice and inspect answer feedback, explanation and citations.

Offline answers from Gemini Nano can take 1 to 3 minutes on a phone; cloud answers may be faster when available. Every answer shows which model wrote it. For comparison runs, Advanced (testing) has switches for the SICK NOW check (off by default) and for search during planning (on).

Original PDFs may require an initial download; indexed passages are local. This prototype is not a clinical decision authority. See [privacy limitations](PRIVACY.md), [test evidence](TEST_RESULTS.md) and [build instructions](../README.md).

## Free-tier Cloud availability

This submission uses free-tier Cloud AI. Quota exhaustion pauses Cloud requests and allows eligible on-device fallback. Use Retry Cloud after quota becomes available. Provision Nano before testing offline. Use synthetic data only. A compatible Nano device is needed for the full offline demo.

## Additional workflow visuals

For quick evaluation, see the extra workflow images in [docs/WORKFLOW_SHOWCASE.md](WORKFLOW_SHOWCASE.md). They show the dashboard, beneficiary search, visit form, voice-assisted entry and Ask SOP entry flow using real screens from the demonstration video.
