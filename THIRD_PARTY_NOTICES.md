# Third-party notices and asset provenance

The root MIT license applies to original project code only. This inventory records existing declarations and upstream references, not completed redistribution clearance.

| Component | Declared terms / provenance | Verification status |
|---|---|---|
| whisper.cpp | [Bundled MIT license](third_party/whisper.cpp/LICENSE) | Source license present; weights separately |
| multilingual-e5-small | [Model card](https://huggingface.co/intfloat/multilingual-e5-small), MIT declared | In the APK: `assets/semantic/model.onnx`, 118,346,824 bytes, ONNX Runtime dynamic int8 quantization (96 MatMulInteger nodes). Exact upstream revision pending |
| mmarco-mMiniLMv2-L12-H384-v1 | [Model card](https://huggingface.co/cross-encoder/mmarco-mMiniLMv2-L12-H384-v1), Apache-2.0 declared | In the APK: `assets/reranker/model.onnx`, 118,620,017 bytes, dynamic int8 quantization (98 MatMulInteger nodes). Exact upstream revision pending |
| Sherpa-ONNX (`com.github.k2-fsa:sherpa-onnx:1.13.4`) | [Upstream software](https://github.com/k2-fsa/sherpa-onnx), Apache-2.0 | Software license declared upstream |
| English text-to-speech voice | Piper VITS model run by Sherpa-ONNX | In the APK: `assets/voice/tts/model.onnx` (63,149,198 bytes; metadata: piper, VITS, en-us, 1 speaker, 22,050 Hz). The exact voice and its dataset license are pending (the integration script references `vits-ljs`) |
| espeak-ng data | [espeak-ng](https://github.com/espeak-ng/espeak-ng), **GPL-3.0-or-later** | Bundled unmodified in the APK (`assets/voice/tts/espeak-ng-data/`, used by the Piper voice). The `v1.0-hybrid` APK carried no license notice; from the next release the GPL-3.0 text and source link ship in the APK ([assets/licenses](app/src/main/assets/licenses/README.txt)). Legal review of GPL obligations for the combined APK pending |
| Hindi text-to-speech | Android system TextToSpeech engine on the phone | Not bundled |
| Whisper weights | [Upstream](https://github.com/openai/whisper), MIT declared for code and weights | In the APK: `assets/voice/stt/whisper/model.bin`, 147,951,465 bytes, ggml format, multilingual base model (vocabulary 51,865, 6+6 layers, width 512), f16 |
| CLIP tokenizer vocabulary | OpenAI CLIP `bpe_simple_vocab_16e6.txt`, MIT declared | In the APK (`assets/clip/`), legacy feature; no CLIP weights in the APK |
| ML Kit models (OCR, object detection) | Google ML Kit terms | Bundled by the ML Kit libraries |
| Native libraries in the APK | ONNX Runtime (MIT), LiteRT-LM (Apache-2.0, legacy), llama.cpp/ggml (MIT, legacy), Filament (Apache-2.0, legacy AR), sherpa-onnx (Apache-2.0) | Present in `lib/arm64-v8a`; the legacy ones are not called for AI answers in the competition build |
| Firebase AI Logic, Gemini and Nano | [Google documentation](https://firebase.google.com/docs/ai-logic) | Applicable Google terms; Nano provisioned via AICore |
| ONNX Runtime, ML Kit, AndroidX, Kotlin, ARCore and other dependencies | Respective upstream terms | Resolved dependency inventory and required notices pending |
| Government guidelines and forms | MoHFW, NHM, NHSRC and respective publishers | Document-level redistribution rights pending; public availability is not permission |
| Legacy model integration code | Respective upstream terms | Legacy source retained; no claim that legacy weights are bundled |

The [model release](https://github.com/ektasikka1989-cmyk/ArogyaDoot-Hybrid/releases/tag/models-v1) and [APK release](https://github.com/ektasikka1989-cmyk/ArogyaDoot-Hybrid/releases/tag/v1.0-hybrid) identify published assets. Before final submission, inspect exact archive contents, preserve required notices and confirm redistribution rights or remove/replace assets lacking permission through a separate application release. Do not treat pending entries as cleared.