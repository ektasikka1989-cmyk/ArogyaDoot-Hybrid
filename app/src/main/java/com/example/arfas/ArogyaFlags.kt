package com.example.arfas

/**
 * Switches for every answer-quality and speed change (Batch 2+). Each defaults ON;
 * the final benchmark can turn any one off to isolate a regression. Runtime vars
 * (not Settings) so tests and the demo can flip them without touching user prefs.
 */
object ArogyaFlags {
    /** BuildHybridAI 2026 competition build: every AI request goes to Firebase AI Logic (Gemini Nano on the phone, Gemini
     *  in the cloud). Gemma 3n and Groq are never used, not even as a silent fallback: if Firebase is not configured or
     *  Gemini cannot answer, the feature says so (the original ArogyaDoot keeps Gemma and Groq). */
    @Volatile var googleHybrid: Boolean = true

    /** Source-first Ask SOP; false restores the legacy answer-first screen for rollback. */
    @Volatile var sopSourceNavigator: Boolean = true

    // Batch 2 answer quality.
    @Volatile var r1WideEvidence = true      // R1 window shaping (else legacy shaping)
    /** Evidence size: 0 = 4 x 900 (legacy), 1 = 6 x 1100 (R1), 2 = 5 x 900 (candidate). */
    @Volatile var r1Profile = 1
    @Volatile var r2LengthPrompt = true      // type-aware COMPLETE_ANSWER (else legacy line)
    @Volatile var r9NewDatabase = true       // v2 guide DB: precedence + URLs (else old file)
    @Volatile var r8GuidelineOnly = true     // Ask SOP: not-in-guides -> ANM message (R8)
    @Volatile var r7SourceLine = true        // answers end with "Source: title, page N" (R7)
    @Volatile var doseAgeMatch = true        // dose answers must match the asked age group
    @Volatile var guideWordWeights = true    // 9 Nov: sentence picking weighs words by how rare they are in the installed guide (no word list)
    @Volatile var rewriteEveryQuestion = true // 9 Nov: Gemma restates every question in clear English (one search per problem) before searching
    @Volatile var doseTable = false          // 9 Nov: dose answers checked against a typed-in copy of the guide's age dose table (caution only). Off: no fixed lists; on after ANM review if wanted
    @Volatile var perConcernSearch = true    // 9 Nov: a problem the on-device model named that the evidence misses gets more evidence (no word lists)
    @Volatile var rerankFocus = true         // 9 Nov (AE): long passages are re-ranked on the sentences that answer the question (re-ranker reads ~1,000 chars)
    @Volatile var englishLayTerms = true     // 9 Nov: English lay terms ("loose motion" → diarrhoea). Used ONLY when no model could rewrite the question (safety net)
    @Volatile var hindiRewrite = true        // Hindi->English search rewrite, answer stays Hindi
    @Volatile var r3Salvage = true           // drop only the unsupported sentence (R3-lite)
    @Volatile var coverageFuzzy = true       // typo-tolerant coverage warning (§4 fix)
    // Batch 3 cloud.
    @Volatile var r10WideCloud = true        // Cloud first uses the 12 x 1600 set (else narrow)
    @Volatile var r11LowReasoning = true     // Spark KB answers: minimal reasoning + type-fit ceiling
    // Ask SOP conversation (item 1): follow-ups carry the last 2 exchanges.
    /** 29 Nov 2026: Ask SOP answers a question with 2-3 problems one problem at a time (hybrid build). OFF by default:
     *  measured on 50 laptop questions (tools/eval/hybrid_sop/e2e) it answered fewer correctly (38%) than one answer. */
    @Volatile var sopPerProblem = false
    /** 29 Nov 2026: Ask SOP writes ONE answer from the whole 6-passage re-ranker shortlist, without the picking call
     *  (hybrid build). Measured on the same 50 questions: 62% correct vs 42% with the pick of 3 (multi-problem 58% vs 33%),
     *  and one model call fewer. The largest prompt is about 2,550 of Gemini Nano's 4,000 tokens. */
    @Volatile var sopAnswerFromShortlist = true
    /** 29 Nov 2026 (project owner: a better prompt for Nano): Ask SOP's answer prompt V2 (SopRagAnswer.INSTRUCTIONS_V2):
     *  plainer steps, explicit format, answer language named by the app. Measured on the 50 laptop questions:
     *  Hindi questions answered in Hindi 12/15 (was 1/15), no-answer 1 (was 5), wrong or no answer 4 (was 9). */
    @Volatile var sopPromptV2 = true
    /** 29 Nov 2026 (project owner: "REFER TODAY shows up too often"): with prompt V2 the model also writes SICK NOW: YES/NO
     *  (does her question describe a patient with a problem now?); REFER TODAY on a SICK NOW: NO question is shown as
     *  Information (SopRagAnswer.SICK_FIRST_FORMAT).
     *  30 Nov 2026 (acceptance review): OFF by default. Re-measured on the same 50 questions: with the check on, emergencies
     *  labelled REFER TODAY fell from 17/17 to 15/17 (H13 lethargic child, R14 ruptured membranes with fever), and the
     *  SICK NO override itself never fired (no question got SICK NO with REFER); the fall on information questions
     *  (6/20 -> 0/20) came from the changed prompt, not from the rule. Off = the exact prompt V2 path (17/17). The
     *  Advanced switch stays for testing. */
    @Volatile var sopSickCheck = false

