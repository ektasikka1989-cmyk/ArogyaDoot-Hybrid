# Guided demo media

Three synthetic workflows: new pregnancy, newborn day 7 and sick child. Optional recordings are used when present; fallback content is labelled. Competition generation uses Firebase AI Logic and offline speech recognition uses Whisper.

## Recorded voice notes (24 Nov 2026)
The guided demo plays these when present (16-bit PCM WAV, mono, any sample rate). Read the text of the matching note in `ArogyaDemoScript.kt`.

| File | Story | Text |
|---|---|---|
| note_w1_en.wav / note_w1_hi.wav | 1. New pregnancy (Sarita) | NOTE_W1_EN / NOTE_W1_HI |
| note_en.wav / note_hi.wav | 2. Newborn day 7 (Neha's baby) | NOTE_EN / NOTE_HI |
| note_w3_en.wav / note_w3_hi.wav | 3. Sick child (Rohan) | NOTE_W3_EN / NOTE_W3_HI |

Without a file, a sample computer voice is used and labelled; if speech-to-text mishears it, the written note is shown, labelled.
