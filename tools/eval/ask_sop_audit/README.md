# Ask SOP retrieval and citation audit (27 Nov 2026)

Uses the app's own models from `app/src/main/assets` (multilingual-e5-small, mmarco-mMiniLMv2 re-ranker) and the guide
database. Needs Python 3.10+, `numpy`, `onnxruntime`, `tokenizers`. Work files go to `~/ask_sop_audit_work`
(set `AUDIT_WORK` to change). Long steps save their progress: run them again until they finish.

## Retrieval: current (E5 only) vs hybrid (E5 + BM25, RRF)
    python emb.py run            # E5 query vectors for all question sets (original + concerns)
    python pools.py s            # candidate pools per question, planner-style concerns  (pools.py = verbose rewrites)
    python bg.py pools_s.json    # re-ranker scores, repeat until "0" pairs left
    set POOLS=pools_s.json & python score.py         # table: cov/all/strict/precision at 3 and 6
    python miss.py               # questions whose expected topics are missing, per variant
`strict` = every expected topic is in a passage that is also about the question's subject (subject-aware coverage).

## Citation evaluation

Earlier Gemma experiments are historical, not Gemini results. The earlier standalone Gemma runner is not included in this snapshot. Capture actual Gemini responses on the current APK using synthetic questions; assess cited statements against retrieved passages, record model, latency, correctness and failures. See [test evidence](../../../docs/TEST_RESULTS.md).
