# Privacy and responsible evaluation

Use synthetic records and non-identifying questions. This prototype has not undergone independent privacy or clinical certification.

| Data | Intended handling in tagged build |
|---|---|
| MCP card photos, ID/person photos and reviewed attachments | Gemini Nano only (`ONLY_ON_DEVICE`); the app's "read online" path refuses these photo kinds |
| General guideline questions | Local or cloud according to routing policy. Before a question goes to the cloud, names of people in the register, phone numbers, Aadhaar numbers and e-mails are removed |
| Eligible visit notes | Best-effort masked cloud copy; full note for local inference |
| Medicine-label images | May be processed in cloud (Cloud first, or when "Read online" is pressed); avoid images containing people, prescriptions or identifiers |
| Registers, visits and stored visit attachments | Android Keystore-backed AES-GCM |
| Ask SOP history | App-private SharedPreferences, not explicitly encrypted by this store |
| Ask SOP working notebook (multi-problem mode, off by default) | App-private JSON files (`files/sop_work`, newest 100) with registered names, phone numbers and e-mails removed; not encrypted; never sent |
| Firebase configuration | The Firebase Android API key and app ID are compiled into the APK, as the Firebase client requires; restrict the key to the app's package and signing certificate in Google Cloud |
| Original PDFs | Initial download may require connectivity |

Known names and patterns are masked; unknown names, spelling/case variations, addresses and contextual identifiers can remain. This is not guaranteed anonymization. Legacy code remains; comprehensive egress verification is pending. Debug App Check is not production attestation. Actual console configuration and judge access are not independently verified. Never publish tokens, credentials or patient-bearing logs.

See [routing](../app/src/main/java/com/example/arfas/ArogyaHybridPolicy.kt), [masking](../app/src/main/java/com/example/arfas/ArogyaOnlinePolicy.kt), [photo routing](../app/src/main/java/com/example/arfas/ArogyaPhotoVision.kt), [history](../app/src/main/java/com/example/arfas/ArogyaSopHistoryStore.kt), [visit storage](../app/src/main/java/com/example/arfas/ArogyaVisitRepository.kt) and [clinical review draft](clinical_review/antenatal_danger_signs_DRAFT.md).

V4b uses explicit local-only and cloud-only attempts for eligible fallback routes. Quota pause stores a reset timestamp locally. Patient card photos remain local by policy. No comprehensive network egress audit or clinical validation is claimed. Raw device logs and private development history are excluded from this release.
