"""Omnisync Phase 0 prototype: sentence-level forced alignment of an EPUB to its audiobook.

Pipeline (docs/specs/omnisync.md): EPUB spine text -> sentences -> per-chapter CTC emissions
(chunked) -> sliding-window forced alignment with star tokens -> sentence segments + confidence.

Prototype simplifications, called out in the results:
- text walk is lxml body text with whitespace collapsed, not the Rust epub_spine_stats walk;
- chapter windows come from matching TOC titles to audio file titles, one spine doc per chapter.
"""

import argparse
import json
import re
import resource
import subprocess
import sys
import time
import zipfile
from difflib import SequenceMatcher
from pathlib import Path

import lxml.etree as ET
import numpy as np
import lxml.html
import torch
import torchaudio
import torchaudio.functional as AF
from num2words import num2words

SR = 16000
FPS = 50  # wav2vec2 frame rate: one emission per 320 samples
NEMO = ("conformer", "citrinet")  # smaller NeMo BPE CTC models; frame rate comes from the export
ABBREV = {"mr": "mister", "mrs": "missus", "dr": "doctor", "st": "saint"}


# ---------- text ----------

def epub_chapters(epub_path):
    """Yield (spine_index, href, toc_title, text) for linear spine docs, in reading order."""
    z = zipfile.ZipFile(epub_path)
    ns = {"c": "urn:oasis:names:tc:opendocument:xmlns:container", "o": "http://www.idpf.org/2007/opf"}
    opf_path = ET.fromstring(z.read("META-INF/container.xml")).find(".//c:rootfile", ns).get("full-path")
    base = opf_path.rsplit("/", 1)[0] + "/" if "/" in opf_path else ""
    opf = ET.fromstring(z.read(opf_path))
    manifest = {i.get("id"): i for i in opf.iterfind(".//o:manifest/o:item", ns)}
    titles = {}
    ncx = next((i for i in manifest.values() if i.get("media-type") == "application/x-dtbncx+xml"), None)
    if ncx is not None:
        t = ET.fromstring(z.read(base + ncx.get("href")))
        n = {"n": "http://www.daisy.org/z3986/2005/ncx/"}
        for np_ in t.iterfind(".//n:navPoint", n):
            href = np_.find("n:content", n).get("src").split("#")[0]
            titles.setdefault(href, np_.find("n:navLabel/n:text", n).text or "")
    for idx, ref in enumerate(opf.iterfind(".//o:spine/o:itemref", ns)):
        if ref.get("linear") == "no":
            continue
        item = manifest[ref.get("idref")]
        if "html" not in item.get("media-type", "") or "nav" in (item.get("properties") or ""):
            continue
        href = item.get("href")
        root = lxml.html.fromstring(z.read(base + href))
        body = root.find(".//body")
        text = " ".join((body if body is not None else root).text_content().split())
        yield idx, href, titles.get(href, ""), text


def norm_title(s):
    return re.sub(r"[^a-z0-9 ]", "", s.lower().replace("’", "'")).strip()


_ABBR = re.compile(r"(?:\b(?:Mr|Mrs|Ms|Dr|St|Jr|Sr|Mt|No|vs|etc|i\.e|e\.g)|\b[A-Z])\.$")
_END = re.compile(r"[.!?]+[\"”’)\]]*(?=\s+[\"“‘(\[]?[A-Z0-9])")
_SOFT = re.compile(r"[;:—–]|,(?=\s)")
MAX_WORDS = 40


def segments(text):
    """Sentence-ish (start, end) char spans: split at sentence ends, then cap long ones at clause marks.

    Hand-rolled on purpose: pysbd returned an 898-word "sentence" for curly-quoted dialogue.
    """
    spans, start = [], 0
    for m in _END.finditer(text):
        if _ABBR.search(text[start:m.start() + 1]):
            continue
        spans.append((start, m.end()))
        start = m.end()
    spans.append((start, len(text)))
    out = []
    for a, b in spans:
        out.extend(_cap(text, a, b))
    return [(a, b) for a, b in out if text[a:b].strip()]


def _cap(text, a, b):
    if len(text[a:b].split()) <= MAX_WORDS:
        return [(a, b)]
    mid = (a + b) // 2
    cuts = [a + m.end() for m in _SOFT.finditer(text[a:b])]
    cuts = [c for c in cuts if a < c < b] or [text.rfind(" ", a, mid) + 1 or mid]
    c = min(cuts, key=lambda c: abs(c - mid))
    return _cap(text, a, c) + _cap(text, c, b)


