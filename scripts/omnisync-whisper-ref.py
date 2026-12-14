"""Independent reference timings: faster-whisper word timestamps per audio file, plus its runtime.

Made the Omnisync fixtures' reference.jsonl (test_data/omnisync/README.md says how). Doubles as the cost comparison for transcribe-then-align (spec decision 3).
"""

import argparse
import json
import resource
import subprocess
import sys
import time

import numpy as np
from faster_whisper import WhisperModel


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--audio", nargs="+", required=True)
    ap.add_argument("--model", default="small.en")
    ap.add_argument("--threads", type=int, default=8)
    ap.add_argument("--out", required=True)
    a = ap.parse_args()
    t0 = time.perf_counter()
    m = WhisperModel(a.model, device="cpu", compute_type="int8", cpu_threads=a.threads)
    load = time.perf_counter() - t0
    out, per = open(a.out, "w"), []
    for ai, path in enumerate(a.audio):
        t0 = time.perf_counter()
        # Decode with ffmpeg ourselves: faster-whisper's PyAV path breaks on current av releases.
        raw = subprocess.run(["ffmpeg", "-v", "quiet", "-i", path, "-ac", "1", "-ar", "16000", "-f", "f32le", "-"],
                             check=True, capture_output=True).stdout
        segs, info = m.transcribe(np.frombuffer(raw, dtype=np.float32), language="en", word_timestamps=True, beam_size=5)
        words = [{"w": w.word, "s": w.start, "e": w.end} for s in segs for w in s.words]
        dt = time.perf_counter() - t0
        out.write(json.dumps({"audio_idx": ai, "words": words}) + "\n")
        per.append({"audio_idx": ai, "audio_s": info.duration, "wall_s": dt})
        print(f"[whisper {a.model}/{a.threads}t] file {ai+1} {info.duration/60:5.1f}m in {dt:6.1f}s",
              file=sys.stderr, flush=True)
    stats = {"model": a.model, "threads": a.threads, "load_s": load, "files": per,
             "audio_s": sum(p["audio_s"] for p in per), "wall_s": sum(p["wall_s"] for p in per),
             "peak_rss_mb": resource.getrusage(resource.RUSAGE_SELF).ru_maxrss / 1024}
    json.dump(stats, open(a.out + ".stats.json", "w"), indent=1)
    print(json.dumps({k: v for k, v in stats.items() if k != "files"}), file=sys.stderr)


if __name__ == "__main__":
    main()
