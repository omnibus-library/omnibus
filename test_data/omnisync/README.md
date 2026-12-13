# Omnisync alignment fixtures

A real narration paired with its ebook, plus independent word timings to score
an alignment against: *The Strange Case of Dr Jekyll and Mr Hyde*, LibriVox
audio and the Project Gutenberg EPUB. The aligner's end-to-end tests, the CI
eval job and the benchmark/parity runs read it.

## Layout

None of the binaries are in git; only this README and `abridged_cuts.json` are.

```
public_domain/   — the short set: in the default fixtures-vN asset (`just fixtures`)
  jekyll_and_hyde.epub
  audio/jekyll_03_stevenson_64kb.mp3   — "Dr. Jekyll Was Quite At Ease", 5:35
  audio/jekyll_07_stevenson_64kb.mp3   — "Incident at the Window", 4:06
  titles.txt                           — the files' ID3 titles, one per line, in audio_idx order
  reference.jsonl                      — Whisper word timings, audio_idx 0 = chapter 03, 1 = chapter 07
  reference.jsonl.stats.json           — the generator's settings and runtime for those two files
full/            — the whole book (2.83 h): the separate omnisync-fixture-full-vN asset
  jekyll_and_hyde.epub                 — the same file as above
  audio/jekyll_01_stevenson_64kb.mp3 … jekyll_10_stevenson_64kb.mp3
  titles.txt, reference.jsonl, reference.jsonl.stats.json — as above, audio_idx 0–9 = chapters 01–10
```

`just fixtures` fetches `public_domain/` with the other public-domain sets.
The full set is optional: `just fixtures-omnisync-full` (or
`scripts/fetch-omnisync-full.sh`, which prints the directory) fetches it into
`full/`.

The short set is chapters 03 and 07 because they are the two shortest, about
10 minutes together, so CI aligns real speech in seconds. Every file opens with
23–26 s of the standard LibriVox announcement before the chapter heading,
which is the audio-with-no-text case the aligner's star token exists for.

## Reference format

`reference.jsonl` holds one JSON object per audio file, in `audio_idx` order:

```json
{"audio_idx": 0, "file": "jekyll_03_stevenson_64kb.mp3", "source_audio_idx": 2,
 "words": [{"w": " CHAPTER", "s": 22.92, "e": 23.48}, {"w": " III.", "s": 23.48, "e": 23.9}, ...]}
```

- `w` is the word as Whisper wrote it, with its leading space and punctuation;
  normalize before matching it to the text.
- `s` and `e` are start and end in seconds from the start of that file.
- Whisper left the LibriVox announcement out of every file, so the first
  reference word is the chapter heading and nothing scores the preamble.
- `file` names the audio file. `source_audio_idx`, in the short set only, is
  the file's index in the full set, so short-set rows can be compared with
  full-set runs.

`prototypes/omnisync/compare.py` reads this format (it uses `audio_idx` and
`words`; the other keys are ignored).

## The abridged fixture

`abridged_cuts.json`, the one file here in git, is the cut plan for an
abridged recording `just omnisync-eval` builds from `full/` each run: about
3,000 s of the 10,194 s cut out, in nine cuts from one paragraph to a whole
chapter file. Each cut names a file by `audio_idx` and a range of its
reference words (`words`, end exclusive), or drops the whole file.
`omnisync abridge` cuts at the middle of the silence either side (at least
0.3 s, so no word is split), shifts the later reference times, and prints
the ffmpeg filters that keep the rest; the script re-encodes the kept audio
as 64 kbps MP3 with its tags stripped, so, like the full set, the files pair
no chapters and the book aligns as one stream. The plan keeps 70.2% of the
reference's words. Nothing derived is kept: it all lands under
`$CARGO_TARGET_DIR/omnisync-eval/abridged/`.

## How the references were made

`prototypes/omnisync/whisper_ref.py` over all 10 files in order, in a uv
virtualenv with faster-whisper 1.2.1 (CTranslate2 4.9.2):

```bash
uv venv && uv pip install faster-whisper numpy
python -I prototypes/omnisync/whisper_ref.py --model small.en --threads 8 \
  --out whisper_small_en.jsonl --audio full/audio/jekyll_{01..10}_stevenson_64kb.mp3
```

That is Whisper small.en, int8 on CPU, beam size 5, `word_timestamps=True`,
with audio decoded by ffmpeg to 16 kHz mono. The short set's file is the same
run's rows for chapters 03 and 07, re-indexed from 0; it was not transcribed
separately. The `.stats.json` files record the run's wall time per file: the
full run took 826 s of wall time for 10,193 s of audio (12.3× realtime, 8
threads, 3.2 GB peak RSS) and produced 25,714 words, 1,354 of them in the
short set.

Whisper is the yardstick, not ground truth: its word starts are themselves off
by a few tens of milliseconds, and it occasionally drops or merges a word. The
scoring rules in the Omnisync design (a word counts only inside a run of 3 or
more matching words) exist to absorb that.

## Provenance and licence

- **Audio:** LibriVox recording read by Kristin Hughes (2009), archive.org item
  [`jekyll_and_hyde_klh_0904_librivox`](https://archive.org/details/jekyll_and_hyde_klh_0904_librivox),
  the 64 kbps MP3s, unmodified (sha1s checked against the item's
  `_files.xml`). LibriVox recordings are in the public domain. The ID3 titles
  of chapters 09 and 10 carry a literal backslash before the apostrophe;
  `titles.txt` keeps them as tagged.
- **Text:** Project Gutenberg eBook #43, the EPUB3 download
  (`https://www.gutenberg.org/ebooks/43.epub3.images`, served as
  `pg43-images-3.epub`), unmodified. It is the only one of Gutenberg's
  downloads that is EPUB3 with a navigation document; the EPUB2 variants have
  only an NCX. Its one image is the cover. The work is public domain in the
  USA. The file is redistributed whole, with the Project Gutenberg header and
  licence intact, which the licence permits; anything derived from it that
  drops the licence must also drop the Project Gutenberg name.

To change the set, edit the files on disk and publish a new version with
`scripts/publish-fixtures.sh` (`--omnisync-full` for the full set); see
[../epubs/README.md](../epubs/README.md).
