"""Score an alignment run against the Whisper reference: word- and sentence-start agreement.

Words are matched across the two sequences per audio file with difflib; only words inside a
matching run of >= 3 words count, so a coincidental match never contributes an error.
"""

import argparse
import json
import statistics
from difflib import SequenceMatcher

from align import norm_words


def pct(xs, p):
    xs = sorted(xs)
    return xs[min(len(xs) - 1, int(p * len(xs)))] if xs else float("nan")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--align", required=True)
    ap.add_argument("--whisper", required=True)
    ap.add_argument("--conf", type=float, default=0.5)
    a = ap.parse_args()
    ref = {}
    for line in open(a.whisper):
        r = json.loads(line)
        ws = []
        for w in r["words"]:
            for t in norm_words(w["w"]):
                ws.append((t, w["s"]))
        ref[r["audio_idx"]] = ws
    ours = {}
    for line in open(a.align):
        s = json.loads(line)
        ours.setdefault(s["audio_idx"], []).append(s)

    word_err, sent_err, dropped = [], [], 0
    for ai, sents in ours.items():
        flat, sent_first = [], {}
        for si, s in enumerate(sents):
            if s["conf"] < a.conf:
                dropped += 1
                continue
            for wi, (w, t) in enumerate(zip(s["words"], s["word_starts"])):
                if wi == 0:
                    sent_first[len(flat)] = si
                flat.append((w, t))
        rw = ref.get(ai, [])
        sm = SequenceMatcher(None, [w for w, _ in flat], [w for w, _ in rw], autojunk=False)
        for blk in sm.get_matching_blocks():
            if blk.size < 3:
                continue
            for k in range(blk.size):
                ot, rt = flat[blk.a + k][1], rw[blk.b + k][1]
                if ot is None:
                    continue
                e = abs(ot - rt)
                word_err.append(e)
                if blk.a + k in sent_first:
                    sent_err.append(e)

    def summary(xs):
        return {"n": len(xs), "median": statistics.median(xs), "p90": pct(xs, 0.9), "p99": pct(xs, 0.99),
                "within_0.5s": sum(x <= 0.5 for x in xs) / len(xs), "within_1s": sum(x <= 1 for x in xs) / len(xs),
                "max": max(xs)}

    print(json.dumps({"words": summary(word_err), "sentence_starts": summary(sent_err),
                      "low_conf_sentences_dropped": dropped}, indent=1))


if __name__ == "__main__":
    main()
