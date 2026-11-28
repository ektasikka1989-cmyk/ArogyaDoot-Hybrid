# Demo media (owner to provide)

The Batch 5 demo reads these files when they exist, and labels the fallback
honestly when they don't. Nothing here is needed to compile.

- `note_en.wav` — ~20 s English recording of the ASHA-style visit note
  (same facts as `ArogyaDemoScript.NOTE_EN`). WAV: 16-bit PCM or float32,
  mono or stereo, any sample rate, up to 60 s. The demo decodes it to 16 kHz
  and feeds it straight into the real speech-to-text (Whisper offline,
  Muse Voice Transcribe online, in Settings order).
- `note_hi.wav` — same note in Hindi (facts as `NOTE_HI`).
- `ors.jpg` — sample photo of ORS sachets laid out separately on a plain
  cloth, for the SAM 3.1 drug-kit scene (online + Meta key only).

Missing files: the voice scene uses the typed note labelled
"typed note (no recording)"; the SAM scene is skipped with an honest card.


## Recorded voice notes (24 Nov 2026)
The guided demo plays these when present (16-bit PCM WAV, mono, any sample rate). Read the text of the matching note in `ArogyaDemoScript.kt`.

| File | Story | Text |
|---|---|---|
| note_w1_en.wav / note_w1_hi.wav | 1. New pregnancy (Sarita) | NOTE_W1_EN / NOTE_W1_HI |
| note_en.wav / note_hi.wav | 2. Newborn day 7 (Neha's baby) | NOTE_EN / NOTE_HI |
| note_w3_en.wav / note_w3_hi.wav | 3. Sick child (Rohan) | NOTE_W3_EN / NOTE_W3_HI |

Without a file, a sample computer voice is used and labelled; if speech-to-text mishears it, the written note is shown, labelled.
