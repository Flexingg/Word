#!/usr/bin/env bash
# Download Bible chapter audio (WAV-in-.mp3) and encode to Ogg Opus. Resumable.
# Usage: encode_opus.sh [jobs]   (default 4 parallel)
# Env: CHAPTERS (list file, default chapters.txt), BITRATE (default 32k), BASE_URL, LOCAL_SRC (reuse dir), PATH must include ffmpeg/ffprobe.
set -u
HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
export HERE SRC="$ROOT/audio-src" OUT="$ROOT/audio-opus" LOG="$ROOT/audio-opus/failures.log"
export BASE_URL="${BASE_URL:-https://pub-7ee87394d6934e9cad8cab2a142c6586.r2.dev}"
export LOCAL_SRC="${LOCAL_SRC:-/home/server1/Desktop/WordWideWeb/audio}"
export BITRATE="${BITRATE:-32k}"
export PATH="$HOME/.local/bin:$PATH"
JOBS="${1:-4}"
mkdir -p "$SRC" "$OUT"

dur() { ffprobe -v error -show_entries format=duration -of csv=p=0 "$1" 2>/dev/null; }

one() {
  line="$1"; book="${line%%|*}"; n="${line##*|}"
  base="${book// /_}_${n}"
  src="$SRC/$base.mp3"; wav="$SRC/$base.wav"; out="$OUT/$base.opus"
  # skip valid existing output (compared against the merged, full-length WAV)
  if [ -s "$out" ] && [ -s "$wav" ]; then
    a=$(dur "$wav"); b=$(dur "$out")
    [ -n "$a" ] && [ -n "$b" ] && awk -v a="$a" -v b="$b" 'BEGIN{d=a-b;if(d<0)d=-d;exit !(d<=0.5)}' && return 0
  fi
  # obtain source
  if [ ! -s "$src" ] || [ -z "$(dur "$src")" ]; then
    rm -f "$src"
    if [ -s "$LOCAL_SRC/$base.mp3" ] && [ -n "$(dur "$LOCAL_SRC/$base.mp3")" ]; then
      cp "$LOCAL_SRC/$base.mp3" "$src"
    else
      ok=0
      for t in 1 2 3; do
        if curl -sSf --retry 0 -o "$src.part" "$BASE_URL/$base.mp3" && [ -n "$(dur "$src.part")" ]; then
          mv "$src.part" "$src"; ok=1; break
        fi
        sleep $((t*2))
      done
      if [ $ok = 0 ]; then rm -f "$src.part"; echo "$(date +%T) DOWNLOAD_FAIL $base" >> "$LOG"; return 1; fi
    fi
  fi
  # The source is several WAVs glued together; players (and ffmpeg) stop after the first one.
  if ! python3 -I "$HERE/merge_wav.py" "$src" "$wav" >/dev/null 2>>"$LOG"; then
    echo "$(date +%T) MERGE_FAIL $base" >> "$LOG"; return 1
  fi
  rm -f "$out.tmp.opus"
  if ! ffmpeg -v error -y -i "$wav" -vn -map_metadata -1 -c:a libopus -b:a "$BITRATE" -vbr on \
      -application voip -ac 1 -metadata title="$book $n" -metadata album="Berean Standard Bible" \
      -metadata artist="Word" "$out.tmp.opus" 2>>"$LOG"; then
    rm -f "$out.tmp.opus"; echo "$(date +%T) ENCODE_FAIL $base" >> "$LOG"; return 1
  fi
  a=$(dur "$wav"); b=$(dur "$out.tmp.opus")
  if [ -n "$a" ] && [ -n "$b" ] && awk -v a="$a" -v b="$b" 'BEGIN{d=a-b;if(d<0)d=-d;exit !(d<=0.5)}'; then
    mv "$out.tmp.opus" "$out"; echo "ok $base"
  else
    rm -f "$out.tmp.opus"; echo "$(date +%T) DURATION_MISMATCH $base src=$a out=$b" >> "$LOG"; return 1
  fi
}
export -f one dur

tr '\n' '\0' < "${CHAPTERS:-$HERE/chapters.txt}" | xargs -0 -P "$JOBS" -I{} bash -c 'one "$1"' _ {}
python3 -I "$HERE/make_manifest.py" "$ROOT"
