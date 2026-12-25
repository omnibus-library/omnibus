"""Drive a running Omnibus server through Omnisync over REST and check what it maps.

Usage: omnisync-smoke.py <base url> <aligner manifest json> --reference <reference.jsonl>
           [--abridged <abridge.json> --cuts <cut plan> --full-reference <reference.jsonl>]

Run by scripts/omnisync-smoke.sh against a scratch server whose library is the
Jekyll & Hyde fixture, full or abridged, and whose aligner is the real
`omnisync` binary. It:

  1. registers the first account (the admin), turns Omnisync on and waits for
     the model to install;
  2. queues a map for the book's EPUB and audio and polls until it is ready:
     at or above 90% coverage for the full recording, abridged for the
     abridged one;
  3. links the formats, then for reference words asks the resume endpoint
     both ways:
       - audio -> ebook, at the word's reference time: the mapped place must
         be that word's place in the text, on the server's own ruler;
       - ebook -> audio, from the CFI just returned: the mapped time must be
         the reference time.
     The full recording's words are spread through every audio file; the
     abridged one's sit on both sides of each cut, and each must land within
     0.5 s. For the abridged recording, a reading position inside each cut
     large enough to hold one (a whole percent of the book) must map to the
     first matched word after the cut;
  4. removes the map and checks the same position now maps without
     `word_matched`.

The manifest (from the `omnisync_manifest` example) is only read for the
text ruler, to know where each reference word sits in the book.

Stdlib only. Exits non-zero on the first thing that falls short.
"""

import argparse
import json
import re
import statistics
import sys
import time
import urllib.error
import urllib.request

PARSER = argparse.ArgumentParser()
PARSER.add_argument("base")
PARSER.add_argument("manifest")
PARSER.add_argument("--reference", required=True)
PARSER.add_argument("--abridged", help="abridge.json from `omnisync abridge`")
PARSER.add_argument("--cuts", help="the cut plan the abridged recording was made with")
PARSER.add_argument("--full-reference", help="the full recording's reference, for the cut text")
ARGS = PARSER.parse_args()
BASE, MANIFEST = ARGS.base, ARGS.manifest

# A probe passes within these. The aligner itself lands about 1% of words more
# than half a second from Whisper's times, so a few probes may sit outside the
# tight bound; none may sit outside the loose one.
TIGHT_SECONDS, LOOSE_SECONDS, TIGHT_SHARE = 0.5, 2.0, 0.9
# How far, in characters, the mapped place may sit from the word (about four words).
TEXT_CHARS = 25
PROBES_PER_FILE = 3
PHRASE_WORDS = 6
MAX_PAUSE_SECONDS = 0.1
GENERATE_TIMEOUT_SECONDS = 20 * 60
# How far inside a cut's text a position must sit, in characters, to test it.
CUT_MARGIN_CHARS = 300

TOKEN = None


def fail(message):
    print(f"omnisync-smoke: FAIL: {message}", file=sys.stderr)
    sys.exit(1)


def call(method, path, body=None, expect=(200,)):
    data = None if body is None else json.dumps(body).encode()
    request = urllib.request.Request(BASE + path, method=method, data=data)
    request.add_header("Content-Type", "application/json")
    if TOKEN:
        request.add_header("Authorization", f"Bearer {TOKEN}")
    try:
        with urllib.request.urlopen(request) as response:
            status, raw = response.status, response.read()
    except urllib.error.HTTPError as error:
        status, raw = error.code, error.read()
    if status not in expect:
        fail(f"{method} {path} answered {status}: {raw[:300].decode(errors='replace')}")
    try:
        return json.loads(raw) if raw else None
    except json.JSONDecodeError:
        return None


def poll(what, seconds, check):
    deadline = time.monotonic() + seconds
    while True:
        result = check()
        if result is not None:
            return result
        if time.monotonic() > deadline:
            fail(f"timed out waiting for {what}")
        time.sleep(1)


def norm(word):
    return re.sub(r"[^a-z0-9]", "", word.lower())


def text_ruler():
    """Per spine index: characters before the document, and its words as (norm, offset)."""
    manifest = json.load(open(MANIFEST))
    before, docs = 0, {}
    for doc in sorted(manifest["documents"], key=lambda d: d["spine_index"]):
        words = [(norm(m.group()), m.start()) for m in re.finditer(r"\S+", doc["text"])]
        docs[doc["spine_index"]] = (before, [w for w in words if w[0]])
        before += len(doc["text"])
    return docs, before


