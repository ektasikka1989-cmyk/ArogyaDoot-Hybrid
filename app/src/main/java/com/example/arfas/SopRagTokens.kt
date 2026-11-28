package com.example.arfas

/**
 * Ask SOP only: conservative prompt-size estimate used to keep the answer allowance inside the context window
 * (calibrated on the Gemma 3n E2B tokenizer: KB pages English 4.79, Hindi 3.84 characters per token).
 */
internal object SopRagTokens {
    /** Conservative: 4 ASCII characters or 3 other characters per token, plus a small margin. */
    fun estimate(text: String): Int {
        var ascii = 0
        var other = 0
        for (c in text) if (c.code < 128) ascii++ else other++
        return (ascii + 3) / 4 + (other + 2) / 3 + 8
    }
}
