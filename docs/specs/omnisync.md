# Omnisync

> Status: **proposed**. Nothing here is built yet. Phase 0 (the prototype gate) decides whether the rest goes ahead.

Omnisync matches an ebook to its audiobook sentence by sentence, so switching between reading and listening lands on
the right sentence instead of the right chapter or the right percentage. It is a new, most precise tier of the
cross-format sync Omnibus already has, not a replacement for it.

## Why

Cross-format sync today maps a position through one of three tiers (`MappingConfidence` in
`shared/src/cross_format.rs`, logic in `db/src/cross_format/`):

| Tier | How it maps | Typical error |
|---|---|---|
| `linear` | Same fraction of the book in both formats | Minutes. Front matter, appendices and narrator pace all skew it |
| `chapter_anchored` | Ebook TOC titles matched to audio chapter marks, linear between matches | Up to a chapter's worth of drift mid-chapter |
| `user_anchored` | "Synced here" points the reader declared, linear between them | As good as the points, which are sparse |

All three interpolate between sparse anchors. Omnisync produces a dense anchor for every sentence, generated once per
ebook/audiobook pair, and every surface that already resumes across formats (web, iOS, Kobo follow links, KOReader
through kosync) gets the better position without learning a new format.

## Scope

**In v1:**

- Generating a sentence-level map for one ebook file and one ordered set of audio files.
- Using that map, server-side, wherever cross-format positions are mapped today.
- A Sync tab on the web book details page that shows sync state and starts generation.
- Immersive reading starting the audio at the reader's mapped sentence.

**Not in v1:**

- Read-along highlighting (the current sentence lit up while the audio plays). The map stores what it needs, start
  *and* end times per sentence, so a later release adds it without regenerating maps.
- Clients downloading the map. Mapping stays on the server, as it is today. Offline iOS still can't jump formats
  until it reconnects, which is no worse than now.