def norm_words(s):
    s = s.replace("’", "'").replace("‘", "'").lower()
    s = re.sub(r"\d+", lambda m: " " + num2words(int(m.group())) + " ", s)
    s = re.sub(r"[^a-z' ]", " ", s)
    out = []
    for w in s.split():
        w = w.strip("'")
        if w:
            out.extend(ABBREV.get(w, w).split())
    return out


# ---------- audio / model ----------

def load_audio(path):
    raw = subprocess.run(
        ["ffmpeg", "-v", "quiet", "-i", str(path), "-ac", "1", "-ar", str(SR), "-f", "f32le", "-"],
        check=True, capture_output=True,
    ).stdout
    return torch.frombuffer(bytearray(raw), dtype=torch.float32)


class Model:
    def __init__(self, name, onnx_path=None, threads=4):
        self.name = name
        self.ort = None
        self.fps = FPS
        if name in NEMO:
            self._init_nemo(onnx_path, threads)
            return
        if onnx_path:  # same w2v weights, run through ONNX Runtime (what the Rust port would use)
            import onnxruntime as ort
            so = ort.SessionOptions()
            so.intra_op_num_threads = threads
            self.ort = ort.InferenceSession(onnx_path, so, providers=["CPUExecutionProvider"])
        if name == "mms":
            b = torchaudio.pipelines.MMS_FA
            self.net = b.get_model(with_star=True)  # outputs log-probs, star appended
            self.dict = b.get_dict(star="*")
            self.word_sep = None
            self.logsoftmax = False
        else:
            b = torchaudio.pipelines.WAV2VEC2_ASR_BASE_960H
            self.net = None if self.ort is not None else b.get_model()  # keep RSS honest under ONNX
            labels = b.get_labels()
            self.dict = {c.lower(): i for i, c in enumerate(labels)}
            self.dict["*"] = len(labels)  # star appended by hand, same as MMS_FA (log-prob 0)
            self.word_sep = self.dict["|"]
            self.logsoftmax = True
        if self.net is not None:
            self.net.eval()
        self.star = self.dict["*"]
        self.star_logp = 0.0

    def _init_nemo(self, model_dir, threads):
        """NeMo BPE CTC model exported to ONNX (sherpa-onnx layout: model.onnx + tokens.txt)."""
        import onnxruntime as ort
        d = Path(model_dir)
        so = ort.SessionOptions()
        so.intra_op_num_threads = threads
        self.ort = ort.InferenceSession(str(d / "model.onnx"), so, providers=["CPUExecutionProvider"])
        self.net = None
        meta = self.ort.get_modelmeta().custom_metadata_map
        self.fps = 100 / int(meta["subsampling_factor"])  # 25 or 12.5
        pieces = [l.rsplit(" ", 1)[0] for l in open(d / "tokens.txt", encoding="utf-8")]
        # Blank is the model's last column; move it to column 0 so the aligner's blank=0 holds.
        self.dict = {p: i + 1 for i, p in enumerate(pieces[:-1])}
        self.dict["*"] = len(pieces)
        self.star, self.star_logp, self.word_sep, self.logsoftmax = self.dict["*"], 0.0, None, False
        self.maxlen = max(len(p) for p in self.dict)

    def _bpe(self, word):
        """Greedy longest-match BPE (no sentencepiece model ships with the export)."""
        out, i, first = [], 0, True
        while i < len(word):
            for j in range(min(len(word), i + self.maxlen), i, -1):
                piece = ("\u2581" if first else "") + word[i:j]
                if piece in self.dict:
                    out.append(self.dict[piece])
                    i, first = j, False
                    break
            else:
                if first and "\u2581" in self.dict:
                    out.append(self.dict["\u2581"])
                    first = False
                else:
                    i += 1  # character the vocabulary lacks
        return out

    def tokens(self, words):
        if self.name in NEMO:
            return [t for w in words for t in self._bpe(w)]
        out = []
        for k, w in enumerate(words):
            if k and self.word_sep is not None:
                out.append(self.word_sep)
            out.extend(self.dict[c] for c in w if c in self.dict and c not in "*-|")
        return out

    @torch.inference_mode()
    def emissions(self, wav, chunk_s=30, ctx_s=2):
        chunk, ctx = chunk_s * SR, ctx_s * SR
        cf, xf = chunk // 320, ctx // 320
        if self.name in NEMO:
            return self._nemo_emissions(wav, chunk_s, ctx_s)
        outs = []
        for s in range(0, len(wav), chunk):
            lo, hi = max(0, s - ctx), min(len(wav), s + chunk + ctx)
            seg = wav[lo:hi]
            if len(seg) < 800:
                break
            if self.ort is not None:
                em = torch.from_numpy(self.ort.run(None, {"wav": seg[None].numpy()})[0][0])
            else:
                em, _ = self.net(seg[None])
                em = em[0]
            if self.logsoftmax:
                em = torch.log_softmax(em, -1)
                em = torch.cat([em, torch.zeros(em.size(0), 1)], -1)
            off = (s - lo) // 320
            outs.append(em[off: off + cf])
        em = torch.cat(outs)
        # The star must cost something: at log-prob 0 it beats every real token, so the search parks in
        # it and squeezes the text. A flat penalty makes it absorb only audio the text can't explain.
        em[:, self.star] = self.star_logp
        return em


    def _nemo_emissions(self, wav, chunk_s, ctx_s):
        chunk, ctx = chunk_s * SR, ctx_s * SR
        cf = int(chunk_s * self.fps)
        outs = []
        for s in range(0, len(wav), chunk):
            lo, hi = max(0, s - ctx), min(len(wav), s + chunk + ctx)
            seg = wav[lo:hi]
            if len(seg) < 1600:
                break
            # Kaldi fbank + per-utterance per-feature normalisation, as sherpa-onnx feeds NeMo CTC models.
            f = torchaudio.compliance.kaldi.fbank(seg[None] * 32768, num_mel_bins=80, dither=0.0,
                                                  snip_edges=False, sample_frequency=SR)
            f = (f - f.mean(0, keepdim=True)) / (f.std(0, unbiased=False, keepdim=True) + 1e-5)
            x = f.T[None].numpy().astype(np.float32)
            lp = torch.from_numpy(self.ort.run(None, {"audio_signal": x, "length": np.array([x.shape[2]])})[0][0])
            lp = torch.cat([lp[:, -1:], lp[:, :-1], torch.zeros(lp.size(0), 1)], -1)
            off = int(round((s - lo) * self.fps / SR))
            outs.append(lp[off: off + cf])
        em = torch.cat(outs)
        em[:, self.star] = self.star_logp
        return em