def locate(phrase, docs):
    """The book-wide character offset of a phrase that occurs exactly once, else None."""
    hits = []
    for before, words in docs.values():
        keys = [w[0] for w in words]
        for i in range(len(keys) - len(phrase) + 1):
            if keys[i : i + len(phrase)] == phrase:
                hits.append(before + words[i][1])
    return hits[0] if len(hits) == 1 else None


def references(path):
    """Each reference file's words, by audio_idx: (norm, start, as spoken, end)."""
    out = {}
    for line in open(path):
        row = json.loads(line)
        words = [(norm(w["w"]), w["s"], w["w"].strip(), w["e"]) for w in row["words"]]
        out[row["audio_idx"]] = [w for w in words if w[0]]
    return out


def fluent(words, i):
    # After a pause Whisper puts a word's start early in the silence; use fluent speech.
    return i >= 1 and words[i][1] - words[i - 1][3] <= MAX_PAUSE_SECONDS


def phrase_at(words, i, docs):
    """The book offset of the phrase starting at word i, when it occurs once."""
    if i < 0 or i + PHRASE_WORDS > len(words):
        return None
    return locate([w[0] for w in words[i : i + PHRASE_WORDS]], docs)


def probe(words, i, offset, file, part_starts):
    label = " ".join(w[2] for w in words[i : i + PHRASE_WORDS])
    return (file, part_starts[file] + words[i][1], offset, label)


def probes(ref, docs, part_starts):
    """Reference words to test: (file, seconds on the whole timeline, book offset, words)."""
    out = []
    for file, words in sorted(ref.items()):
        for k in range(PROBES_PER_FILE):
            start = int(len(words) * (k + 1) / (PROBES_PER_FILE + 1))
            for i in range(max(start, 1), min(start + 200, len(words) - PHRASE_WORDS)):
                offset = phrase_at(words, i, docs) if fluent(words, i) else None
                if offset is not None:
                    out.append(probe(words, i, offset, file, part_starts))
                    break
    return out


def first_found(ref, file, indices, docs, part_starts):
    for i in indices:
        offset = phrase_at(ref[file], i, docs) if fluent(ref[file], i) else None
        if offset is not None:
            return probe(ref[file], i, offset, file, part_starts)
    return None


def cut_probes(ref, marks, docs, part_starts):
    """A reference word just before and just after each cut, by its mark."""
    out = []
    for mark in marks:
        file, words = mark["audio_idx"], ref[mark["audio_idx"]]
        k = next(i for i, w in enumerate(words) if w[1] >= mark["start"] - 1e-6)
        after = first_found(ref, file, range(k, min(k + 40, len(words))), docs, part_starts)
        if k > PHRASE_WORDS:
            before = first_found(ref, file, range(k - PHRASE_WORDS, max(k - 40, 0), -1),
                                 docs, part_starts)
        else:
            last = len(ref[file - 1]) - PHRASE_WORDS
            before = first_found(ref, file - 1, range(last, last - 40, -1), docs, part_starts)
        if before is None or after is None:
            fail(f"no reference words could be placed on both sides of the cut at {mark}")
        out += [before, after]
    return out


def first_offset(words, start, docs):
    """The offset of the first phrase found from word `start` on, within a few words."""
    for i in range(start, min(start + 10, len(words))):
        offset = phrase_at(words, i, docs)
        if offset is not None:
            return offset
    return None


