# Design

## Context

See proposal.md for the motivation and specs/omnisync/spec.md for the behavior.

- **Cross-format resume** is assembled by `resume_candidate` in `db/src/cross_format/resume.rs`.
  - `anchor_context` picks a tier and builds an `AnchorMap` of `(text_frac, audio_frac)` pairs. Declared sync points (`user_anchors` on the link) are merged over the chapter anchors from `anchors.rs`, and `interpolate` maps between neighbouring pairs.
  - `audio_candidate` and `epub_candidate` turn the result into a `CrossFormatCandidate`.
  - Every surface goes through this one function: the web and iOS resume calls directly, and Kobo's follow lane and both KOReader lanes through `follow_position` (decision 7).
- **The text ruler** is the `epub_spine_stats` walk (`visible_chars`, `chars_before`).
  - `fraction_for_cfi` maps a CFI onto it, and `derive_candidate_cfi` / `cfi_at_spine_offset` map back.
  - A test (`derive_candidate_cfi_lands_on_the_same_ruler_as_the_walk`) already pins the walk to the CFIs epub.js produces.
- **The audio timeline** is `audio_timeline` in `mapping.rs`: the book's audio files concatenated by `ordinal`, with `sequence` and `narrations` link modes. Audio chapter marks live in `file_chapters`.
- **Links are per reader.** `cross_format_links` holds one row per user and book: the mode, the narrations-mode primary file, an audio snapshot, follow mode and declared sync points. A sequence link plays every audio file in order, and a narrations link plays its primary file alone. Those are the only two timelines a link can produce. The link names no ebook file; the source position's `book_file_id` does.
- **iOS and Android** read cross-format resume from the network only (on iOS, `UserDataService.crossFormatResume`). Version 1 changes neither app, so online they receive whatever the server maps, and offline nothing changes.
- **The Files & Details tab** (`pages/BookDetail/FilesDetails.tsx`) already holds the `SyncRow` and `SyncLine` for books with both formats. The generate controls go there.
- **The worker** (`db/src/worker/`) runs `Task` variants under keyed mutexes and per-kind semaphores. It already shells out to ffmpeg for HLS.
- **Target hardware** is a NAS-class box with no GPU. A Raspberry Pi 5 is the floor we design for, and a Pi 4 has to work, slowly.
- **The Phase 0 prototype** (Python, `prototypes/omnisync/` until task 4.6 removed it; it is in git history) produced every number below. It is the reference the Rust port must match, not something that ships.

## Goals / Non-Goals

**Goals:**
- One alignment engine in Rust, with no Python or PyTorch at runtime or in the image.
- The map plugs into the existing tier chain, so the web gains it through the code path it already uses, and Kobo and KOReader through their follow lanes (decision 7).
- Generation is always an admin's explicit request, for a pair of files the admin picked. The host never spends CPU on a map nobody asked for.
- The map fits the existing linking UX: readers link files as they do today, and a map serves whichever readers' links match its pair.
- Bounded resources: one book at a time, memory that doesn't grow with book length, and a child process the worker can kill.

**Non-Goals:**
- Automatic, background or library-wide generation.
- iOS and Android support: no controls, no status, and no offline map file. A later change can add a map download for offline switching. The stored segments already hold what it needs, and CFIs can be derived from them.
- Read-along highlighting. Positions resolve to words in v1, and every word's start time is stored (decision 5), so read-along can come later without regenerating maps.
- GPU acceleration, on-device generation, and alignment on demand at switch time.
- Tuning knobs for users. Thresholds are constants, tuned before release.
- More than one map per book. Version 1 maps one EPUB file to one audio source, so readers of another EPUB or another narration get today's sync. A later change can hold one map per EPUB with timings for each recording; per-file audio positions (decision 5) keep that additive.
- Book-owned links. Links stay per reader; moving the file structure (which files form a recording) onto the book is a separate change.
- Letting users other than admins generate maps. A grantable permission can come later.

## Decisions

### 1. Forced alignment, at full coverage, when the map is generated

We already have the text, so the model only has to find *when* each sentence is spoken. Every frame of audio is matched, so error cannot accumulate across a chapter (see *Drift* in Benchmarks).

*Alternatives:*
- **Transcribe, then align the transcript to the text (Whisper).** Whisper small.en at int8 manages 10.8× realtime for transcription alone, against 123× for the whole forced-alignment pipeline. It would also need a second, fuzzy alignment step.
- **Sparse anchors with interpolation.** Align a 20 s clip every *N* minutes and interpolate between clips, by character count or on a clock with silences removed. Speaking rate varies too much: at 8% of the audio, only 29% of sentence starts land within 1 s. See Benchmarks.
- **Align a single clip around the reader at switch time.** This is as accurate as the full run (within 0.01 s) and costs about 1.3 s of CPU per switch on a desktop. Rejected for two reasons:
  - it needs the server at the moment of the switch, which rules out a later offline map;
  - it adds an estimated 10–25 s wait on a Pi.

### 2. The model: NeMo Conformer-CTC small

We use `stt_en_conformer_ctc_small` in its ONNX export.

| Property | Value |
|---|---|
| Size (fp32) | 85 MB |
| Vocabulary | 1024 SentencePiece pieces plus blank |
| Output frame rate | 25 frames per second |
| Licence | CC-BY-4.0 |

It was the fastest and the most accurate candidate (see Benchmarks). The licence allows commercial use and asks for attribution, which goes in the admin card's model line and in the user docs.

*Alternatives:*
- **wav2vec2-base-960h** (MIT): 7× slower and slightly less accurate.
- **Citrinet-512** (CC-BY-4.0): matched it on accuracy and was within 4% on 4-thread speed, but is 149 MB. The prototype's Citrinet path, in git history, is the fallback if the Conformer misbehaves on ARM.
- **MMS_FA:** CC-BY-NC, so unusable, and 6.3× realtime.
- **The int8 Conformer export** (46 MB): not adopted until it is measured on ARM. int8 was slower and lossy for wav2vec2 on x86.

### 3. The pipeline

Every parameter below is the one the prototype validated.

1. **Narrated text.** The worker walks the EPUB with the `epub_spine_stats` walk, so every offset is on the existing ruler. It drops non-linear spine items, navigation documents, and footnote and endnote bodies.
2. **Sentences.** The aligner splits text with rule-based sentence ends:
   - it handles abbreviations (`Mr.`, `Dr.`, `St.`) and closing quotes;
   - it soft-splits any sentence over 40 words at `;`, `:` and `,`.
   An off-the-shelf splitter (pysbd) produced an 898-word "sentence" on curly-quoted dialogue and stalled coverage at 32%, which is why the cap exists. Each sentence gets a normalized copy used only for matching: lower-cased, numbers spelled out, `mr` → `mister`, punctuation dropped. Offsets always refer to the original text.
