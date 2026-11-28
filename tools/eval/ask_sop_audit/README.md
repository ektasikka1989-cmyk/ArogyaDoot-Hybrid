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
`strict` = every expected topic is in a passage that is also about the question's subject (score_strict.py rule).

## Citations in Gemma answers
    python tools\eval\run_llm.py --model models\gemma-3n-E2B-it-int4.litertlm --prompts tools\eval\prompts_cite_ab.jsonl --out tools\eval\answers_cite_ab.jsonl
    python cite_score.py ..\answers_cite_ab.jsonl ..\prompts_cite_ab_meta.json
Variant `now` = the app's answer prompt today; `cite1` = rule 7 asks for one passage number per sentence and no
sentence that no passage says. A statement is a *wrong number* when another passage supports it clearly better
(re-ranker logit 3 higher) than the passage it cites. Relative rule only: Hindi statements score about 4 logits lower
than the same English statement, but the best passage stays the same (11 of 12 checked).