def inside_cuts(full_ref, ref, marks, probes_after, docs, total_chars, part_starts):
    """Whole percents of the book inside a cut's text, each with where the
    first matched word after the cut may lie on the timeline: from the cut's
    first word to `probes_after`'s word for that cut, which is matched."""
    after = []
    for mark, probe_after in zip(marks, probes_after):
        words = ref[mark["audio_idx"]]
        k = next(i for i, w in enumerate(words) if w[1] >= mark["start"] - 1e-6)
        # Only the order in the text matters here, so a phrase a few words on will do.
        offset = first_offset(words, k, docs)
        if offset is None:
            fail(f"the first words after the cut at {mark} aren't in the text once")
        after.append((offset, part_starts[mark["audio_idx"]] + mark["start"], probe_after[1]))
    out = []
    for cut in json.load(open(ARGS.cuts))["cuts"]:
        words = full_ref[cut["file"]]
        a, b = cut.get("words") or (0, len(words))
        start = first_offset(words, a, docs)
        end = (first_offset(words, b, docs) if b < len(words)
               else first_offset(full_ref.get(cut["file"] + 1, []), 0, docs))
        if start is None:
            fail(f"the text of cut {cut} isn't in the book once")
        end = total_chars if end is None else end
        inside = [p for p in range(1, 100)
                  if start + CUT_MARGIN_CHARS < p / 100 * total_chars < end - CUT_MARGIN_CHARS]
        if inside:
            p = inside[len(inside) // 2]
            later = [a for a in after if a[0] > p / 100 * total_chars]
            if not later:
                fail(f"no cut ends after {p}% of the book")
            _, first, probed = min(later)
            out.append((p, first, probed, cut.get("note", "")[:40]))
    return out


def resume(uuid, target):
    path = f"/api/books/{uuid}/cross-format-resume?target={target}"
    answer = call("GET", path + ("&derive=cfi" if target == "epub" else ""))
    if answer.get("candidate") is None:
        fail(f"resume to {target} gave no candidate: {answer}")
    return answer["candidate"]


class Clock:
    """Strictly rising `client_updated_at` values, so each write is the newest."""

    def __init__(self, writes):
        self.at = int(time.time()) - 2 * writes

    def next(self):
        self.at += 1
        return self.at


def both_ways(uuid, audio_file_id, total_chars, clock, test):
    """Resume audio -> ebook at a reference word, then back; the two errors."""
    _, seconds, offset, label = test
    # Just inside the word, so a start a few hundredths late still names it.
    call("POST", "/api/progress", {
        "book_uuid": uuid, "format": "audio", "book_file_id": audio_file_id,
        "audio_position_seconds": seconds + 0.15, "client_updated_at": clock.next(),
    }, expect=(200, 204))
    to_text = resume(uuid, "epub")
    if not to_text.get("word_matched"):
        fail(f"audio -> ebook at {seconds:.1f} s wasn't word matched: {to_text}")
    call("POST", "/api/progress", {
        "book_uuid": uuid, "format": "epub", "epub_cfi": to_text["epub_cfi"],
        "progress_percent": to_text.get("percent"), "client_updated_at": clock.next(),
    }, expect=(200, 204))
    to_audio = resume(uuid, "audio")
    if not to_audio.get("word_matched"):
        fail(f"ebook -> audio at {label!r} wasn't word matched: {to_audio}")
    return to_text["fraction"] * total_chars - offset, to_audio["audio_position_seconds"] - seconds


def check_words(uuid, audio_file_id, total_chars, clock, tests, loose):
    """Both ways at every reference word: none past `loose` seconds or
    TEXT_CHARS, and enough within TIGHT_SECONDS."""
    print(f"== resume both ways at {len(tests)} reference words")
    text_errors, audio_errors = [], []
    for test in tests:
        file, seconds, _, label = test
        text_error, audio_error = both_ways(uuid, audio_file_id, total_chars, clock, test)
        text_errors.append(abs(text_error))
        audio_errors.append(abs(audio_error))
        print(f"   file {file + 1:2d} {seconds:8.1f} s  text {text_error:+5.0f} chars"
              f"  audio {audio_error:+6.2f} s  {label!r}")
        if abs(text_error) > TEXT_CHARS:
            fail(f"audio -> ebook landed {text_error:+.0f} characters from {label!r}")
        if abs(audio_error) > loose:
            fail(f"ebook -> audio landed {audio_error:+.2f} s from {label!r}")
    tight = sum(e <= TIGHT_SECONDS for e in audio_errors) / len(audio_errors)
    print(f"   text: median {statistics.median(text_errors):.0f} chars, worst {max(text_errors):.0f}")
    print(f"   audio: median {statistics.median(audio_errors):.2f} s, worst {max(audio_errors):.2f} s,"
          f" {tight:.0%} within {TIGHT_SECONDS} s")
    if tight < TIGHT_SHARE:
        fail(f"only {tight:.0%} of probes were within {TIGHT_SECONDS} s")


def check_inside_cuts(uuid, clock, positions):
    """A reading position inside each cut maps to the first matched word after
    it: no earlier than the cut's first word, no later than the probed one."""
    if not positions:
        fail("no cut holds a whole percent of the book")
    print(f"== read inside {len(positions)} cuts")
    for percent, first, probed, note in positions:
        call("POST", "/api/progress", {
            "book_uuid": uuid, "format": "epub", "progress_percent": percent,
            "client_updated_at": clock.next(),
        }, expect=(200, 204))
        to_audio = resume(uuid, "audio")
        if not to_audio.get("word_matched"):
            fail(f"ebook -> audio at {percent}% inside a cut wasn't word matched: {to_audio}")
        landed = to_audio["audio_position_seconds"]
        print(f"   {percent:2d}%  landed {landed - first:+6.2f} s from the cut's first word,"
              f" {landed - probed:+6.2f} s from the probed one  {note!r}")
        if not first - TIGHT_SECONDS <= landed <= probed + TIGHT_SECONDS:
            fail(f"{percent}% inside a cut landed at {landed:.2f} s, outside"
                 f" {first:.2f}..{probed:.2f} s after the cut")


def main():
    global TOKEN
    account = {"username": "admin", "password": "correct horse battery staple 9!", "client_kind": "bearer"}
    TOKEN = call("POST", "/api/auth/register", account)["token"]

    call("POST", "/api/scan-library")
    books = poll("the fixture to be indexed", 120, lambda: (
        lambda b: b if b and set(b[0]["formats"]) >= {"EPUB", "MP3"} else None
    )(call("GET", "/api/ebooks")["books"]))
    uuid = books[0]["unique_identifier"]
    poll("the scan's follow-up tasks", 300, lambda: (
        True if not call("GET", "/api/worker/status")["active"] else None
    ))

    print("== turn Omnisync on")
    call("PUT", "/api/admin/omnisync", {"enabled": True})
    poll("the model to install", 300, lambda: (
        lambda s: True if s["model"]["status"] == "installed" else
        fail(f"model install failed: {s['model']}") if s["model"]["status"] == "failed" else None
    )(call("GET", "/api/admin/omnisync")))

    choices = call("GET", f"/api/books/{uuid}/omnisync/choices")
    ebook_file_id = choices["ebooks"][0]["book_file_id"]
    audio = choices["audio"][0]
    print(f"== generate a map: {choices['ebooks'][0]['label']} with {audio['label'] or 'all files'}"
          f" ({audio['duration_seconds'] / 3600:.2f} h)")
    started = time.monotonic()
    call("POST", f"/api/books/{uuid}/omnisync",
         {"ebook_file_id": ebook_file_id, "audio": audio["source"]}, expect=(202,))

    def ready():
        status = call("GET", f"/api/books/{uuid}/omnisync")
        if status["state"] == "failed":
            fail(f"the map failed: {status.get('request')}")
        return status if status["state"] == "ready" else None

    status = poll("the map", GENERATE_TIMEOUT_SECONDS, ready)
    elapsed = time.monotonic() - started
    info = status["map"]
    coverage, abridged = info["coverage"], info["abridged"]
    print(f"   ready in {elapsed:.0f} s, text {coverage:.1%}, audio {info.get('audio_coverage', 0):.1%},"
          f" {'abridged' if abridged else 'word by word'}, model {info.get('model_id')}")
    if ARGS.abridged and not abridged:
        fail("the abridged recording's map isn't abridged")
    if not ARGS.abridged and (abridged or coverage < 0.9):
        fail(f"coverage {coverage:.1%} is under 90%")

    call("POST", f"/api/books/{uuid}/cross-format-link",
         {"book_uuid": uuid, "mode": "sequence"}, expect=(204,))
    manifest = call("GET", f"/api/audiobooks/{uuid}/manifest")
    audio_file_id, part_starts, at = manifest["book_file_id"], [], 0.0
    for part in manifest["parts"]:
        part_starts.append(at)
        at += part["duration_seconds"]
    docs, total_chars = text_ruler()
    ref = references(ARGS.reference)
    if ARGS.abridged:
        marks = json.load(open(ARGS.abridged))["after_cuts"]
        tests = cut_probes(ref, marks, docs, part_starts)
        # cut_probes gives each cut's before and after probes, in mark order.
        positions = inside_cuts(references(ARGS.full_reference), ref, marks, tests[1::2], docs,
                                total_chars, part_starts)
    else:
        tests, positions = probes(ref, docs, part_starts), []
        if len(tests) < 20:
            fail(f"only {len(tests)} reference words could be placed in the text")

    clock = Clock(2 * len(tests) + len(positions) + 1)
    # Either side of a cut, every word must land within the tight bound.
    loose = TIGHT_SECONDS if ARGS.abridged else LOOSE_SECONDS
    check_words(uuid, audio_file_id, total_chars, clock, tests, loose)
    if ARGS.abridged:
        check_inside_cuts(uuid, clock, positions)

    print("== remove the map")
    call("DELETE", f"/api/books/{uuid}/omnisync", expect=(204,))
    if call("GET", f"/api/books/{uuid}/omnisync")["state"] != "none":
        fail("the book still reports a map after removing it")
    after = resume(uuid, "audio")
    if after.get("word_matched"):
        fail(f"the position still maps by word after the map was removed: {after}")
    print(f"   now maps as {after['confidence']}")
    print("omnisync-smoke: all checks passed")


main()