3. **One stream.** The whole text aligns against the whole audio; the sliding window below (step 8) keeps the cost bounded and finds its place again after a cut. Chapters are not used, even when both formats carry them.
   - The first build paired chapters by the matching in `anchors.rs` and aligned each pair alone. Labels that disagree paired the wrong chapters, and the search then looked for each stretch of audio in the wrong text with no way out: two of 21 books matched 4% and 12% for this reason alone. With labels that agree, pairing gained nothing once the pick-up existed (Benchmarks, *Without chapter pairs*).
4. **Audio.** ffmpeg streams 16 kHz mono f32 into the aligner, so a 20 h book is never held in memory (it would take 4.6 GB).
   - ffmpeg holds the samples to the file's timestamps (`aresample=async=1`), trimming overlapping packets and filling gaps with silence. Raw output drops timestamps, so a file joined from chapters decodes to more audio than its timeline, the one players seek on: one 7.9 h M4B ran 2.7 s late by its end.
5. **Features.** Kaldi-style log-mel filterbank:
   - 80 bins, 25 ms Povey window, 10 ms hop;
   - pre-emphasis 0.97, no dither, `snip_edges = false`;
   - per-feature mean and variance normalized over each 30 s chunk plus 2 s of context on each side.
   This matches what the sherpa-onnx export was validated with.
6. **Inference.** An ONNX Runtime session processes 30 s chunks with 2 s of context, using about 4 intra-op threads (see decision 4). Each chunk yields log-probabilities. Blank moves to column 0, and a "star" (wildcard) column is appended at a constant −3 per frame.
   - **Memory:** emissions are 1026 columns wide, so a 60-minute chapter would need 369 MB. They live instead in a ring buffer of the chunks the current window spans: about 120 s, or 12 MB.
7. **Tokens.** The text is cut into the model's own SentencePiece unigram pieces. We do this with a small Viterbi over the piece scores shipped in the model bundle, not the C++ sentencepiece library. The prototype's greedy longest-match was close enough, but the real segmentation is what the model was trained on.
8. **Search.** A CTC Viterbi over `[blank, t0, blank, t1, …]`:
   - A star token sits at the window start and between sentences, so audio with no text (credits, music) parks there.
   - **Free end:** the path may stop in any state on the last frame. Without this, the 36 s LibriVox preamble plus overflowing text dragged chapter 1 about 330 s out of place.
   - **Skip arcs** jump from one star to a later star at a cost of 50 per skipped sentence, up to 6 sentences, so text with no audio is skipped rather than smeared across real speech. In the prototype's perturbation probe (wav2vec2, 50 fps) this took injected text from 69.7% to 99.4% of sentences within 1 s, with the clean book unchanged (1,297 of 1,299 sentences aligned). Task 4.3 re-ran the probe on the Rust aligner with the Conformer at 25 fps, with no change to these values:
     - The 5 injected sentences are all skipped, and every sentence start within 10 sentences of either perturbation lands within 1 s (worst 0.61 s). The perturbed book scores 98.42% of sentence starts within 1 s against the clean book's 98.43%.
     - The clean book commits all 1,299 body sentences, 1,297 with a matched word: the other two are one-word interjections.
     - The values have margin: a skip cost of 25, 100 or 200, or a star of −2 or −4, gives the same result.
     - With skip arcs off the result is the same, because decision 8's pick-up recovers after two empty windows, so the 69.7% has no Rust equivalent. Pick-up also covers an injection longer than 6 sentences.
   - **The blank between two pieces of one word** holds at most 20 frames (0.8 s). Without the cap a word ending in a faint piece (*question* + *s*) waited there across the next sentence for a clearer *s*, ending its sentence 23 s late, so the next window started past the first sentence after a cut. On the full fixture 99.9% of these gaps are 13 frames or fewer. The count is kept along each state's best path, so it costs one `u16` per state and the backpointers stay `i16`.
   - **Windows** are 90 s long with a 15 s margin and 1.5× slack on the text budget.
     - A sentence is committed once it ends before the margin.
     - A sentence the path didn't reach starts the next window.
     - A window that commits nothing slides forward by 75 s.
     - Backpointers are `i16`, about 9 MB per window. Aligning a whole chapter at once would need about 10 GB.
   - **Picking up after a cut.** Skip arcs jump at most 6 sentences, and the text position only moves when a window commits. When the audio leaves out more than that, every later window commits nothing: the audio slides on while the text stays at the cut for good. That is how a Graphic Audio dramatization matched 0% in review. So after two windows in a row commit nothing:
     - the aligner greedy-decodes the next 30 s of audio with the same model into a rough transcript;
     - it searches the book's text ahead of the stuck sentence for the stretch that best matches the transcript, scored on shared word n-grams;
     - if the best stretch clears a score floor, the next window starts at that sentence, and the text skipped over stays unmatched; otherwise the window slides on as before.

     It searches only ahead, so a repeated phrase can't pull it backwards.

     As built (`pickup.rs`, `window.rs`):
     - **"Commits nothing"** means commits no sentence with at least half its words matched. At a cut the search often forces one short sentence of the cut text onto the audio after it, with almost no words matched, and counting that as progress delayed every pick-up by a window or more. Such weak sentences, and weak ones trailing a window's last strong one, are held back while the aligner is stuck, and dropped when it picks up past them, so their text stays unmatched.
     - **The transcript** is the greedy decode of the emissions the ring still holds, so there is no second model pass. Each attempt tries, 30 s at a time, all the audio since the last strong sentence or the last failed attempt, and restarts at the start of the first 30 s that clears the floor; the window's star parks whatever comes before the sentence. Trying only the latest 30 s passed over the place a whole-chapter cut resumes, behind the next file's LibriVox announcement. While stuck the ring holds up to about 200 s, 25 MB, instead of 120 s.
     - **The score** is the number of the transcript's word trigrams (normalized words on both sides) that the stretch shares, counting hits within 12 words of one diagonal as one stretch; the floor is 5. The book's trigrams are indexed once, so each 30 s tried costs an argmax over 750 frames and one lookup per transcript word.

     *Alternatives:* wider skip arcs or a bigger text budget. Both stay capped, and their cost grows with the size of the jump, so a cut of several pages still loses the place. Transcribing everything (Whisper) was rejected in decision 1.
