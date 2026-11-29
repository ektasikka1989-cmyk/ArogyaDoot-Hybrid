# Test evidence and release acceptance

Status: documentation of existing evidence, not independent runtime certification.

| Metric | Available evidence |
|---|---|
| Retrieval coverage | Developer-reported 131/133 with expected topics in top six after E5 + BM25 fusion (129/133 earlier). Independent reproduction pending. |
| Gemini Nano and cloud answer accuracy | Not yet published |
| Nano latency | Historical source comment reports about 160 seconds for Ask SOP on Nano 4 Full; current APK latency not verified |
| Cloud latency and fallback | Not yet published |
| Hybrid routing | [Test source](../tools/host-tests/HybridPolicyTest.kt); current execution results pending |
| APK and model archive | Published GitHub digests; binary inspection and fresh installation pending |
| Clinical validation | Pending |

Record APK digest, source commit, device/Android/AICore version, Nano model, network state, inference source, latency, expected and observed outcomes. Test fresh installation, offline/cloud Ask SOP, automatic fallback, unsupported-device handling, citations, MCP extraction, persistence, Today's Practice and synthetic privacy cases. Publish sanitized actual results including failures. Retrieval coverage is not answer accuracy or clinical safety.

[Host test instructions](../tools/host-tests/README.md)  |  [Retrieval methodology](../tools/eval/ask_sop_audit/README.md)