# ---------- alignment ----------

class Span:
    __slots__ = ("start", "end", "score")

    def __init__(self, start, end, score):
        self.start, self.end, self.score = start, end, score


def viterbi_free_end(em, targets, stars=(), skip_penalty=None, max_skip=6, blank=0):
    """CTC Viterbi over [blank, t0, blank, t1, ..., blank] that may stop at any state on the last frame.

    The free end lets a window hold more text than audio. Skip arcs (star -> a later star, at
    skip_penalty per sentence) let text with no audio be jumped instead of smeared over real speech.
    Returns (one Span or None per target, final target index reached, backpointer cells).
    """
    T, L = em.shape[0], len(targets)
    ext = np.zeros(2 * L + 1, dtype=np.int64)
    ext[1::2] = targets
    S = len(ext)
    allow2 = np.zeros(S, dtype=bool)
    allow2[3::2] = ext[3::2] != ext[1:-2:2]  # skip the blank between two different tokens
    neg = np.float32(-1e30)
    dp = np.full(S, neg, dtype=np.float32)
    dp[0], dp[1] = em[0, ext[0]], em[0, ext[1]]
    bp = np.zeros((T, S), dtype=np.int16)
    star_states = np.array([2 * k + 1 for k in stars], dtype=np.int64)
    skip = skip_penalty is not None and len(star_states) > 1
    c1, c2 = np.full(S, neg, dtype=np.float32), np.full(S, neg, dtype=np.float32)
    for t in range(1, T):
        c1[1:] = dp[:-1]
        c2[2:] = np.where(allow2[2:], dp[:-2], neg)
        b = np.zeros(S, dtype=np.int16)
        best = dp.copy()
        m = c1 > best
        best[m], b[m] = c1[m], 1
        m = c2 > best
        best[m], b[m] = c2[m], 2
        if skip:
            sd = dp[star_states]
            for k in range(1, min(max_skip, len(star_states) - 1) + 1):
                cand = sd[:-k] - skip_penalty * k
                tgt = star_states[k:]
                up = cand > best[tgt]
                best[tgt[up]] = cand[up]
                b[tgt[up]] = (star_states[k:] - star_states[:-k])[up]
        dp = best + em[t, ext]
        bp[t] = b
    s = int(np.argmax(dp))
    reached = (s - 1) // 2
    path = np.empty(T, dtype=np.int64)
    for t in range(T - 1, -1, -1):
        path[t] = s
        s -= int(bp[t, s])
    spans = [None] * L
    probs = np.exp(em[np.arange(T), ext[path]])
    t = 0
    while t < T:
        st = path[t]
        u = t
        while u < T and path[u] == st:
            u += 1
        if st % 2 == 1:
            spans[st // 2] = Span(t, u, float(probs[t:u].mean()))
        t = u
    return spans, reached, T * S


def align_chapter(model, em, sents, win_s=90, margin_s=15, slack=1.5, skip_penalty=None):
    """Sliding-window alignment. Returns per-sentence (start_f, end_f, conf, word_starts) or None."""
    emn = em.numpy()
    T = emn.shape[0]
    toks = [model.tokens(s["words"]) for s in sents]
    rate = sum(len(t) for t in toks) / max(T, 1)
    win, margin = int(win_s * model.fps), int(margin_s * model.fps)
    res = [None] * len(sents)
    i, f0, peak_cells = 0, 0, 0
    while i < len(sents) and f0 < T:
        last = f0 + win >= T
        f1 = T if last else f0 + win
        j, budget, used = i, (f1 - f0) * rate * slack, 0
        while j < len(sents) and used < budget:
            used += len(toks[j])
            j += 1
        targets, owner, last_tgt = [model.star], [-1], {}
        for k in range(i, j):
            targets += toks[k] + [model.star]
            owner += [k] * len(toks[k]) + [-1]
            last_tgt[k] = len(targets) - 2
        stars = [n for n, o in enumerate(owner) if o < 0]
        spans, reached, cells = viterbi_free_end(emn[f0:f1], targets, stars, skip_penalty)
        peak_cells = max(peak_cells, cells)
        per = {}
        for sp, k in zip(spans, owner):
            if k >= 0:
                per.setdefault(k, []).append(sp)
        committed = []
        for k in range(i, j):
            sps = per.get(k, [])
            if k in last_tgt and last_tgt[k] > reached:
                break  # the path ran out of audio inside this sentence
            if not sps or any(sp is None for sp in sps):
                continue  # skipped: text the audio doesn't contain
            start, end = f0 + sps[0].start, f0 + sps[-1].end
            if not last and end >= f1 - margin and committed:
                break
            n = sum(sp.end - sp.start for sp in sps)
            conf = sum(sp.score * (sp.end - sp.start) for sp in sps) / max(1, n)
            res[k] = (start, end, conf, _word_starts(model, sents[k]["words"], sps, f0))
            committed.append((k, end))
        if last:
            break
        if not committed:  # nothing of the text in this audio: slide past it
            f0 += win - margin
            continue
        i, f0 = committed[-1][0] + 1, committed[-1][1]
    return res, peak_cells


def _word_starts(model, words, spans, f0):
    out, pos = [], 0
    for w in words:
        n = len(model.tokens([w]))
        if n == 0:
            out.append(None)
            continue
        out.append(f0 + spans[pos].start if pos < len(spans) else None)
        pos += n + (1 if model.word_sep is not None else 0)
    return out


# ---------- driver ----------

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--epub", required=True)
    ap.add_argument("--audio", nargs="+", required=True, help="chapter files in order")
    ap.add_argument("--titles", required=True, help="text file: one audio title per line, same order")
    ap.add_argument("--model", choices=["mms", "w2v", *NEMO], default="w2v")
    ap.add_argument("--threads", type=int, default=8)
    ap.add_argument("--onnx", help="w2v: run from this ONNX file instead of PyTorch; conformer/citrinet: model dir")
    ap.add_argument("--conf", type=float, default=0.5)
    ap.add_argument("--cache", help="emission cache dir, for parameter sweeps")
    ap.add_argument("--skip", type=float, default=None, help="skip-arc penalty per sentence (off if unset)")
    ap.add_argument("--star", type=float, default=-3.0, help="star token log-prob per frame")
    ap.add_argument("--perturb", action="store_true",
                    help="mismatch probe: insert 5 foreign sentences mid file 2, delete 5 sentences mid file 4")
    ap.add_argument("--out", required=True)
    a = ap.parse_args()
    torch.set_num_threads(a.threads)
    t_all = time.perf_counter()

    chapters = list(epub_chapters(a.epub))
    audio_titles = [l.strip() for l in open(a.titles) if l.strip()]
    pairs = []  # (audio_idx, chapter) matched by title, in order
    ci = 0
    for ai, at in enumerate(audio_titles):
        best = max(range(ci, len(chapters)),
                   key=lambda c: SequenceMatcher(None, norm_title(at), norm_title(chapters[c][2])).ratio())
        pairs.append((ai, chapters[best]))
        ci = best + 1
    unmatched = [c for c in chapters if c not in [p[1] for p in pairs]]

    t0 = time.perf_counter()
    model = Model(a.model, a.onnx, a.threads)
    t_load = time.perf_counter() - t0
    model.star_logp = a.star
    out = open(a.out, "w")
    stats = {"model": a.model + (" onnx:" + Path(a.onnx).name if a.onnx else ""), "threads": a.threads, "star": a.star, "skip": a.skip, "chapters": [], "load_s": t_load,
             "unmatched_spine": [(c[0], c[2] or c[1], len(c[3])) for c in unmatched]}
    offset = 0.0

    def sentences(text):
        out = []
        for a0, b0 in segments(text):
            words = norm_words(text[a0:b0])
            if words:
                out.append({"start": a0, "end": b0, "words": words, "text": text[a0:b0].strip()})
        return out

    for ai, (sidx, href, title, text) in pairs:
        sents = sentences(text)
        if a.perturb and ai == 1:  # text with no audio: 5 sentences from the last chapter
            donor = [dict(s, injected=True) for s in sentences(pairs[-1][1][3])[40:45]]
            mid = len(sents) // 2
            sents = sents[:mid] + donor + sents[mid:]
        if a.perturb and ai == 3:  # audio with no text: 5 narrated sentences removed
            mid = len(sents) // 2
            stats.setdefault("deleted", []).extend(s["text"][:60] for s in sents[mid:mid + 5])
            sents = sents[:mid] + sents[mid + 5:]
        t0 = time.perf_counter()
        wav = load_audio(a.audio[ai])
        t_dec = time.perf_counter() - t0
        t0 = time.perf_counter()
        cache = Path(a.cache) / f"{a.model}{'-onnx' if a.onnx else ''}-{Path(a.audio[ai]).stem}.pt" if a.cache else None
        if cache and cache.exists():  # tuning runs only; timed runs never pass --cache
            em = torch.load(cache)
            em[:, model.star] = model.star_logp
        else:
            em = model.emissions(wav)
            if cache:
                torch.save(em, cache)
        t_em = time.perf_counter() - t0
        t0 = time.perf_counter()
        res, cells = align_chapter(model, em, sents, skip_penalty=a.skip)
        t_al = time.perf_counter() - t0
        dur = len(wav) / SR
        tot = sum(s["end"] - s["start"] for s in sents)
        good = sum(s["end"] - s["start"] for s, r in zip(sents, res) if r and r[2] >= a.conf)
        for s, r in zip(sents, res):
            if r is None:
                continue
            out.write(json.dumps({
                "audio_idx": ai, "spine_index": sidx, "char_start": s["start"], "char_end": s["end"],
                "start": r[0] / model.fps, "end": r[1] / model.fps, "global_start": offset + r[0] / model.fps,
                "conf": round(r[2], 4), "words": s["words"],
                "word_starts": [None if w is None else w / model.fps for w in r[3]], "text": s["text"][:80],
                "injected": s.get("injected", False),
            }) + "\n")
        T = em.size(0)
        naive = T * (2 * sum(len(model.tokens(s["words"])) + 1 for s in sents) + 1)
        stats["chapters"].append({
            "audio_idx": ai, "title": title, "audio_s": dur, "sentences": len(sents),
            "aligned": sum(1 for r in res if r), "coverage": good / tot if tot else 0,
            "decode_s": t_dec, "emission_s": t_em, "align_s": t_al,
            "window_peak_mb": cells / 1e6, "naive_chapter_mb": naive / 1e6,
        })
        print(f"[{a.model}/{a.threads}t] ch{ai+1} {title[:30]:30s} audio {dur/60:5.1f}m "
              f"em {t_em:6.1f}s align {t_al:5.1f}s cov {good/tot:.1%}", file=sys.stderr, flush=True)
        offset += dur
    stats["total_s"] = time.perf_counter() - t_all
    stats["audio_s"] = offset
    stats["peak_rss_mb"] = resource.getrusage(resource.RUSAGE_SELF).ru_maxrss / 1024
    json.dump(stats, open(a.out + ".stats.json", "w"), indent=1)
    print(json.dumps({k: v for k, v in stats.items() if k != "chapters"}), file=sys.stderr)


if __name__ == "__main__":
    main()