9. **Confidence and the two shares, per word.** Sentences stay the unit the search commits and skips, but what counts as matched is the word.
   - **A word's confidence** is the mean posterior over its own token frames. A word the path never reached (a skipped sentence) or that scores below 0.5 is unmatched, never guessed. Task 4.3 checked the floor at word level on the full fixture, against Whisper's times. It doesn't filter mistiming: confidence barely predicts timing error (median 0.996 for words within 0.5 s of Whisper, 0.991 for words further off), so the floor rejects 1.6% of well-timed words and keeps 96.5% of mistimed ones, and any floor from 0.3 to 0.7 behaves alike. What it does filter is text the narrator didn't read: it rejects 35% of the words outside Whisper-confirmed runs, the Gutenberg header among them. It stays at 0.5 for that, at a cost of about 1.6 points of text matched.
   - **Text matched** is matched narrated words over all narrated words. Words in documents the EPUB marks as front or back matter (`epub:type` such as `copyright-page`, `acknowledgments` or `appendix`, or the landmarks nav) are aligned but left out, so unnarrated extras don't sink a good map.
   - **An unnarrated tail is left out too.** Many EPUBs mark nothing, so a bonus chapter or acknowledgments after the last narrated chapter count as body. Text matched leaves out the trailing run of body documents that each have under 10% of their words matched, as long as that run holds at most 15% of the body words. Only a trailing run is left out.
   - **Audio matched** is the share of the audio, cut into 30-second stretches, whose stretch holds at least one matched word. It tells a recording that follows the text, with cuts, from one that doesn't follow it at all, which text matched alone can't: an abridged recording and a truncated one both leave text unmatched.
   - **A run fails** with the share that sank it, and nothing from it is stored or used. When more than one falls short, the reason is the first of:
     - text matched below 50%: *only 41% of the text lined up*;
     - audio matched below 80%: *only 60% of the audio lined up*;
     - an unnarrated tail over 15% of the body words, which means the recording stops early: *the audio ends at 80% of the text*, where 80% is the share of the body words before the tail.
   - **A run that passes below 90% text matched is abridged.** Its map is used at once, with no admin approval, and the sync row says so with its share. At 90% or above it is matched word by word. The bars are constants, tuned by task 4.7.
10. **Output.** Segments of `(spine_index, char_start, char_end, audio_start, audio_end, confidence, words)`. The aligner works on the map's concatenated timeline; the worker converts each `audio_start` to `(audio_file_id, seconds into that file)` before storing it (decision 5).
    - `words` lists each word of the original text in the sentence: its character offset in the sentence, and its start time, or none when the word is unmatched.
    - A sentence with no matched word produces no segment. A segment's `audio_start` is its first matched word's start.
    - **A word's start** is the first frame of its first token on the Viterbi path. The traceback already visits every token, so this costs nothing measurable.
    - **Normalized words.** A word the normalizer expanded (`1886` → *eighteen eighty six*) takes the start of its first expanded word, mapped back through the same offset map as the sentence.
    - **No word end times.** CTC marks a word near its start, so ends are unreliable. A word ends where the next word starts, and the last word ends at the sentence's `audio_end`.

### 4. The aligner runs as a separate process

The new workspace crate `omnisync/` builds a library and an `omnisync` binary.

- **Division of work.** The worker does the text walk, because that code lives in `db`, and writes a manifest: spine texts on the walk's ruler, and the audio files and offsets. It spawns `omnisync align --manifest <path> --model <dir>` and reads JSON lines from stdout: progress events, then segments, then a summary.
- **Isolation.** The child runs at `nice 10` with `min(4, max(1, cores / 2))` threads. Killing it cancels the job.
- **`db` stays independent of ONNX Runtime.** The crate depends on `ort` with the `load-dynamic` feature, so `libonnxruntime` is opened at runtime and no other crate links against it.
- **Timeout:** the larger of 30 minutes and half the book's audio duration, which assumes at least 2× realtime.

*Alternative:* run in process on a blocking thread. Rejected because ONNX Runtime's memory arena would stay in the server for good, a crash would take the server down, and cancelling would be cooperative only.

### 5. Storage

A migration adds two tables:
- `omnisync_maps`: book, `ebook_file_id` and ebook snapshot, the audio source (`all` or `file`), the ordered `audio_file_ids` it resolved to and their snapshot, `model_id`, status, text coverage, audio coverage, progress, error, `requested_by`, `requested_at` and timestamps. Statuses are `queued | running | ready | failed`; a run below the bars ends as `failed` (decision 3, step 9). An abridged map is a `ready` map under 90% text coverage, worked out from the stored share, so it needs no status of its own.
- `omnisync_segments`: `WITHOUT ROWID`, keyed on `(map_id, spine_index, char_start)`, with an index on `(map_id, audio_file_id, audio_start)`.
  - **Audio positions are per file.** `audio_file_id` names the file the sentence starts in, and `audio_start` / `audio_end` are seconds from that file's start. `audio_end` can run past the file's end when a sentence crosses into the next file; the read path adds the file's timeline offset either way. Storing timeline seconds instead would tie every row to one file set, so a later change holding several recordings per EPUB would need a data migration.
  - A `words` BLOB column holds the sentence's word timings, packed:
    - a version byte;
    - then, per word, a `u16` character offset from `char_start` and a `u16` start in 10 ms steps from `audio_start`, little-endian;
    - `0xFFFF` marks an unmatched word.

    The 40-word sentence cap and the 10 ms step keep both fields well inside `u16`.

A 300k-word book is about 15–25k segment rows and about 1.2 MB of packed word timings.

*Alternative:* an `omnisync_words` table with one row per word. Rejected because it is about 20× the rows (around 300k per book, 10–15 MB with its key), and nothing needs to query a single word without its sentence. A lookup finds the sentence by index, then scans at most 40 words.

- **Regenerate inserts a new row** beside the current one. The old row and its segments stay in use until the new one is ready, then go in the same transaction. If the new run fails, including on coverage, the old map stays.
- **Remove deletes** the book's rows and segments, including a queued or running one, whose child is killed. Nothing re-queues on its own, so no tombstone is needed.
- **Cancel deletes** only the book's queued or running row, and kills its child. The ready map and its segments stay.
- **Admin state** lives in settings: `omnisync_enabled` (boolean, off by default) and the model's id, status and error.
- **The `omnisync_` prefix** avoids `alignment`, which already names an endpoint and `db/src/cross_format/alignment.rs`.

### 6. Pairing, identity and staleness

