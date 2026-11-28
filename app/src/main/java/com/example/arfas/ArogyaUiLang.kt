package com.example.arfas

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

/**
 * 24 Nov 2026 (project owner: the whole app in English or Hindi, chosen by the worker). One language choice for every
 * screen: reading it inside a screen makes that screen redraw as soon as the choice changes (Settings or the visit
 * screen's switch). Stored in the same place as before (ArogyaLang), so the choice survives restarts.
 */
object ArogyaUiLang {
    private var state by mutableStateOf<Boolean?>(null)

    fun hindi(c: Context): Boolean = state ?: ArogyaLang.uiHindi(c).also { state = it }

    fun set(c: Context, hindi: Boolean) {
        ArogyaLang.setUiHindi(c, hindi)
        state = hindi
    }
}

/** English or Hindi text by the app's language choice. */
@Composable
fun uiTr(en: String, hi: String): String = if (ArogyaUiLang.hindi(LocalContext.current)) hi else en
