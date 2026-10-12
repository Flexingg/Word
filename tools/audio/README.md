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