- **One map per book, one pair per map.** A map covers one EPUB file and one audio source. An admin picks both in the generate flow (decision 14); the server never picks a file, from the served EPUB or from anyone's link.
- **Audio sources** are each audio file on its own, plus *all files in `ordinal` order* when the book has more than one. These are exactly the two timelines a link can produce: a narrations link plays its primary file, and a sequence link plays every file in order. Any other subset would match no reader's link, so the flow doesn't offer it and the API refuses it.
- **Which map applies** to a user and a book: the book's map, when it is ready and not stale, its `ebook_file_id` is the source position's `book_file_id`, and the link's timeline holds exactly the map's `audio_file_ids` in the same order. A sequence link matches an *all files* map; a narrations link matches a single-file map over its primary. Every other reader of the book gets the existing tiers.
- **Staleness** covers only the map's own files. Each is fingerprinted with the same `(scan_key, wire etag)` validator links already use ([rule 09](../../../.claude/rules/09-content-validators.md)). A mismatch makes the map unusable at once, and the status reads *out of date*. Nothing re-queues the book; the sync row offers *Regenerate*.
  - A single-file map ignores changes to the book's other audio files, so adding a second narration leaves the first narration's map in use. Readers still re-confirm their links when the book's audio set changes, as today.
  - An *all files* map also goes out of date when an audio file is added to or removed from the book, because sequence links then play a different set.
- **Regenerate** opens the same flow with the current map's pair selected. The admin can keep it or pick a different pair; either way the old map serves its pair until the new one is ready (decision 5).

### 7. A new top tier, snapping to words

`anchor_context` checks for an applicable map first. Both directions find the sentence by binary search, then scan its at most 40 packed words.

- **Ebook → audio.** Find the segment whose character range holds the source offset, then the last matched word starting at or before it. A position before the segment's first matched word, between segments, or on an unmatched word takes the next matched word's start. The result is `(audio_file_id, seconds into the file)`, the shape `reading_progress` stores for audio.
- **Audio → ebook.** The source position is `(book_file_id, seconds)`. Find the segment whose span, from its start to the next segment's start in timeline order, holds that point, then the last matched word whose start is at or before it; a point in the pause before a sentence takes that sentence's first matched word. `char_start` plus the word's offset becomes the fraction and, through `cfi_at_spine_offset` (with `derive=cfi`), the CFI.

Both directions snap to a word start instead of interpolating inside a word. How a gap maps depends on the map:
- **Matched word by word** (90% or more of the text): a gap holding a whole chapter falls through to the existing anchors for that stretch. In a good map such a gap is a chapter the narrator skipped, and the chapter tier places it better than a jump to the next one.
- **Abridged:** a gap of any length takes the next matched word, as an unmatched word does. Gaps are the point of an abridged map, and the chapter tier would interpolate across text the recording doesn't have.

Candidates report `confidence: user_anchored` and `word_matched: true` (decision 8). Devices follow through one rule, `follow_position` in `db/src/cross_format/follow.rs`: a follow-linked book whose ebook resume is a `Candidate` (the listening position is newer) with a fraction. It never writes the candidate back to the ebook row.
- **Kobo:** a newer listening position on a follow-linked book counts toward the book's state clock, so a device already holding the book gets it on its next incremental sync, not only on a full resync. The bookmark carries the listening time.
- **KOReader:** kosync's `get_progress` and the plugin's `get_state` answer with the candidate's XPointer and the listening time. Before this change neither followed a listening position at all.
- **A known echo:** KOReader records the top of the page after any page turn. A reader who follows into mid-page, turns forward and back, then closes, pushes the page top, a few hundred characters before the word, and a following player then resumes up to about 20 s early. Kobo's sentence spans and an untouched KOReader push stay within a second.

Each lands as precisely as its position format allows (a kepub span holds several words).

*Trade-off:* a reader who switches mid-sentence resumes mid-sentence. Snapping to sentence starts would give a listener the sentence's context, at the cost of up to 40 words of repeat; word-level was chosen for precision.

*Alternative:* feed every word into `AnchorMap` as a `(text_frac, audio_frac)` pair and reuse `interpolate`. Rejected because it interpolates across unmatched gaps, which the spec forbids, and builds a 300k-entry map per resume.

### 8. Wire compatibility

- **No new `MappingConfidence` value.** iOS decodes it as a closed enum, so a fourth value would break every shipped build's resume response.
- **`word_matched`.** An optional `word_matched: bool` goes on `CrossFormatCandidate` and on the alignment view. The web client uses it for its copy. The mobile apps ignore it.
- **No permission change.** Generation is admin-only (decision 10), so `UserPermissions` and `AdminUserRow` are untouched.
- **Android** must ignore the unknown `word_matched` key on `CrossFormatCandidate`, as iOS's `Codable` does (see Risks).

### 9. The request queue

The queue is the `queued` rows of `omnisync_maps`, ordered by `requested_at`. It is derived from the tables, so it survives restarts with no separate store.

- **What enqueues:** only `POST /api/books/{uuid}/omnisync`, from an admin, while Omnisync is enabled and its model installed. The body names the pair: an `ebook_file_id`, and an audio source of either `{"all": true}` or `{"file": <audio_file_id>}`. A book that already has a queued or running map answers with the existing request rather than queueing twice. The request is refused when:
  - the book lacks either format;
  - the ebook file isn't one of the book's EPUBs, or the audio file isn't one of the book's audio files;
  - the book isn't in English;
  - Omnisync is off or its model isn't installed.
- **What wakes the runner:** a new request, a map finishing, and boot. At boot a map left `running` returns to `queued` and runs again. That only finishes work someone asked for.
- **Running it:** each book is one `Task::OmnisyncAlign` behind its own semaphore of 1, so at most one map is generated at a time. It does not use the scan semaphore.
- **Turning Omnisync off** deletes the queued rows, kills the running child and deletes its row. Ready maps stay in the tier.
- **Failures** are not retried, including a run that ends below the bars. A failed map shows its reason, and *Regenerate* is the only way to try again.

### 10. Admins only

- **Who may ask.** Admins. The REST handlers check it for generate, regenerate and remove; reading status needs only access to the book.
- **Why no grantable permission.** A map costs an hour or more of host CPU on a Pi, and choosing the pair is a judgement about the library's files. Keeping it with admins removes a migration column, a user-editor grant, a new key on `UserPermissions` for the mobile apps to decode, and the question of capping each user's queue.

*Alternative:* a `can_initiate_omnisync` grant, off by default. Deferred: it can be added later without changing maps or the queue.

### 11. The model bundle

