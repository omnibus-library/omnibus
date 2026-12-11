"""Drive a running Omnibus server through Omnisync over REST and check what it maps.

Usage: omnisync-smoke.py <base url> <full fixture dir> <aligner manifest json>

Run by scripts/omnisync-smoke.sh against a scratch server whose library is the
full Jekyll & Hyde fixture and whose aligner is the real `omnisync` binary. It:

  1. registers the first account (the admin), turns Omnisync on and waits for
     the model to install;
  2. queues a map for the book's EPUB and audio and polls until it is ready at
     or above 90% coverage;
  3. links the formats, then for reference words spread through every audio
     file (Whisper's word times) asks the resume endpoint both ways:
       - audio -> ebook, at the word's reference time: the mapped place must
         be that word's place in the text, on the server's own ruler;
       - ebook -> audio, from the CFI just returned: the mapped time must be
         the reference time;
  4. removes the map and checks the same position now maps without
     `word_matched`.

The manifest (from the `omnisync_manifest` example) is only read for the
text ruler, to know where each reference word sits in the book.

Stdlib only. Exits non-zero on the first thing that falls short.
"""

import json
import re
import statistics
import sys
import time
import urllib.error
import urllib.request

BASE, FIXTURE, MANIFEST = sys.argv[1], sys.argv[2], sys.argv[3]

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


def probes(docs, part_starts):
    """Reference words to test: (file, seconds on the whole timeline, book offset, words)."""
    out = []
    for line in open(f"{FIXTURE}/reference.jsonl"):
        row = json.loads(line)
        words = [(norm(w["w"]), w["s"], w["w"].strip(), w["e"]) for w in row["words"]]
        words = [w for w in words if w[0]]
        for k in range(PROBES_PER_FILE):
            start = int(len(words) * (k + 1) / (PROBES_PER_FILE + 1))
            for i in range(max(start, 1), min(start + 200, len(words) - PHRASE_WORDS)):
                # After a pause Whisper puts a word's start early in the silence; use fluent speech.
                if words[i][1] - words[i - 1][3] > MAX_PAUSE_SECONDS:
                    continue
                phrase = [w[0] for w in words[i : i + PHRASE_WORDS]]
                offset = locate(phrase, docs)
                if offset is not None:
                    label = " ".join(w[2] for w in words[i : i + PHRASE_WORDS])
                    out.append((row["audio_idx"], part_starts[row["audio_idx"]] + words[i][1], offset, label))
                    break
    return out


def resume(uuid, target):
    path = f"/api/books/{uuid}/cross-format-resume?target={target}"
    answer = call("GET", path + ("&derive=cfi" if target == "epub" else ""))
    if answer.get("candidate") is None:
        fail(f"resume to {target} gave no candidate: {answer}")
    return answer["candidate"]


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
    coverage = status["map"]["coverage"]
    print(f"   ready in {elapsed:.0f} s, coverage {coverage:.1%}, model {status['map'].get('model_id')}")
    if coverage < 0.9:
        fail(f"coverage {coverage:.1%} is under 90%")

    call("POST", f"/api/books/{uuid}/cross-format-link",
         {"book_uuid": uuid, "mode": "sequence"}, expect=(204,))
    manifest = call("GET", f"/api/audiobooks/{uuid}/manifest")
    audio_file_id, part_starts, at = manifest["book_file_id"], [], 0.0
    for part in manifest["parts"]:
        part_starts.append(at)
        at += part["duration_seconds"]
    docs, total_chars = text_ruler()
    tests = probes(docs, part_starts)
    if len(tests) < 20:
        fail(f"only {len(tests)} reference words could be placed in the text")

    print(f"== resume both ways at {len(tests)} reference words")
    clock = int(time.time()) - 10 * len(tests)
    text_errors, audio_errors = [], []
    for n, (file, seconds, offset, label) in enumerate(tests):
        # Just inside the word, so a start a few hundredths late still names it.
        call("POST", "/api/progress", {
            "book_uuid": uuid, "format": "audio", "book_file_id": audio_file_id,
            "audio_position_seconds": seconds + 0.15, "client_updated_at": clock + 2 * n,
        }, expect=(200, 204))
        to_text = resume(uuid, "epub")
        if not to_text.get("word_matched"):
            fail(f"audio -> ebook at {seconds:.1f} s wasn't word matched: {to_text}")
        text_error = to_text["fraction"] * total_chars - offset
        call("POST", "/api/progress", {
            "book_uuid": uuid, "format": "epub", "epub_cfi": to_text["epub_cfi"],
            "progress_percent": to_text.get("percent"), "client_updated_at": clock + 2 * n + 1,
        }, expect=(200, 204))
        to_audio = resume(uuid, "audio")
        if not to_audio.get("word_matched"):
            fail(f"ebook -> audio at {label!r} wasn't word matched: {to_audio}")
        audio_error = to_audio["audio_position_seconds"] - seconds
        text_errors.append(abs(text_error))
        audio_errors.append(abs(audio_error))
        print(f"   file {file + 1:2d} {seconds:8.1f} s  text {text_error:+5.0f} chars"
              f"  audio {audio_error:+6.2f} s  {label!r}")
        if abs(text_error) > TEXT_CHARS:
            fail(f"audio -> ebook landed {text_error:+.0f} characters from {label!r}")
        if abs(audio_error) > LOOSE_SECONDS:
            fail(f"ebook -> audio landed {audio_error:+.2f} s from {label!r}")
    tight = sum(e <= TIGHT_SECONDS for e in audio_errors) / len(audio_errors)
    print(f"   text: median {statistics.median(text_errors):.0f} chars, worst {max(text_errors):.0f}")
    print(f"   audio: median {statistics.median(audio_errors):.2f} s, worst {max(audio_errors):.2f} s,"
          f" {tight:.0%} within {TIGHT_SECONDS} s")
    if tight < TIGHT_SHARE:
        fail(f"only {tight:.0%} of probes were within {TIGHT_SECONDS} s")

    print("== remove the map")
    call("DELETE", f"/api/books/{uuid}/omnisync", expect=(204,))
    if call("GET", f"/api/books/{uuid}/omnisync")["state"] != "none":
        fail("the book still reports a map after removing it")
    after = resume(uuid, "audio")
    if after.get("word_matched"):
        fail(f"the position still maps by word after the map was removed: {after}")
    print(f"   now maps as {after['confidence']}, {after['audio_position_seconds'] - tests[-1][1]:+.1f} s"
          " from the same word")
    print("omnisync-smoke: all checks passed")


main()