- Languages other than English.
- Automatic or bulk generation.
- Exporting EPUB3 media overlays (Storyteller-style files).
- iOS screens for the Sync tab. iOS gets the better positions through the existing endpoints (see
  [Wire compatibility](#wire-compatibility)).

## How a map is made

Forced alignment: we already have the text, so a model only has to find *where* each sentence is spoken, not *what*
was said. That is roughly an order of magnitude cheaper on CPU than transcribing with Whisper and gives tighter
timestamps. The baseline machine is a NAS-class box with no GPU (Intel N100, Synology, Pi 5); a typical 20-hour book
must finish overnight there.

Plain forced alignment assumes the audio speaks exactly the text it is given. Real pairs don't: the EPUB has a TOC,
copyright page, footnotes and appendices nobody narrates, and the audio has "This is Audible", credits and music. The
pipeline exists to survive that mismatch:

1. **Extract narrated text.** Walk the EPUB's spine in reading order using the same text walk and normalization as
   `epub_spine_stats` (the `kobo_position` walk: whitespace collapsed, entities resolved), so every character offset
   the aligner emits is an offset the rest of the system already understands. Drop non-linear spine items,
   navigation documents, footnote and endnote bodies, and image-only documents. Split into sentences and normalize
   for speech (numbers, abbreviations) on a *copy* used only for matching; offsets always refer to the original
   text.
2. **Window by chapter.** Reuse the chapter matching in `db/src/cross_format/anchors.rs` (ebook TOC ↔ audio chapter
   marks or MP3 filename stems) to cut the book into chapter-sized windows. A bad chapter can't poison the next one,
   each window is short enough to align cheaply, and windows give the UI a real progress count. Where chapter
   matching fails, fall back to fixed-length windows with overlap.
3. **Align each window.** Decode audio with ffmpeg to 16 kHz mono, run a CTC acoustic model, and search for the
   window's sentences in the model's output. Wildcard ("star") tokens at window and sentence boundaries absorb audio
   that has no text. Each sentence gets start/end seconds and a confidence score.
4. **Drop and fill.** Sentences below the confidence floor are dropped, not guessed. Unread text (an appendix with no
   audio) shows up here as a run of low-confidence sentences and is dropped too. Gaps are interpolated at lookup
   time, never stored as if they were real matches.
5. **Score.** Coverage = matched narrated characters / total narrated characters. Store it on the map.

Heavily abridged audio, where paragraphs are skipped mid-chapter, is the known weak spot. It shows up as low
coverage, not a wrong map.

### The aligner

A new workspace crate, `omnisync/`, builds a standalone binary. It decodes audio through ffmpeg (already a dependency),
runs the model through ONNX Runtime (`ort`), and does the search and scoring in Rust. No Python and no PyTorch in the
image or the flake.

The worker runs it the way it runs ffmpeg, kepubify and `ebook-convert`: a separate process, killable, with its
memory outside the server. The binary reads the extracted text and audio paths, and writes segments as JSON lines on
stdout plus progress lines the worker relays to the task's progress.

The algorithm is prototyped in Python first (torchaudio's MMS aligner) to prove accuracy, then ported. See
[Phase 0](#phase-0-the-go-or-no-go-gate).

### The model

Not shipped in the image. When an admin turns Omnisync on, the server downloads a checksum-pinned English CTC model
into the data directory. Until that finishes, generation is disabled and says why. The model ID and version are
recorded on every map, so a model upgrade can tell which maps were made with the old one.

The language check (`dc:language` from the OPF) and model selection sit behind one interface, so adding a multilingual
model later (MMS with romanization) is a new model entry, not a redesign. A book whose language isn't supported gets a
disabled button with the reason.

## The map

Maps belong to the library, not to a user: they are derived from file contents, so every reader shares them. A map
covers exactly one ebook file and one ordered list of audio files. A book can hold several maps, for example one per
EPUB edition.

### Schema sketch

```sql
CREATE TABLE omnisync_maps (
    id               INTEGER PRIMARY KEY AUTOINCREMENT,
    book_id          INTEGER NOT NULL REFERENCES books(id) ON DELETE CASCADE,
    ebook_file_id    INTEGER NOT NULL REFERENCES book_files(id) ON DELETE CASCADE,
    ebook_snapshot   TEXT    NOT NULL,  -- (scan_key, wire etag) of the ebook at generation
    audio_file_ids   TEXT    NOT NULL,  -- JSON array of book_files.id, in timeline order
    audio_snapshot   TEXT    NOT NULL,  -- same canonical form cross_format_links uses
    model_id         TEXT    NOT NULL,
    status           TEXT    NOT NULL,  -- queued | running | ready | partial | failed
    coverage         REAL,              -- 0..1, set when ready/partial
    progress_done    INTEGER,           -- windows aligned, for the UI
    progress_total   INTEGER,
    error            TEXT,
    requested_by     INTEGER REFERENCES users(id) ON DELETE SET NULL,
    created_at       INTEGER NOT NULL,
    finished_at      INTEGER,
    UNIQUE(ebook_file_id, audio_file_ids)
);

CREATE TABLE omnisync_segments (
    map_id        INTEGER NOT NULL REFERENCES omnisync_maps(id) ON DELETE CASCADE,
    spine_index   INTEGER NOT NULL,
    char_start    INTEGER NOT NULL,  -- offsets in the epub_spine_stats walk
    char_end      INTEGER NOT NULL,
    audio_start   REAL    NOT NULL,  -- seconds on the map's concatenated audio timeline
    audio_end     REAL    NOT NULL,
    confidence    REAL    NOT NULL,
    PRIMARY KEY (map_id, spine_index, char_start)
) WITHOUT ROWID;
CREATE INDEX idx_omnisync_segments_audio ON omnisync_segments(map_id, audio_start);
```

A 300k-word book is roughly 15–25k segment rows, well within SQLite. Using tables instead of a sidecar file means no
second storage location to back up, clean up or configure. Both lookups are indexed range queries. A later read-along
release can serialize a compact download from these tables.

The `omnisync_` prefix is deliberate: `alignment` already names an existing endpoint and module
(`/api/books/{uuid}/alignment`, `db/src/cross_format/alignment.rs`).

### Identity and staleness

A map is identified by file IDs plus content fingerprints, never file names. The ebook side uses the same
`(scan_key, wire etag)` validator the audio snapshot uses ([rule 09](../../.claude/rules/09-content-validators.md)),
so the two sides go stale by the same rule. When either fingerprint no longer matches, the map is **stale**: it stops
being used and mapping falls back to the lower tiers. It is not regenerated automatically, because a rescan that
touched many files would queue days of CPU. The Sync tab offers *Regenerate*, which replaces the old map.

## Using the map

The map adds a tier at the top of the existing chain. Lookups go through the code that already serves
`cross-format-resume`, `alignment`, Kobo's `apply_follow_link_span` and kosync's `xpointer_for`.

**Which map applies.** For a given user and book, a map applies when all of these hold:

- the user has confirmed a cross-format link (a map never turns sync on by itself; the link prompt just says
  "Matched sentence by sentence" when a map exists);
- the map is `ready` or `partial` and not stale;
- its ebook file is the file the user's ebook position came from (`reading_progress.book_file_id`);
- its audio list matches the user's link: every audio file in order for `sequence`, or just the primary file for
  `narrations`.

No match → the next tier down, exactly as today.

**Ebook → audio.** CFI → (spine index, char offset) through the existing walk (`fraction_for_cfi`'s path) → the
segment containing that offset → interpolate inside the segment by character fraction → timeline seconds → (file,
local seconds) through `audio_timeline`.

**Audio → ebook.** Timeline seconds → segment containing them → char offset by time fraction → CFI with
`cfi_at_spine_offset`. Kobo and KOReader positions follow through their existing CFI translations.

**Gaps.** An offset or time that falls between matched segments interpolates linearly between the nearest matched
segments on either side. A gap longer than a chapter falls back to the chapter tier for that stretch.

**Precedence.** A fresh map outranks the user's declared sync points. Those points stay stored, are ignored while the
map is fresh, and come back into use if it goes stale.

**Immersive reading.** When it opens, the audio starts at the reader's mapped sentence. Nothing after that changes in
v1. Following page turns belongs to the read-along release.

### Wire compatibility

The iOS app decodes `MappingConfidence` as a closed Swift enum (`omnibus-ios/omnibus/Models/Models.swift`). A fourth
value would fail decoding of the whole resume response in every shipped build. Also, `aligned` is already taken:
it's a `CrossFormatResumeState` meaning "both formats are already at the same place".

So v1 does **not** add a variant to `MappingConfidence`:

- `confidence` keeps its three values. A map-backed position reports `user_anchored`, the closest existing meaning
  ("precise, trust it").
- A new optional field, `sentence_matched: bool` on the resume and alignment responses, says the position came from a
  map. Old clients ignore it. The web client uses it for copy.
- The iOS release that adds the Sync tab also makes `MappingConfidence` decoding tolerant of unknown values, so a real
  `sentence_matched` variant can replace the flag later without breaking anyone.

## Generating a map

- **Who.** Users with `can_edit`. A map is derived library data, the same class as an edit. The feature itself is
  turned on by an admin (which downloads the model).
- **When.** Manually, one book at a time, from the Sync tab. No automatic generation on ingest and no bulk "generate
  all" in v1. On NAS-class hardware either one could quietly occupy the machine for weeks. Both are later admin
  settings.
- **How.** `POST` queues a `Task::OmnisyncAlign` on the existing worker with its own concurrency limit of 1, keyed
  on the map, logged in `background_tasks` like any other task. Generation is a command, so it is never queued in an
  offline outbox ([rule 08](../../.claude/rules/08-offline-writes.md)).
- **Pairing.** When a book has exactly one ebook file and one audio set, the Sync tab picks them. With more than one
  EPUB, or audio files that could be read as either one book or several narrations, the tab asks which ebook file and
  which audio files, in order.

### API sketch

Final shapes follow [rule 13](../../.claude/rules/13-openapi.md): wire types in `shared/`, `#[utoipa::path]` on
each handler, `just openapi-gen`.

| Method | Path | Does |
|---|---|---|
| `GET` | `/api/books/{uuid}/omnisync` | The book's maps with status, coverage, progress, staleness, and whether generation is available (and why not) |
| `POST` | `/api/books/{uuid}/omnisync` | Queue a map for `{ ebook_file_id, audio_file_ids }`. Replaces an existing map for the same pair. `202` with the map |
| `DELETE` | `/api/omnisync/{map_id}` | Remove a map. Cancels it if running |
| `GET` / `PUT` | `/api/admin/omnisync` | Feature toggle and model download state |

## The Sync tab

A new tab on book details, and the one place sync state lives:

- **Positions.** Each format's current position and which tier maps between them, in plain words: *Matched sentence
  by sentence*, *Matched by chapter*, *By percentage*.
- **Map state.** *Not generated* · *Queued* · *Aligning: chapter 14 of 38* · *Ready: 94% of narrated text matched* ·
  *Partial: 61% matched* · *Stale: files changed* · *Failed: reason*, with *Generate*, *Regenerate* and *Remove*
  as each state allows.
- **Pairing.** The file picker, shown only when the book's files are ambiguous.
- **Badge.** A small green / yellow / red status badge in the book's hero area links to the tab.

Copy rules: *Omnisync* names the feature and the admin toggle. Inside the tab the map is described in plain words.
"Storyteller", "media overlay", "EPUB3", "CTC" and "alignment" never appear in the UI. The Sync tab is about reading
across formats. Kobo and KOReader device sync stays where it is and is not called Omnisync.

## Failure and quality

| Situation | Result |
|---|---|
| Coverage ≥ 70% | `ready`. Used everywhere it applies |
| Coverage < 70% | `partial`. Still used (matched stretches beat chapter matching), labelled *Partial* in the tab |
| Aligner crashes, times out or the model is missing | `failed` with the reason. Lower tiers keep working |
| Files change | Stale. Lower tiers take over until regenerated |
| Book language unsupported | Generation disabled with the reason |

The 70% threshold is a starting point, tuned against real books before release.

## Phases

### Phase 0: the go or no-go gate

Before anything else, build the Python prototype and run it on public-domain pairs: LibriVox recordings with their
Project Gutenberg EPUBs. At least one pair has intros and outros, and one has front matter that isn't narrated.
Measure on NAS-class hardware:

- wall-clock time per audio hour;
- median sentence-start error against hand-checked points.

**Pass:** a 20-hour book finishes overnight, and the median error is under one second. If it fails, the fallbacks are
a GPU-optional Whisper path or dropping the feature. The same pairs become the test fixtures, published as a
`fixtures-vN` release asset like the existing ones.

### Phase 1: v1

The `omnisync/` crate and binary, the worker task, the migration, the endpoints, the mapping tier with the
`sentence_matched` flag, the web Sync tab and badge, the admin toggle and model download, and the immersive-reading
start position. Tests: map lookup and gap interpolation in both directions; staleness on either side; which map
applies for each link mode and for multiple EPUBs; precedence over user sync points; handlers for 200, 4xx and
DB-failure paths; a Playwright flow through the Sync tab states with a stubbed aligner.

### Later

- iOS Sync tab, plus tolerant `MappingConfidence` decoding and the real enum variant.
- Read-along highlighting, which is when clients start downloading the map.
- Multilingual model.
- Admin settings for automatic and bulk generation.
- A Whisper fallback for abridged audio, if Phase 0 or real use shows it's needed.

## Known issue outside this spec

Ebook progress is stored once per user, book and format, not per file. A reader who switches between two EPUBs of
one book has the first file's CFI applied to the second file. Omnisync's map selection reads the advisory
`book_file_id` and doesn't make this worse, but it doesn't fix it either. It needs its own issue.

## Decision log

| # | Decision |
|---|---|
| 1 | A new top tier inside the existing cross-format sync, not a replacement |
| 2 | v1 is position sync only; maps store start and end times for later highlighting |
| 3 | Forced alignment, windowed by chapter, with wildcard tokens and gaps interpolated, not transcribe-then-align |
| 3a | Baseline hardware is a NAS-class CPU with no GPU; a book finishes overnight |
| 4 | Runs in the worker as an outside binary, like ffmpeg |
| 5 | No transcript exists to keep, since forced alignment doesn't produce one |
| 6 | Maps are identified by file ID plus content fingerprint; stale when either changes |
| 7 | One entry per sentence: (spine index, character range) ↔ (audio start/end, confidence) |
| 8 | Maps belong to the library and cover a chosen ebook file and ordered audio list; books with several EPUBs are allowed |
| 9 | Mapping happens on the server only in v1 |
| 10 | Aligner is a new Rust crate using ONNX Runtime; prototyped in Python first |
| 11 | The model downloads when an admin turns the feature on; not in the image |
| 12 | English only in v1, with model selection behind an interface |
| 13 | Manual, per book, `can_edit`, one job at a time |
| 14 | One Sync tab holds all sync state, plus a hero badge |
| 15 | Matched regions are used even when coverage is low; *Partial* label below 70% |
| 16 | A fresh map outranks user sync points, which come back if it goes stale |
| 17 | Immersive reading starts the audio at the mapped sentence |
| 18 | *Omnisync* names the feature; the UI describes the map in plain words |
| 19 | Maps are stored in SQLite tables, not files |
| 20 | A map never turns sync on; users still confirm the link |
| 21 | Web gets the Sync tab in v1; iOS gets better positions through a new optional flag, not a new enum value |
| 22 | Regeneration is manual and replaces the old map; no automatic regeneration |
| 23 | Phase 0 prototype gate on public-domain pairs before committing to the rest |