The bundle is a pinned release asset in this repo, `omnisync-model-v1`, already published. It holds:
- `model.onnx`;
- `tokens.tsv` (pieces and scores, exported once from the model's `tokenizer.model`);
- `manifest.json` (sha256 of each file, frame rate, feature settings);
- the CC-BY-4.0 notice.

Turning Omnisync on downloads it to `$OMNIBUS_DATA_DIR/omnisync/models/<id>/` and checks it against hashes pinned in code. A failed download is reported on the admin card, which offers to try again. The generate controls appear only once it is installed. An air-gapped admin can unpack the same bundle there by hand. After a model upgrade, maps made with the old model stay in use, and nothing regenerates them automatically. Their status names the older model, and *Regenerate* re-runs a map with the new one.

### 12. Tooling, all Rust

The `omnisync` binary has three subcommands:
- `align`: the worker protocol.
- `eval --segments --reference`: scores segments against reference word timings. It matches words with the `similar` crate's diff and counts only runs of 3 or more matching words, as the prototype's `compare.py` did. It prints sentence-start and word-start medians, p90s, the shares within 0.5 s and 1 s, the drift slope, and text matched, audio matched and the verdict by the decision 3 rules. `--after-cuts` also scores the first sentence after each cut of the abridged fixture.
- `abridge --plan --reference`: plans the abridged fixture (task 1.15) from the full one and the checked-in cut plan, `test_data/omnisync/abridged_cuts.json`. It cuts at the silence between two reference words, shifts the later reference times, and prints the stretches of each file to keep as ffmpeg filters, the share of the narrated words kept, and where each cut's first sentence lies.

A dev-only `omnibus-db` example builds a manifest from any EPUB and audio files, through the same manifest builder the worker uses, so the aligner can be run and scored on any book before the server has a table for it.

Recipes:
- `just omnisync-model` fetches the bundle into the dev data dir.
- `just omnisync-eval` fetches the model and fixtures, aligns the fixture, scores it against the floors, and runs the real-model tests.
- `just omnisync-smoke` starts a scratch server whose library is the full fixture, then one whose library is the abridged fixture, and drives each over REST: generate a map with the real binary, then check resumed positions both ways against the reference timings. For the abridged one, those are words on both sides of each cut, plus a position inside each cut that holds a whole percent of the book.

The fixture's reference timings are static data checked into the fixture asset (Whisper word times, produced once). No Python runs in CI or ships.

*Deferred:* `bench` and `decode` subcommands, and `just omnisync-eval` as a gating CI job. `eval` already reports the realtime factor, and a greedy-decode test covers feature and model parity.

### 13. Nix and Docker

- **Nix:** `flake.nix` adds nixpkgs' `onnxruntime` to the default shell and sets `ORT_DYLIB_PATH`.
- **Docker:** the image installs the pinned official ONNX Runtime shared library for amd64 and arm64, plus the `omnisync` binary next to `omnibus`, which finds it beside its own executable.
- `cargo deny` is checked for `ort` and its dependencies.

### 14. UI

There are no Figma comps. This section records the mock-up agreed for version 1, and is what the web tasks build. Per DESIGN.md: quiet chrome, no new colors, labels in Space Mono uppercase, and every surface checked in all four themes.

- **Files & Details.** The existing `SyncRow` (rendered for books with both formats) gains one line under `SyncLine` and the *Immersive* button, set off by a hairline. On the left is the label *Omnisync* (600 15px, `ink-0`) over a status in `ink-2`; on the right are the controls.

  | State | Status text | Controls (admins) |
  |---|---|---|
  | Never matched | *Not matched word by word yet.* | *Generate Omnisync Map* |
  | Queued | *Waiting to match · 2 ahead* | *Cancel* |
  | Running | *Matching · 38%*, over a 3px accent progress bar the width of the row | *Cancel* |
  | Ready | *Matched word by word · Book.epub with all files* | *Regenerate*, *Remove* |
  | Ready, abridged | *Matched, abridged · 64% of the text · Book.epub with all files* | *Regenerate*, *Remove* |
  | Out of date | *Out of date · a file changed after Book.epub with all files was matched*, in `bad` (the server doesn't say which file) | *Regenerate*, *Remove* |
  | Failed | *Couldn't match · only 41% of the text lined up*, *· only 60% of the audio lined up*, or *· the audio ends at 80% of the text*, in `bad` | *Generate Omnisync Map* |
  | Not English | *Language not supported yet · English only for now* | none |

  - **Who sees what.** A reader who isn't an admin sees the label and status with no controls, and no line at all on a book that was never matched. Admins see the controls only while Omnisync is on and its model installed (decision 10).
  - **The pair is named** once a map exists (the EPUB file, and *all files* or the single audio file), so a reader on another pair can see why their book isn't matched word by word.
  - **Buttons** are the panel's pills. *Generate Omnisync Map* and *Regenerate* are filled; *Cancel* and *Remove* are unfilled text in `bad`.
  - *Cancel* and *Remove* are different requests. *Cancel* (`DELETE …/omnisync/request`) stops the waiting or running match and leaves a finished map in use, so cancelling a regeneration doesn't cost the reader their map. *Remove* (`DELETE …/omnisync`) deletes the map. Both confirm through the shared `ConfirmDialog`.
  - While a match waits or runs, *Cancel* is the only control, even over a map in use.
  - **The generate flow.** *Generate Omnisync Map* and *Regenerate* open a dialog titled *Generate Omnisync map*, with the lede *Pick the ebook and the audio to match word by word.* and two single-choice groups, each option a bordered row with its size or duration in Space Mono on the right:

    ```
    Generate Omnisync map
    Pick the ebook and the audio to match word by word.

    EBOOK
    ( ) Book.epub                                      312 KB
    ( ) Book (2nd ed).epub                             340 KB

    AUDIOBOOK
    ( ) All files, played in order         3 FILES · 11 H 02 M
    ( ) Part 1.m4b                                   4 H 00 M
    ( ) Part 2.m4b                                   3 H 31 M
    ( ) Part 3.m4b                                   3 H 31 M
    ──────────────────────────────────────────────────────────
    Matching can take an hour or more on a small server.
    One book is matched at a time.
                                        [Cancel]  [Generate]
    ```

    - *Ebook* lists the book's EPUB files. *Audiobook* lists each audio file, with *All files, played in order* first when there is more than one (decision 6).
    - A picked option takes an accent border and the `bg-2` fill.
    - For *Generate*, nothing is selected, and the primary *Generate* button stays disabled until one of each is picked. For *Regenerate*, the current map's pair starts selected.
    - The dialog is its own confirmation, since it states the cost.
  - **Waits** use the shared loading kit ([rule 12](../../../.claude/rules/12-loading-states.md)). The status polls while a map is queued or running.
- **Admin page.** An `OmnisyncCard`, shaped like `PublicReviewsCard`: the title *Omnisync*, the subtitle *Match a book's ebook to its audiobook word by word, so switching formats lands on the same word.*, then a `settings-switch`.
  - **Off:** *Omnisync is off*, with the hint *Turning it on downloads an 85 MB speech model. Nothing is matched until you ask for it on a book's Files tab.*
  - **On:** *Omnisync is on*, with the hint *Turning it off stops and clears anything waiting. Books already matched stay matched.*, then labelled rows:
    - *Model*: *Downloading · 41%* with the ring; or *Ready* over the attribution *NVIDIA NeMo Conformer-CTC small · CC BY 4.0*; or the failure in `bad` (*Couldn't download the model: …*) with a *Try again* button;
    - *Matching*: the book being matched and its percent, when one is;
    - *Waiting*: how many books are queued, when any are.
- **iOS and Android.** Nothing.

*Deferred:* a per-server time estimate in the dialog, and a list of recent failures on the admin card. A failure shows on its own book's row.

### 15. Delivery and proof

The work lands as three pull requests, in order: the aligner, the backend, the web client. Each is finished only when a named check has run the real model on real files (tasks 1.12, 2.16 and 3.8, and for abridged recordings 1.15, 2.19 and 3.10). A fourth pull request, stacked on the web client, archives this change once group 4 has passed.

- **Why slices.** Built layer by layer, nothing runs end to end until the last task, and a stubbed aligner lets every earlier task pass without the model ever running.
- **Where a stub is allowed.** The canned-output binary behind `OMNIBUS_OMNISYNC_BIN` covers the worker's failure paths (non-zero exit, timeout, low coverage) and the Playwright states that a real run reaches too quickly or too slowly to assert on. It never stands in for a milestone's check.
- **Real-model tests don't skip.** They are `#[ignore]`d by name so `just test` and CI leave them out visibly, and `just omnisync-eval` runs them and fails when the model or fixture is missing.
- **What an implementing session can't do** (Raspberry Pi timings, harder recordings, an iOS run) is listed as release gates in tasks group 4, not as prerequisites.

## Benchmarks

Test conditions:
- **Pair:** *Dr Jekyll and Mr Hyde*, LibriVox (2.9 h, 10 files), with the Project Gutenberg EPUB.
- **Reference:** Whisper small.en word timestamps.
- **Machine:** Ryzen 7 7800X3D, CPU only, 4 threads unless noted.
- **Scoring:** start-time error against the reference, for sentence starts and for every word. A word only counts inside a run of 3 or more matching words.

Python numbers include interpreter overhead that the Rust search won't have.

**Speed and accuracy, full book**

| Model | Realtime factor (4 threads, chapter 1) | Full book (8 threads) | Median / p90 | Within 1 s | Off by > 2 s |
|---|---|---|---|---|---|
| wav2vec2-base | 16.8× | 444 s | 0.32 / 0.54 s | 98.2% | 8 |
| **Conformer-CTC small** | **122.6×** | **102 s** | **0.26 / 0.46 s** | **99.1%** | **2** |
| Citrinet-512 | 118.2× | 71 s | 0.30 / 0.50 s | 98.9% | 5 |
| MMS_FA | 6.3× | — | — | — | — |
| Whisper small.en int8 (transcription only) | 10.8× | — | — | — | — |

- With the Conformer, inference is 92% of the time. The search took 0.6 s and decoding 0.4 s for a 16-minute chapter.
- Coverage was 98.2–100% in every chapter.

**Word starts, full book** (the same runs; word timings come from the same pass at no extra cost)

| Model | Words scored | Median / p90 | Within 0.5 s | Within 1 s |
|---|---|---|---|---|
| wav2vec2-base | 25,128 | 0.10 / 0.26 s | 98.0% | 99.8% |
| **Conformer-CTC small** | **25,081** | **0.10 / 0.24 s** | **98.9%** | **99.9%** |
| Citrinet-512 | 25,105 | 0.14 / 0.30 s | 98.6% | 99.9% |

- **Word starts land closer than sentence starts.** A sentence begins after a pause, where the model and Whisper disagree most about when speech begins, and the star token absorbs some of the breath.
- **The reference limits what this can show.** A 0.10 s median is near what Whisper's own timestamps resolve, so these figures put an upper bound on the error and don't show anything finer.
- **Word ends were not measured** (see decision 3, step 10).

**Drift** (Conformer-CTC small): error by fifth of each chapter, median / p90.

| 0–20% | 20–40% | 40–60% | 60–80% | 80–100% |
|---|---|---|---|---|
| 0.26 / 0.46 | 0.28 / 0.48 | 0.26 / 0.44 | 0.24 / 0.42 | 0.26 / 0.48 |

- In the 46-minute chapter, the error's slope is 0.0 ms per minute, and the first and last 5 minutes have medians of 0.18 s and 0.20 s.
- The steady ~0.26 s is an offset against Whisper's word timings, not drift.

**Rejected interpolation strategies** (error against the full alignment)

| Strategy | Audio run through the model | Median | p90 | Within 1 s | Within 10 s |
|---|---|---|---|---|---|
| Chapter-linear (today's tier) | 0% | 8.3 s | 19 s | 7% | 61% |
| Clip every 5 min, on a clock with silences removed | 8% | 1.8 s | 5.8 s | 29% | 96% |
| Clip every 2 min, on a clock with silences removed | 20% | 0.9 s | 2.9 s | 53% | 99% |
| Clip every 1 min, clock time | 39% | 0.35 s | 1.7 s | 75% | 99.5% |
| One clip at switch time (120 trials each way) | 1–2 clips per switch | 0.00–0.01 s | 0.01 s | 99.2–100% | — |

**The Rust aligner, full book** (`just omnisync-eval`)

Same pair and reference as above. Ryzen 7 7800X3D, 4 threads, ONNX Runtime 1.22 from nixpkgs, release build.

| | Rust aligner | Prototype (Conformer), rerun |
|---|---|---|
| Realtime factor (whole book, 4 threads) | 138× (74 s for 2.83 h) | 122.6× on chapter 1 (original run) |
| Coverage | 97.7% | 98.2–100% per chapter (original run) |
| Word starts: median / p90 | 0.08 / 0.20 s | 0.08 / 0.20 s |
| Word starts within 0.5 s / 1 s | 99.0% / 99.87% | 99.0% / 99.87% |
| Sentence starts: median / p90 | 0.19 / 0.40 s | 0.18 / 0.40 s |
| Sentence starts within 1 s | 98.43% (1,191 of 1,210) | 98.63% (1,223 of 1,240) |

- **The prototype column is a rerun**, not the tables above. `align.py --model conformer` and `compare.py`, on the same model bundle, fixture and `reference.jsonl`, give 98.63% of sentence starts within 1 s, with skip arcs off or at 50. The 0.26 s median and 99.1% above don't reproduce against the committed reference: word medians moved by the same step (0.10 to 0.08 s), so those runs were scored against an earlier Whisper reference. Task 1.12's parity bar is this rerun.
- **Every accuracy floor is met**, on the short fixture and on the whole book, and parity holds: sentence starts within 1 s are 0.20 points under the rerun. Before the cap on the blank inside a word (step 8) they were 98.35% (1,191 of 1,211), 0.28 points under, and word starts 99.86% within 1 s; the cap moved no median.
- **The misses are almost all shared.** The prototype misses 17 sentence starts by more than 1 s; the Rust aligner misses the same 17 and three more (counted before the cap; after it, one sentence start fewer is scored and one fewer missed):
  - shared: 15 are 1.0–1.6 s late, each the first words after a long pause, where Whisper's own start time sits early in the silence; 1 is 4 s early mid-chapter; 1 is the heading of *The Last Night*, 7 s early;
  - Rust only: the headings of chapters 3 and 9, placed 9.5 s and 6 s early inside the LibriVox announcement that names the chapter before the reading starts. The title's first hearing wins; the prototype aligned each chapter's file alone and lands both. And one sentence 1.00 s late.
- **Cutting the book at its chapter files by hand** gives 98.59%.
- **A wrong pair** (*The Great Gatsby* against the same audio) matched 0% of the text and failed on coverage.
- **Short fixture** (chapters 3 and 7): word starts 0.08 s median, 98.4% within 0.5 s; sentence starts 0.20 s median, 100% within 1 s; coverage 96.4%.

**The Rust aligner, abridged** (`just omnisync-eval`, step 5)

The full book with nine cuts from `test_data/omnisync/abridged_cuts.json`: a paragraph to a whole chapter, 29.8% of the narrated words (by the Whisper reference) and 2.83 h down to 2.00 h of audio. Same machine, run with nothing else heavy on it (load average 3–4, the aligner's own 4 threads included).

| | Abridged | Bar |
|---|---|---|
| Verdict | abridged | abridged |
| Text matched / share kept | 68.4% / 70.2% (1.7 points under) | within 3 points |
| Audio matched | 99.8% | at least 90% |
| Word starts on the kept text: median / within 0.5 s | 0.07 s / 98.9% (17,361 words) | 0.2 s / 97% |
| Sentence starts on the kept text: median / within 1 s | 0.19 s / 98.7% (834) | 0.5 s / 97% |
| First sentence after each cut: words, median / within 0.5 s | 0.09 s / 98.2% (112 words) | 0.2 s / 97% |
| First sentence after each cut: sentence starts, median / within 1 s | 0.13 s / 100% (9) | 0.5 s / 97% |
| Cuts whose first sentence is scored | 9 of 9 | all |
| Realtime factor (2.00 h of audio) | 136× (53 s) | — |

- **Before the pick-up**, the same fixture matched 25.5% of the text and failed. Under a load average near 10 it took 63–67 s against 63–69 s with the pick-up, and the full book 92 s against 91–98 s, so the pick-up costs no time that shows.
- **Five cuts are picked up** by the greedy decode; skip arcs carry the other four.
- **Cut 2's first sentence needed the cap on the blank inside a word** (step 8). Without it the sentence before the cut, ending on *questions* (`question` + `s`), waited between the two pieces across the next sentence's audio and ended 23 s late, so the next window started past the first sentence after the cut: 8 of 9 cuts scored, and 67.8% of the text matched.

**Harder recordings** (task 4.2)

Two LibriVox recordings, each aligned against a Standard Ebooks edition and a Project Gutenberg one, scored against Whisper small.en as above. Same machine, but shared with other runs (load average 8–25), so the realtime factors are a floor.

| | *A Christmas Carol*, dramatic reading | *Through the Looking-Glass*, solo |
|---|---|---|
| Recording | `christmascarol_1104_librivox`, 5 files, 3.03 h | `looking-glass_1007`, 10 files, 3.12 h |
| What makes it hard | A narrator plus a reader per character; performed laughter and interjections. No music. | The prefatory poem, the chess-problem preamble and the contents aren't narrated. |
| Text matched (Standard Ebooks / Gutenberg) | 96.7% / see below | 97.7% / 97.9% |
| Audio matched, unnarrated tail | 98.9%, 0 | 100%, 0 |
| Verdict | word by word | word by word |
| Word starts: median / p90 / within 0.5 s | 0.08 / 0.21 s / 99.13% (27,276 words) | 0.08 / 0.21 s / 99.12% (28,942 words) |
| Sentence starts: median / within 1 s | 0.16 s / 99.5% | 0.25 s / 96.96% (Standard Ebooks), 96.65% (Gutenberg) |
| Realtime factor, 4 threads | 110× | 108–116× |

- **Both pass 4.2's bars:** at least 95% of word starts within 0.5 s, and every correct pair at 90% text matched or more.
- **Looking-Glass's sentence starts fall just under `eval --check`'s 97% floor.** Fifteen of the 16 misses are our start 1–2 s after Whisper's on the first word after a long pause, where Whisper stretches that word back to the end of the one before: the same reference artefact behind the Jekyll fixture's shared misses. One is a real miss, placed 5.8 s early inside a pause.
- **What goes unmatched** is scattered: short function words, *Mr.* and *Mrs.*, performed laughs (*Ha, ha, ha!*), names the model mishears now and then, and the unnarrated front matter. Standard Ebooks types that front matter `epigraph` and `preamble`, which the exclusion doesn't cover, at a cost of up to 1.5 points. The marked extras (imprint, half-title, list of illustrations, colophon, uncopyright) are all left out. No pair came near 90%, so the exclusion isn't widened.
- **The Gutenberg *Carol* found a bug, since fixed:** its converter put the licence header and four of the five staves in one document, which the boilerplate rule left out whole, so text matched was judged on 9% of the book. A document is now left out only when most of its words are Gutenberg's boilerplate.

**Without chapter pairs** (2026-12-15, six aligner threads, ten commercial M4Bs against their EPUBs)

Each book aligned twice by the same build: cut at the chapter pairs `anchors.rs` gave, then as one stream.

| | Pairs | Text matched: with pairs / one stream | Audio matched: with pairs / one stream |
|---|---|---|---|
| *The Love Hypothesis*, 11.9 h: the audio numbers its front matter, so every pair is three chapters off | 22 | 3.9% / 97.2% | 10.1% / 94.1% |
| *The Warded Man*, GraphicAudio, 12.9 h: 12 tracks labelled as chapters of a 32-chapter book | 12 | 12.1% / 67.5% | 23.1% / 97.4% |
| Eight books whose chapters pair correctly, 3.3–16.9 h | 8–76 | equal within 0.05 points | equal within 0.11 points |

- **Word times agree too.** On seven of the eight, at most 5 words per book differ by more than 0.5 s, of 30,000 to 153,000.
- **The eighth hid a decoding fault.** *All These Worlds* holds 2.7 s more samples than its timeline, about 35 ms at each chapter join. Seeking to each pair reset the drift, and one stream let it build. With the samples held to the file's timestamps (decision 3, step 4) one stream stays within 0.05 s of the paired run at the median, from start to end.
- **The dramatization is the first full-cast recording measured** (task 4.7). It matched 49–80% of every narrated chapter, so it passes as abridged. Spot checks on both sides of its cuts are still to do.

**Raspberry Pi projection** (to be replaced by measurement, task 4.1)

These assume a Pi 5 is 6–10× slower than 4 desktop cores, and a Pi 4 a further 2–3× slower.

| | Pi 5 | Pi 4 |
|---|---|---|
| Realtime factor | 12–20× | 4–7× |
| One 20 h book | 60–100 min | 3–5 h |
| One 11 h book (typical) | 35–55 min | 1.5–2.75 h |

## Risks / Trade-offs

- **[Few recordings measured]** One clean narrator, a dramatic reading with a reader per character, and a solo recording with unnarrated front matter all align word by word (Benchmarks); a full-cast dramatization passes as abridged, its cuts not yet spot-checked; music and commercial abridgements are still unmeasured. → Before release, spot-check that dramatization and measure a commercial abridgement (task 4.7), and commercial EPUBs with their narrations (task 4.2). The two bars fail a map that doesn't line up, and readers keep today's sync.
- **[Abridged maps reach readers unchecked]** A partial map is used without an admin's approval, and in a heavily cut book a gap can send a reader pages ahead. → The sync row says the map is abridged and how much of the text matched, and *Remove* takes it out of use at once.
- **[Picking up after a cut lands on the wrong passage]** A repeated phrase can look like the place the audio resumed. → The search looks only ahead, the best stretch must clear a score floor, and a map that lands wrong often loses audio matched and fails the 80% bar. The abridged fixture (task 1.15) checks word accuracy on both sides of each cut.
- **[A hopeless pair costs more time]** Picking up after a cut retries the search through a recording that never lines up. → Each attempt costs one greedy decode of 30 s, and the run's time limit still applies. Stopping a hopeless run early is tracked in #3343.
- **[Pi numbers are projections]** Conformer attention may scale differently on ARM. → Benchmark on a real Pi 5 and Pi 4 (task 4.1). The release gate is at least 10× realtime on a Pi 5. Citrinet and the int8 export are the fallbacks.
- **[Search parameters were tuned at 50 fps]** The star penalty and skip-arc cost were tuned for wav2vec2, and the Conformer run didn't use skip arcs. → Resolved: task 4.3 re-ran the perturbation probe with the Conformer at 25 fps, and the values hold with margin (decision 3, step 8).
- **[Host load from requests]** An admin could queue dozens of books, and each takes an hour or more on a Pi. → One book at a time, under `nice`; the generate dialog says a map can take an hour or more; the admin switch drops the queue.
- **[One pair per book]** Readers of another EPUB, or of another narration, get today's sync even though the book has a map. → The sync row names the mapped pair, so the reason is visible. More maps per book are a later change, and per-file audio positions (decision 5) keep it additive.
- **[A reader's link doesn't match the pair the admin picked]** For example, the admin maps all files but readers linked the book as narrations. → The admin sees the files and picks the pair deliberately; *Regenerate* can change it.
- **[Android decoding]** If the Android app decodes `CrossFormatCandidate` strictly, the new `word_matched` key breaks its resume call. → Check the Android decoder in `clients/android/` and fix it with the backend change if it is strict (task 2.10).
- **[Good maps labelled abridged]** Commercial EPUBs carry text no narrator reads: acknowledgements, an author's note, a sample of the next book, sometimes inside body documents with no `epub:type`. Those count against text matched, and could push a complete recording under 90% and into the abridged label: in review, *A Court of Frost and Starlight* scored 86% on a bonus chapter, acknowledgments and praise after the narrated end. → The unnarrated tail is left out (decision 3, step 9). Task 4.2 measures text matched on commercial-style books; if complete pairs land under 90%, widen the front- and back-matter exclusion.
- **[Mid-sentence resume]** Word-level resume drops a listener into the middle of a sentence (decision 7). → Accepted for precision; a short lead-in can be added later without changing maps.
- **[Model hosting]** GitHub might be unreachable, or the install air-gapped. → Hash-pinned bundle and a documented manual install. Failure leaves today's sync in place.
- **[ONNX Runtime fails to load]** → The feature reports itself unavailable on the admin card. Nothing else is affected.
- **[Progress is stored per format, not per file]** A reader switching between two EPUBs of one book can feed the wrong file's CFI. → Map selection checks `book_file_id`, so the map only reads positions from its own EPUB. The underlying issue is out of scope.

## Migration Plan

1. The migration creates tables and settings, and Omnisync is off by default. So upgrading changes nothing until an admin turns it on and generates a map.
2. The aligner, the backend and the web client land as three pull requests (decision 15). Until the web client lands, Omnisync can only be turned on through the admin REST route, so the first two change nothing for a server left alone. Kobo and KOReader support arrives with the backend. The iOS and Android apps don't change. Online, they receive map-backed positions through the existing endpoint.
3. **Rollback:**
   - Removing a book's map restores its previous behavior at once.
   - Turning Omnisync off stops new work but keeps finished maps in use.
   - Downgrading the server leaves the tables unused (migrations are forward-only), and the model under `$OMNIBUS_DATA_DIR/omnisync/` can be deleted.

## Open Questions

- Whether turning Omnisync off should also take finished maps out of use. It doesn't in version 1, so an admin can stop the CPU cost without losing what was paid for.
- Later releases:
  - a library-wide or automatic generation option;
  - iOS and Android support with an offline map;
  - one map per EPUB, holding timings for each recording, so every EPUB and narration of a book can be matched;
  - book-owned file structure (which files form a recording), edited by admins and editors instead of declared in each reader's link;
  - a grantable permission so users other than admins can generate maps.
- The default thread count on 4-core hosts. This is tuned from the Pi runs and doesn't change behavior.
