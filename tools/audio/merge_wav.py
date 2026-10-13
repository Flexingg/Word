#!/usr/bin/env python3
"""Merge a file made of several WAV files glued end to end into one valid WAV.

WordWideWeb's chapter audio ("{Book}_{n}.mp3") is really a sequence of RIFF/WAVE files, one per TTS
chunk, concatenated byte-for-byte. Players honour only the first header, so they stop after the first
chunk (~3.5 min). This collects the PCM data of every segment (all must share one format) and writes a
single WAV.

Usage: merge_wav.py IN OUT   -> prints "segments=N seconds=S"
"""
import struct
import sys


def segments(buf):
    pos = 0
    while pos + 12 <= len(buf):
        if buf[pos:pos + 4] != b"RIFF" or buf[pos + 8:pos + 12] != b"WAVE":
            raise ValueError(f"expected RIFF/WAVE at byte {pos}")
        end = min(pos + 8 + struct.unpack("<I", buf[pos + 4:pos + 8])[0], len(buf))
        fmt, data, i = None, b"", pos + 12
        while i + 8 <= end:
            cid, size = buf[i:i + 4], struct.unpack("<I", buf[i + 4:i + 8])[0]
            body = buf[i + 8:min(i + 8 + size, end)]
            if cid == b"fmt ":
                fmt = body[:16]
            elif cid == b"data":
                data = body
            i += 8 + size + (size & 1)
        if fmt is None:
            raise ValueError(f"segment at byte {pos} has no fmt chunk")
        yield fmt, data
        pos = end


def main(src, dst):
    buf = open(src, "rb").read()
    segs = list(segments(buf))
    fmt = segs[0][0]
    if any(f != fmt for f, _ in segs):
        raise ValueError("segments have different audio formats")
    pcm = b"".join(d for _, d in segs)
    byte_rate = struct.unpack("<I", fmt[8:12])[0]
    with open(dst, "wb") as out:
        out.write(b"RIFF" + struct.pack("<I", 36 + len(pcm)) + b"WAVE")
        out.write(b"fmt " + struct.pack("<I", 16) + fmt)
        out.write(b"data" + struct.pack("<I", len(pcm)) + pcm)
    print(f"segments={len(segs)} seconds={len(pcm) / byte_rate:.3f}")


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
