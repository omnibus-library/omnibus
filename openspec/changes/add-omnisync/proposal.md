# Proposal

## Why

A reader who switches between a book's ebook and its audiobook resumes on the right chapter at best. Every mapping tier today (`linear`, `chapter_anchored`, `user_anchored`) interpolates between sparse anchors, so mid-chapter the landing spot is typically 6–20 seconds off, and minutes off on the linear tier. Omnisync matches the two formats word by word, so reading to a word and opening the audiobook starts at that word, and the reverse.

Two findings make this feasible now. Forced alignment with NeMo's Conformer-CTC small model processes audio at 123× realtime on 4 desktop cores, which projects to roughly 1–1.5 hours per 20-hour book on a Raspberry Pi 5. On a LibriVox test book, 98.9% of word starts landed within 0.5 seconds and 99.9% within 1 second, with no drift across a 46-minute chapter. Word timings come out of the same pass that matches sentences, at no measurable extra cost. Sparse-anchor interpolation, the cheaper alternative, never reaches that accuracy at a useful saving (see design.md, *Benchmarks*).

That is still an hour or more of CPU per book on low-end hosts, so generation in version 1 happens only when an admin asks for it, for a pair of files the admin picks, one book at a time.

## What Changes

- **Word-level sync.** A book whose ebook and audiobook have an Omnisync map resumes across formats on the matched word:
  - in the web reader and player, including immersive reading;
  - on Kobo and KOReader devices with follow mode on, through the server's existing sync paths.
- **Generation on an admin's request only.**
  - The **Files & Details** tab of the web book page gets a *Generate* button for admins on books with both formats. It becomes *Regenerate* once a map exists, and there is a *Remove* action.
  - *Generate* opens a flow listing the book's EPUB files and audio sources. The admin picks one of each, nothing preselected, and sees roughly how long it will take before confirming.
  - Nothing generates a map automatically: not scans, new or changed files, links, restarts or model changes.
  - Requests run one book at a time, in the order they were made.
- **One pair per book.** A map covers one EPUB file and one audio source: either all audio files in order, or a single file. These are the two timelines a reader's link can produce. A reader maps by word when they read that EPUB and their link plays that audio; every other reader of the book keeps today's sync. Readers keep linking files as they do today.
- **Admin setting.**
  - A new Admin page card turns Omnisync on and off, downloads the model, and shows the book in progress and the queue.
  - The generate controls show only while it is on, and only to admins.
  - Turning Omnisync off hides the controls and cancels pending work. Maps already made stay in use.
- **Graceful fallback.** A book with no usable map (never generated, queued, failed, out of date, or not in English) maps through the existing tiers exactly as today. Text with no matching audio, such as front matter, appendices or audio credits, maps to the next matched word, never to a guessed one.
- **A 90% coverage floor.** A generation that matches less than 90% of the ebook's narrated words fails with the share it reached, and is never used. A failed regeneration leaves the previous map in use.
- **Visible status on the web.** The sync row in Files & Details says *Matched word by word* (naming the mapped pair), *Waiting*, *Matching…* with progress, *Out of date*, or why a book has no map, including when too little of the text matched.
- **The map outranks declared sync points.** User-declared sync points stay stored, and are used again if the map goes out of date or is removed.
- **A map never turns sync on.** The reader must still have linked the book's formats, as today.
- **Web only in version 1.**
  - The iOS and Android apps get no Omnisync controls, status or offline map, and need no change.
  - Their online cross-format resume keeps calling the existing endpoint and receives whatever position the server maps.
- **REST API:**
  - `MappingConfidence` keeps its three values.
  - Resume and alignment responses gain an optional `word_matched` flag.
  - New routes read a book's Omnisync status, queue a generation for a chosen pair, remove a map, and read or change the admin setting.
  - Older clients keep working unchanged.
- **Aligner.** A new Rust workspace crate and binary, `omnisync/`, does the alignment with ONNX Runtime. It runs in the worker as a separate process, the way ffmpeg runs today. The model (CC-BY-4.0) is downloaded when an admin enables the feature, not shipped in the image.
- **Out of scope:**
  - automatic or library-wide generation;
  - iOS and Android support, including offline switching;
  - read-along highlighting. The map stores every word's start time, so it can come later without regenerating maps;
  - languages other than English;
  - EPUB3 media-overlay export;
  - more than one map per book, so a second EPUB or a second narration can be matched too. Maps store audio positions per file, so this can come later without migrating them;
  - moving file linking from each reader onto the book;
  - letting users other than admins generate maps.

## Capabilities

### New Capabilities

- `omnisync`: word-level position sync between a book's ebook and audiobook. It covers:
  - how a mapped position resumes across formats on the web and on synced devices;
  - how an admin asks for a map and picks its files, which readers it serves, how requests queue, and when a map stops being used;
  - how text or audio with no counterpart maps;
  - how Omnisync ranks against the existing tiers and declared sync points;
  - the status readers and admins see on the web;
  - what the mobile apps do in version 1.

### Modified Capabilities

<!-- None: openspec/specs/ holds no cross-format sync capability yet. -->

## Impact

- **New crate `omnisync/`.** A library plus a binary for alignment, benchmarking and evaluation. New dependencies: `ort` (ONNX Runtime) and an FFT crate. `flake.nix` provides `onnxruntime`, and the Docker image ships `libonnxruntime` and the `omnisync` binary.
- **db:**
  - a new migration adding `omnisync_maps`, `omnisync_segments` and the settings columns;
  - a new `db/src/omnisync/` module;
  - a new top tier in `db/src/cross_format/resume.rs` (`anchor_context`);
  - a new `Task::OmnisyncAlign` and a request queue in `db/src/worker/`.
- **shared:**
  - an optional `word_matched` on `CrossFormatCandidate` and the alignment view;
  - new Omnisync wire types, including the generate request's pair.
- **server:**
  - new routes under `/api/books/{uuid}/omnisync` and `/api/admin/omnisync`, admin-only for generate and remove;
  - `just openapi-gen`.
- **Kobo and KOReader:** no code change beyond the tier. `apply_follow_link_span` and kosync's `xpointer_for` already go through `resume_candidate`.
- **frontend-js:**
  - the Files & Details `SyncRow` / `SyncLine` status and generate controls;
  - the generate dialog, where an admin picks the ebook file and audio source;
  - a new admin Omnisync card.
- **omnibus-ios and Android:** not supported in version 1, and no code change. The new optional field is ignored by existing decoders.
- **Test fixtures:** a public-domain LibriVox and Project Gutenberg pair with reference timings, published as a `fixtures-vN` release asset. The model files are mirrored as a pinned release asset.
- **Figma comps** for the sync-row states and the admin card are a prerequisite to the web UI tasks.
