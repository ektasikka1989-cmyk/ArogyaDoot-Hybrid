# Judge quick start

1. Download the [664 MB test APK](https://github.com/ektasikka1989-cmyk/ArogyaDoot-Hybrid/releases/download/v1.0-hybrid/ArogyaDoot-Hybrid-v1.0.apk). Install on an arm64 Android 8+ test phone. Android may request permission to install from the browser. Use synthetic records only.
2. Open ArogyaDoot Hybrid and complete Setup. For local generation, check [supported devices](https://developers.google.com/ml-kit/genai) and [Nano preview instructions](https://developers.google.com/ml-kit/genai/aicore-dev-preview). Provision the model over Wi-Fi before disconnecting.
3. Select Local first, enable airplane mode and ask a general guideline question, e.g. "What are the scheduled newborn home visits?" Inspect the actual Gemini Nano label, answer and source passages.
4. Restore connectivity, select Cloud first and repeat. Inspect the actual Firebase Gemini label. Cloud access depends on project configuration, quota and availability.
5. With Cloud first selected, disconnect and repeat on a Nano-ready device. Observe actual fallback and source. On an unsupported device, evaluate cloud mode with internet; without either inference path, expect an explicit failure or source-only result, not a fabricated answer.
6. Use a synthetic MCP card for OCR and local inference, confirm fields and inspect the register. Open Today's Practice and inspect answer feedback, explanation and citations.

Original PDFs may require an initial download; indexed passages are local. This prototype is not a clinical decision authority. See [privacy limitations](PRIVACY.md), [test evidence](TEST_RESULTS.md) and [build instructions](../README.md).