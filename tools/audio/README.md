# Bible audio -> Opus

`encode_opus.sh [jobs]` downloads each chapter from the R2 bucket (or reuses
`WordWideWeb/audio/`), encodes to mono Ogg Opus (libopus, VBR, `-application voip`,
32 kbps by default, override with `BITRATE=24k`), validates that output duration is
within 0.5 s of the source, and writes `audio-opus/{Book}_{n}.opus`.

- Chapter list: `chapters.txt` (`Book|n`, derived from `WordWideWeb/bibles/BSB`).
- Resumable: valid outputs are skipped; failures go to `audio-opus/failures.log`.
- Downloads retry 3 times. Sources land in `audio-src/` (gitignored).
- Finishes by running `make_manifest.py`, which writes `audio-opus/manifest.json`
  (`file, book, chapter, duration, bytes`).
- Requires ffmpeg/ffprobe with libopus on PATH (or in `~/.local/bin`).
- Nothing is uploaded; copy `audio-opus/*.opus` to R2 manually.

Note: the source ".mp3" files are actually 16 kHz mono PCM WAV (~256 kbps).

`make_manifest.py` also writes `tools/audio/manifest.json`. That copy is committed, and the app bundles it as `audio_manifest.json`; commit it again after re-encoding.

## Verse timings (`verse_timings.py` → `timings.json`)

Gives the start time of each verse in each chapter's audio, used for follow-along highlighting and tap-to-seek. No speech recognition is involved:

- **Anchors:** the TTS audio was generated in whole-verse chunks, and each chunk is one WAV segment. Every segment boundary is therefore an exact verse start.
- **Inside a segment:** dynamic programming assigns one detected pause (ffmpeg `silencedetect`) to each verse boundary. Verse durations should match the voice's steady pace (punctuation-weighted characters), and longer pauses are preferred.

`--validate` hides the internal anchors and predicts them from the whole chapter. Result over 692 anchors: median 0 s, p90 0 s, 93% within 1 s.

Format: `{"John_11": [start ms of verse 1, verse 2, ...]}`. Re-run it after re-encoding; it needs `audio-src/` (the original concatenated files plus the merged `.wav`).
