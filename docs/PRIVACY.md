# Privacy and responsible evaluation

Use synthetic records and non-identifying questions. This prototype has not undergone independent privacy or clinical certification.

| Data | Intended handling in tagged build |
|---|---|
| Patient cards and reviewed attachments | Local-only inference in principal workflows |
| General guideline questions | Local or cloud according to routing policy |
| Eligible visit notes | Best-effort masked cloud copy; full note for local inference |
| Medicine-label images | May be processed in cloud; avoid images containing people, prescriptions or identifiers |
| Registers, visits and stored visit attachments | Android Keystore-backed AES-GCM |
| Ask SOP history | App-private SharedPreferences, not explicitly encrypted by this store |
| Original PDFs | Initial download may require connectivity |

Known names and patterns are masked; unknown names, spelling/case variations, addresses and contextual identifiers can remain. This is not guaranteed anonymization. Legacy code remains; comprehensive egress verification is pending. Debug App Check is not production attestation. Actual console configuration and judge access are not independently verified. Never publish tokens, credentials or patient-bearing logs.

See [routing](../app/src/main/java/com/example/arfas/ArogyaHybridPolicy.kt), [masking](../app/src/main/java/com/example/arfas/ArogyaOnlinePolicy.kt), [photo routing](../app/src/main/java/com/example/arfas/ArogyaPhotoVision.kt), [history](../app/src/main/java/com/example/arfas/ArogyaSopHistoryStore.kt), [visit storage](../app/src/main/java/com/example/arfas/ArogyaVisitRepository.kt) and [clinical review draft](clinical_review/antenatal_danger_signs_DRAFT.md).