    /** 30 Nov 2026: Ask SOP withholds a point whose cited page does not support it (SopCiteSupport, one re-ranker call; both builds). */
    @Volatile var sopCiteSupport = true
    /** 29 Nov 2026 (project owner: guide search felt slow): while the planner runs, the worker's own words are searched and
     *  their (question, passage) re-ranker pairs are read ahead (SopOnDeviceRag.prefetch). Same results, less waiting. */
    @Volatile var sopPrefetch = true
    @Volatile var sopFollowUpContext = true  // retrieval + answer context for evidence-gated follow-ups
    // Speed work.
    @Volatile var speedStreamCloud = true    // stream Spark drafts into the card while checking
    @Volatile var speedFastRerank = true     // fewer rerank candidates when the top is clearly ahead
    @Volatile var speedSkipSecondPass = true // skip the lexical retry when the first pass is confident
    @Volatile var speedWarmSearch = true     // warm E5 + reranker sessions at startup (else first-question cost)
    // Item 2 llama/RAG speed (defaults = current behaviour until the baseline is reported).
    @Volatile var llamaBatch2048 = false     // n_batch 2048 / n_ubatch 512 (else 512 / 512)
    @Volatile var llamaFlashAttn = false     // force flash attention on (else llama.cpp AUTO)
    @Volatile var salvageBeforeRecovery = false // R3-lite salvage before the recovery regeneration
    // 8 Nov 2026 answer fixes (docs/ANSWER_FAILURE_RCA_20261108.md).
    @Volatile var loopKeepBefore = true      // decoder loop: keep the text before the loop (else discard + regenerate)
    @Volatile var pickPassages = false       // 12 Nov (BA): off — the laptop scorecard showed the 2B model's choice drops the right passage (malaria, fits in pregnancy)
    @Volatile var formRowsOff = true         // 12 Nov (BA): form/checklist rows (Yes/No grids) are never key facts
    @Volatile var guideFirst = true          // 12 Nov (BA): offline answer shows the guide's own passage (with page) above the model's summary
    @Volatile var logEvidenceText = false    // 12 Nov (AV): set only during a question-file run: log the passages the model reads
    @Volatile var factPassagesOnly = true    // 12 Nov (AU): phone reads only the best passage + passages holding a key sentence
    @Volatile var dropFiller = true          // 12 Nov (AU): remove "This part is not covered…" padding and empty part labels
    @Volatile var rewriteTopic = true        // 11 Nov (AS): the rewrite names what a question describes ("tuberculosis"); searched as one more view
    @Volatile var negationFlipGuard = true   // drop an answer sentence that states what the evidence says "do not" do
    @Volatile var citeAllSupportingSources = true // sources = verified [S#] markers + passages the answer clearly used
    @Volatile var detailFreshSearch = true    // More detail: fresh search with 8 passages (else the cached 6-passage packet)
    @Volatile var checkOnlineChecks = true    // "Check online" answers: same checks/repairs as Cloud first (never discarded)
    @Volatile var kbGeneralAnswer = true      // guide not covering the question: a general answer, shown labelled "not from the guide"
    @Volatile var r8LabelledAnswer = true     // R8: show that answer under a clear "not from your guides" label (else only the ANM message)
    @Volatile var proofDeleteLowScore = false // KB_PROOF deletes low-score sentences (was true: cut paraphrased parts)
    @Volatile var liteRtGreedyTopK1 = true   // temperature 0 on Gemma/LiteRT-LM = topK 1, not a division by zero
    @Volatile var askNoCap = true            // Ask answers use the full ceiling (not the size estimate)
    @Volatile var babyAgeView = true         // baby/infant/child questions also search the age group's terms
}
