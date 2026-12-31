/*
 * epub-reader-glue.js — Omnibus epub.js bridge.
 *
 * Depends on three globals that MUST be loaded as siblings BEFORE this file:
 *   - `ePub`  (epubjs@0.3.93)  — vendored at ./epub.min.js
 *   - `JSZip` (jszip@3.10.1)   — vendored at ./jszip.min.js
 *   - `OmnibusSharedHighlights` — ./shared-highlights.js, others' highlights:
 *     drawn, grouped and hit-tested the same way in the web reader
 *
 * The host page (`reader.html`) sets two optional callbacks on `window`:
 *   - `__omnibusOnRelocate(json)` — invoked (debounced) on every epub.js
 *     "relocated" event with a JSON string containing CFI + page/chapter
 *     data so the host can update the bottom bar and persist position.
 *   - `__omnibusOnStatus(state)` — invoked with "ready" once the first page
 *     paints, or "error" if the book fails to open/render. Lets the host
 *     drive a loading/error UI instead of leaving a blank viewer.
 * Same-origin .epub fetch is performed by epub.js via XHR, so the session
 * cookie is sent automatically.
 *
 * Public surface: window.OmnibusReader
 *   init(elementId, fileUrl, opts)  opts = { cfi?, fontSize?, theme?,
 *                                           fontFamily?, fontsHref?,
 *                                           lineHeight?,
 *                                           maxWidth?, justify?, spread?,
 *                                           minSpreadWidth?,
 *                                           allowScriptedContent?,
 *                                           locationsKey? }
 *                                   fontsHref is the reader's self-hosted
 *                                   @font-face sheet, linked inside every
 *                                   section; fontFamily absent/null means
 *                                   Original — no override at all.
 *   next()
 *   prev()
 *   setFontSize(px)
 *   setTheme(name)
 *   setFont(family|null)            null clears the override (Original)
 *   setLineHeight(value)
 *   setMargins(maxWidth)
 *   setJustify(on)
 *   setSpread(mode)                 "none" (single column) or "auto"
 *                                   (epub.js pairs columns once the stage
 *                                   reaches the threshold init was given)
 *   addAnnotation(cfiRange, color)
 *   removeAnnotation(cfiRange)
 *   clearAnnotations()
 *   setSharedHighlights([{ id, cfi, createdAt, text, hasNote }])
 *                                   marks others' highlights, replacing the last
 *                                   list; apart from the annotations above
 *   clearSharedHighlights()
 *   openSharedHighlight(id|null)    tints the line of the highlight with this id
 *                                   while its list is open
 *   requestToc()                    re-emits __omnibusOnToc
 *   display(target)                 navigate to a TOC href or CFI (also the
 *                                   target of in-book content-link taps —
 *                                   see installContentLinkNav())
 *   clearSelection()                drop the live selection
 *   copyText(text)                  clipboard write
 *   shareText(text)                 navigator.share, clipboard fallback
 *   exportQuoteCard(json)           canvas PNG → <a download>
 *   shareQuoteCard(json)            canvas PNG → navigator.share(files),
 *                                   download fallback
 *   copyQuoteCardImage(json)        canvas PNG → clipboard, download fallback
 *   destroy()
 *
 * Selection API (host-drawn selection; see the engine below):
 *   beginSelectionAt(x, y)          long-press: select the token at a point
 *   extendSelectionTo(x, y, fx?)    drag from the anchor — by the word from
 *                                   a long press, by the character from a
 *                                   handle; resting the finger (`fx`, the
 *                                   touch itself when it is not the caret)
 *                                   at the page's edge turns it and runs the
 *                                   range on
 *   beginEdgeDrag(edge)             pin the opposite edge for a handle drag
 *   endSelectionDrag()              settle and re-emit with `existing`
 *   clearSelection()
 *
 * Selection callbacks:
 *   - `__omnibusOnSelection(json)` — the live range, as
 *     { cfiRange, text, rects: [{x,y,width,height}], start, end, existing,
 *       dragging } in HOST-WINDOW coordinates. One rect per visual line, of
 *     the text on the page in front of the reader only; `start`/`end` are
 *     the caret boxes the host hangs its handles off, each null while that
 *     end of the range is on another page.
 *   - `__omnibusOnSelectionCleared(_)` — the range collapsed (tap-away,
 *     the page turned away from it), so the host can drop its selection UI.
 * Highlight callback:
 *   - `__omnibusOnAnnotationTap(json)` — a tap on the reader's own highlight, a
 *     dotted line under others', or both, as { cfiRange, rects, line }:
 *     `cfiRange` and its rows are the reader's own there (null and none
 *     without one); `line` is { ids, passages: [{ text, ids }], rects }, every
 *     highlight on the line with its notes grouped by passage, or null off
 *     every line. Rows are in host-window coordinates, on this page only.
 * Table-of-contents callback:
 *   - `__omnibusOnToc(json)` — invoked once the book is ready (and on
 *     requestToc()), with a flat [{ label, href, level }] array.
 * Native-share shims (optional; native hosts only):
 *   - `__omnibusOnShareText(text)` / `__omnibusOnShareImage(json)` — when
 *     defined, shareText/shareQuoteCard route here instead of the Web Share
 *     API (absent in WKWebView) and the host presents the OS share sheet.
 *     The image payload is { name, dataUrl } with a base64 PNG data URL.
 */
(function () {
  "use strict";

  var book = null;
  var rendition = null;
  var shared = window.OmnibusSharedHighlights.create(function () {
    return rendition;
  });
  // Memoized once the package metadata is loaded; see `bookIsRTL`.
  var bookIsRTLMemo = null;
  var relocateTimer = null;
  var locationsReady = false;
  // A seek that arrived before the locations pass — the follow jump on a
  // book's first open, where the pass takes seconds. Applied when the pass
  // lands; dropped by any navigation first (the reader's own move outranks it).
  var pendingSeek = null;
  // The host's id for the parked seek, and for the last one applied or dropped.
  // Relocates carry the latter, so the host stops re-sending a seek to a
  // rebooted page once it is no longer parked here.
  var pendingSeekId = null;
  var settledSeekId = null;
  // Whether this book has reported a position yet; see applyPendingSeek.
  var relocateEmitted = false;
  // False while an initial CFI restore is still settling — mutes emitRelocate
  // so the first-pass landing (a page or two off until fonts/theme reflow) is
  // never persisted as reading progress.
  var restoreSettled = true;
  // True from a CFI restore until its first post-settle emission — that
  // emission re-states the restored position and is tagged `echo` so the
  // host renders it without persisting it or moving `restoreCFI` (see
  // emitRelocate; mirrors frontend-js/src/vendor/reader/epub-reader-glue.js).
  var restoreEchoPending = false;
  // The page the restore's echo re-stated: the same page again with no
  // navigation since is the settle chain landing late, not movement (see
  // emitRelocate).
  var restoreEchoCfi = null;
  // Counts `relocated` events, so a deferred emission can tell one arrived.
  var relocatedSeq = 0;
  // How long unmute holds the echo tag for the corrective redisplay's own
  // `relocated` — just past the relocate debounce.
  var UNMUTE_FALLBACK_MS = 450;
  var unmuteFallbackTimer = null;
  // True from the first resize-driven "resized" event of a rotation/resize
  // burst until the corrected redisplay that follows it has been reported —
  // mutes every relocate in between (issue #2081). A rotation re-paginates
  // but is not reading movement: epub.js's own window-resize handler and
  // installStageResizeWatch's ResizeObserver each re-display the pre-resize
  // CFI through a plain, uncorrected `rendition.display()`, so left unmuted
  // the host would see relocates that both land off the actual page (no
  // nudgeToTarget correction) and both look like real movement (no echo).
  var resizeSettling = false;
  var resizeCorrectionTimer = null;
  var resizeCorrectionTarget = null;
  // Bumped by cancelResizeCorrection() and by each runResizeCorrection()
  // invocation, so a superseded correction chain (a user turn mid-burst, or
  // a second resize burst starting before the first settled) can tell it's
  // stale and skip its landing rather than stomping a newer relocate with a
  // stale echo. iOS's glue has no shared displayToken to reuse for this the
  // way the web copy does.
  var resizeCorrectionGen = 0;
  var RESIZE_CORRECTION_DEBOUNCE_MS = 200;
  var tocFlat = [];
  var currentTheme = "dark";
  // Reading typography, tracked because the highlight geometry depends on it
  // — the leading between lines is what a mark has to grow to cover.
  var currentFontSize = 19;
  var currentLineHeight = 1.6;
  // Whether the section iframe runs scripts. Only then can we await the
  // iframe's `fonts.ready`, which is what makes the settle short enough to
  // hide behind a fade rather than a long blank.
  var scriptedContentAllowed = false;
  // Re-paginates when the viewer CONTAINER resizes without a window resize —
  // epub.js only listens for window resize, so the immersive audio dock
  // appearing/disappearing mid-read (which shrinks/grows `.rd-stage`) would
  // otherwise leave the last line of prose clipped behind stale pagination.
  var stageResizeObserver = null;
  var stageResizeTimer = null;
  // Backstop timer for scheduleAnnotationRepaint(); see repaintAnnotations.
  var annotationRepaintTimer = null;
  // Live host-drawn selection, or null. See the selection engine below.
  var sel = null;
  var selEmitRaf = 0;
  // Spine item the reader is in, as the part of a CFI before its "!". Used to
  // skip annotations that can't be on this page without resolving them.
  var currentSectionBase = null;

  function emitStatus(state) {
    if (typeof window.__omnibusOnStatus === "function") {
      try {
        window.__omnibusOnStatus(state);
      } catch (e) {
        /* ignore handler errors */
      }
    }
  }

  function teardown() {
    if (relocateTimer) {
      clearTimeout(relocateTimer);
      relocateTimer = null;
    }
    if (unmuteFallbackTimer) {
      clearTimeout(unmuteFallbackTimer);
      unmuteFallbackTimer = null;
    }
    if (stageResizeTimer) {
      clearTimeout(stageResizeTimer);
      stageResizeTimer = null;
    }
    if (annotationRepaintTimer) {
      clearTimeout(annotationRepaintTimer);
      annotationRepaintTimer = null;
    }
    if (resizeCorrectionTimer) {
      clearTimeout(resizeCorrectionTimer);
      resizeCorrectionTimer = null;
    }
    resizeSettling = false;
    resizeCorrectionTarget = null;
    if (stageResizeObserver) {
      try {
        stageResizeObserver.disconnect();
      } catch (e) {
        /* ignore teardown errors */
      }
      stageResizeObserver = null;
    }
    cancelTurnAnim();
    endSectionTurn();
    endSettleFade();
    locationsReady = false;
    pendingSeek = null;
    pendingSeekId = null;
    settledSeekId = null;
    relocateEmitted = false;
    sectionRanges = null;
    tocFlat = [];
    sel = null;
    currentSectionBase = null;
    dropFlatCache();
    if (selEmitRaf) {
      cancelAnimationFrame(selEmitRaf);
      selEmitRaf = 0;
    }
    if (rendition) {
      try {
        rendition.destroy();
      } catch (e) {
        /* ignore teardown errors */
      }
      rendition = null;
    }
    if (book) {
      try {
        book.destroy();
      } catch (e) {
        /* ignore teardown errors */
      }
      book = null;
    }
    bookIsRTLMemo = null;
  }

  function flattenToc(items, out) {
    if (!items) return;
    for (var i = 0; i < items.length; i++) {
      out.push(items[i]);
      if (items[i].subitems) flattenToc(items[i].subitems, out);
    }
  }

  // The TOC entry a position in spine item `href` sits in. Several entries can
  // share one spine item, so with `cfi` and a `placer` for that item's
  // document ({ doc, cfiOf(el) }) the one whose anchor is last at or before
  // the position wins; an anchor that can't be placed keeps the item's last
  // entry.
  function findChapter(href, cfi, placer) {
    if (!tocFlat.length || !href) return null;
    var clean = href.split("#")[0];
    var hits = [];
    for (var i = 0; i < tocFlat.length; i++) {
      if ((tocFlat[i].href || "").split("#")[0] === clean) hits.push(i);
    }
    if (!hits.length) return null;
    var at = hits.length > 1 ? entryAtOrBefore(hits, cfi, placer) : hits[0];
    return { index: at + 1, total: tocFlat.length, title: tocFlat[at].label.trim() };
  }

  function entryAtOrBefore(hits, cfi, placer) {
    var last = hits[hits.length - 1];
    if (!cfi || !placer || !placer.doc) return last;
    var at = -1;
    try {
      var cmp = new ePub.CFI();
      for (var h = 0; h < hits.length; h++) {
        var href = tocFlat[hits[h]].href || "";
        var hash = href.indexOf("#");
        // No fragment: the entry opens the spine item.
        if (hash >= 0) {
          var el = placer.doc.getElementById(href.slice(hash + 1));
          if (!el) return last;
          if (cmp.compare(placer.cfiOf(el), cfi) > 0) continue;
        }
        at = hits[h];
      }
    } catch (e) {
      return last;
    }
    // Ahead of every anchor: the item's first entry is the nearest name.
    return at >= 0 ? at : hits[0];
  }

  // A placer for the rendered section at spine `index`, or null.
  function renderedPlacer(index) {
    try {
      var all = rendition ? rendition.getContents() : [];
      for (var i = 0; i < all.length; i++) {
        if (all[i].sectionIndex === index && all[i].document) {
          var c = all[i];
          return { doc: c.document, cfiOf: function (el) { return c.cfiFromNode(el); } };
        }
      }
    } catch (e) {
      /* no rendered sections */
    }
    return null;
  }

  // First and last whole-book location index of each spine section, derived
  // once the locations pass lands. epub.js knows how the whole book paginates
  // but not where a section begins and ends inside that, which is what
  // "N pages left in this chapter" needs.
  var sectionRanges = null;

  function buildSectionRanges() {
    sectionRanges = null;
    if (!book || !book.locations) return;
    var list = book.locations._locations;
    if (!list || !list.length) {
      // `save()` is the public form of the same array — used when a future
      // epub.js drops the private field.
      try {
        list = JSON.parse(book.locations.save());
      } catch (e) {
        return;
      }
    }
    if (!list || !list.length) return;
    var ranges = {};
    for (var i = 0; i < list.length; i++) {
      // Everything before the "!" step of a location CFI is its spine base.
      var base = String(list[i]).split("!")[0];
      if (ranges[base]) ranges[base].last = i;
      else ranges[base] = { first: i, last: i };
    }
    sectionRanges = ranges;
  }

  // Pages between this one and the end of its section. 0 means "unknown or
  // already on the last page", which the host renders as no label at all.
  function pagesLeftInSection(cfi, index) {
    if (!sectionRanges || !cfi) return 0;
    var range = sectionRanges[String(cfi).split("!")[0]];
    if (!range) return 0;
    var left = range.last - index;
    return left > 0 ? left : 0;
  }

  function buildRelocateData(location) {
    var cfi = location && location.start ? location.start.cfi : undefined;
    var pct = location && location.start ? Math.round((location.start.percentage || 0) * 100) : 0;
    var page = 0;
    var totalPages = 0;
    var pagesLeft = 0;
    if (locationsReady && book && book.locations) {
      page = book.locations.locationFromCfi(cfi) || 0;
      totalPages = book.locations.total || 0;
      pagesLeft = pagesLeftInSection(cfi, page);
    }
    var ch =
      location && location.start
        ? findChapter(location.start.href, cfi, renderedPlacer(location.start.index))
        : null;
    return {
      cfi: cfi,
      // Where the page on screen ends: how far others' highlights are asked for.
      endCfi: (location && location.end && location.end.cfi) || null,
      page: page + 1,
      totalPages: totalPages,
      pct: pct,
      // epub.js sets `atEnd` when the displayed range reaches the last page
      // of the last spine item — `pct` alone tops out below 100 because it
      // tracks the *start* of the visible range.
      atEnd: !!(location && location.atEnd),
      chapter: ch ? ch.index : 0,
      totalChapters: ch ? ch.total : tocFlat.length,
      chapterTitle: ch ? ch.title : "",
      chapterPagesLeft: pagesLeft,
      settledSeek: settledSeekId,
    };
  }

  // Watch the mount element for container-driven size changes (the immersive
  // dock reflowing `.rd-stage`) and re-run epub.js pagination. Skips the
  // initial observe callback (rendition display is still settling) and
  // debounces so a CSS transition only re-paginates once, at its final size.
  function installStageResizeWatch(elementId) {
    if (typeof ResizeObserver !== "function") return;
    var el = document.getElementById(elementId);
    if (!el) return;
    var lastW = el.clientWidth;
    var lastH = el.clientHeight;
    stageResizeObserver = new ResizeObserver(function () {
      var w = el.clientWidth;
      var h = el.clientHeight;
      if (w === lastW && h === lastH) return;
      lastW = w;
      lastH = h;
      if (stageResizeTimer) clearTimeout(stageResizeTimer);
      stageResizeTimer = setTimeout(function () {
        stageResizeTimer = null;
        if (!rendition) return;
        try {
          rendition.resize();
        } catch (e) {
          /* ignore resize races during teardown */
        }
        // A height-only change (the audio dock) can keep the column count,
        // which is exactly the reflow epub.js does not reframe marks for.
        scheduleAnnotationRepaint();
      }, 120);
    });
    stageResizeObserver.observe(el);
  }

  function init(elementId, fileUrl, opts) {
    opts = opts || {};
    scriptedContentAllowed = !!opts.allowScriptedContent;

    if (typeof ePub !== "function") {
      emitStatus("error");
      throw new Error("OmnibusReader.init: global `ePub` is not available");
    }

    teardown();

    try {
      book = ePub(fileUrl, { openAs: "epub" });
      alignReplacementsOnOpen(book);

      // Font assets become data: in epub.js's replacement table before the
      // first section renders — see inlineFontReplacements. Guarded on
      // identity: a teardown+init for another book may supersede this one
      // while `opened` is pending.
      var patchedBook = book;
      var fontsPatched = book.opened.then(
        function () {
          return patchedBook === book ? inlineFontReplacements(patchedBook) : 0;
        },
        function () { return 0; }
      );
      installFontSerializeHook(patchedBook, fontsPatched);

      var renderOpts = {
        width: "100%",
        height: "100%",
        flow: "paginated",
        spread: "auto",
        // Without `allow-scripts` on the section iframe, WebKit dispatches NO
        // events to listeners inside it — gestures AND text selection are dead
        // on iOS. The iOS host opts in (its books are the user's own
        // library); the web client keeps the stricter sandbox since desktop
        // engines still fire parent-attached listeners.
        allowScriptedContent: !!opts.allowScriptedContent,
      };
      // Only when given, so a host that doesn't care keeps epub.js's default.
      if (typeof opts.minSpreadWidth === "number" && opts.minSpreadWidth > 0) {
        renderOpts.minSpreadWidth = opts.minSpreadWidth;
      }
      rendition = book.renderTo(elementId, renderOpts);

      installGestureNav();
      rendition.on("rendered", shared.render);
      installContentEnhancements();
      installContentLinkNav();
      installStageResizeWatch(elementId);

      // The page's colours are the reader's own — see `applyThemeColors` and
      // the baseline stylesheet — rather than epub.js themes.
      //
      // `themes.select` was the wrong tool: it appends a per-theme <style> to
      // each section head and never removes or reorders one, so the ground came
      // from whichever theme was appended last, not from the selected one. Once
      // all four had been visited every later switch left the page on the
      // fourth one's ground while the ink and the host chrome followed the
      // selection — Light ink on a black page.
      currentTheme = opts.theme || "dark";
      applyHostGround(currentTheme);
      shared.setInk(foregroundColorForTheme(currentTheme));
      currentFontsHref = opts.fontsHref || null;
      // Nothing has rendered yet, so the content hook applies both on first paint.
      currentFontFamily = opts.fontFamily || null;

      if (opts.fontSize) {
        rendition.themes.fontSize(opts.fontSize + "px");
        currentFontSize = opts.fontSize;
      }
      if (opts.lineHeight) currentLineHeight = Number(opts.lineHeight) || currentLineHeight;
      if (opts.lineHeight) rendition.themes.override("line-height", opts.lineHeight);
      if (opts.maxWidth) setMargins(opts.maxWidth);
      if (opts.justify !== undefined) setJustify(opts.justify);
      if (opts.spread) rendition.spread(opts.spread);
      // Last, so the mark geometry is derived from the typography the book
      // actually opened with rather than from the defaults.
      applyMarkStyles();
    } catch (e) {
      emitStatus("error");
      return;
    }

    // Page numbers come from epub.js "locations" — a whole-book pagination
    // pass that takes seconds on desktop and much longer in the mobile
    // WebView. Cache the result per book (keyed by the host-supplied
    // `locationsKey`, the book uuid) so only the very first open pays it.
    // Storage failures (quota, private mode) and corrupt entries just fall
    // back to regeneration. Caveat: replacing a book's file under the same
    // uuid can leave slightly stale page numbers until the entry is cleared.
    var locationsCacheKey = opts.locationsKey ? "omn.locs::" + opts.locationsKey : null;
    book.ready
      .then(function () {
        tocFlat = [];
        if (book.navigation && book.navigation.toc) {
          flattenToc(book.navigation.toc, tocFlat);
        }
        emitToc();
        var cached = null;
        if (locationsCacheKey) {
          try {
            cached = window.localStorage.getItem(locationsCacheKey);
          } catch (e) { /* storage unavailable */ }
        }
        if (cached) {
          try {
            book.locations.load(cached);
            return null;
          } catch (e) { /* corrupt cache — regenerate below */ }
        }
        return book.locations.generate(1024).then(function () {
          if (locationsCacheKey) {
            try {
              window.localStorage.setItem(locationsCacheKey, book.locations.save());
            } catch (e) { /* quota/unavailable — regenerate next open */ }
          }
        });
      })
      .then(function () {
        locationsReady = true;
        buildSectionRanges();
        // Re-emit now that each entry can carry its page and percent.
        emitToc();
        // Re-emit current location now that locations are resolved so the
        // host gets real page numbers on first load. An echo: it
        // re-states the position, it doesn't report movement.
        if (rendition && rendition.location) {
          emitRelocate(rendition.location, true);
        }
        applyPendingSeek();
      })
      .catch(function () {
        emitStatus("error");
      });

    // Restoring a saved position must go through the same settle-then-
    // redisplay correction as TOC/link navigation: the first-pass display
    // measures a freshly rendered iframe whose metrics still shift (webfont
    // swap, injected book CSS), landing a page or two off — and the relocate
    // that follows would persist that drifted position over the real one.
    // Relocates stay muted (restoreSettled) until the corrective redisplay
    // lands, and `ready` is deferred to the same moment: the first-pass
    // landing, the fonts/CSS reflow, and the correction all happen behind
    // the opaque loading overlay instead of flashing in view. Books without
    // saved progress paint (and report ready) immediately.
    var initialCfi = opts.cfi || null;
    restoreSettled = !initialCfi;
    restoreEchoPending = !!initialCfi;
    restoreEchoCfi = null;
    // Cleared by the fail-open below, retiring a settle chain still running.
    var restoreLive = true;
    var restoreCurrent = function () {
      return restoreLive;
    };
    rendition.display(initialCfi || undefined).then(
      function () {
        if (!initialCfi) {
          emitStatus("ready");
          return;
        }
        var r = rendition;
        var unmute = function () {
          // Identity check: a teardown+init for another book may have
          // swapped the rendition while this restore was settling.
          if (rendition !== r || restoreSettled) return;
          restoreSettled = true;
          emitStatus("ready");
          // A relocate already in flight (debounce pending) carries the
          // freshest measured landing and will emit now that the mute is
          // lifted — don't shadow it with a snapshot. Otherwise emit the
          // measured current location; `rendition.location` can echo the
          // display target rather than the rendered viewport, so it is
          // only the fallback.
          if (relocateTimer) return;
          // The corrective redisplay's own `relocated` can still be a frame
          // out, and must land as the echo too: state the landing now without
          // spending the tag, which lapses only if none comes.
          var seq = relocatedSeq;
          unmuteFallbackTimer = setTimeout(function () {
            unmuteFallbackTimer = null;
            if (rendition !== r || relocatedSeq !== seq || relocateTimer) return;
            restoreEchoPending = false;
          }, UNMUTE_FALLBACK_MS);
          var loc = null;
          try {
            loc = rendition.currentLocation();
          } catch (e) {
            /* not ready yet */
          }
          if (loc && loc.start) {
            emitRelocate(loc, true);
          } else if (rendition.location) {
            emitRelocate(rendition.location, true);
          }
        };
        redisplayWhenSettled(initialCfi, restoreCurrent)
          .then(function () {
            if (!restoreCurrent()) return;
            return nudgeToTarget(initialCfi);
          })
          .catch(function () {
            /* keep the first-pass landing */
          })
          .then(unmute);
        // Fail-open: if the settle chain ever hangs (an epub.js display that
        // never resolves), the mute must not permanently stop progress
        // persistence, nor the deferred ready leave the loading overlay up
        // forever — worst case reverts to the uncorrected landing. The chain
        // is retired first, so a redisplay it issues late can't move the
        // page after the echo has been spent.
        setTimeout(function () {
          restoreLive = false;
          unmute();
        }, 4000);
      },
      function () {
        emitStatus("error");
      }
    );

    rendition.on("relocated", function (location) {
      relocatedSeq++;
      if (relocateTimer) {
        clearTimeout(relocateTimer);
      }
      relocateTimer = setTimeout(function () {
        relocateTimer = null;
        emitRelocate(location);
      }, 400);
    });

    // epub.js's Rendition.onResized emits this, then immediately issues its
    // own plain, uncorrected `display(e || this.location.start.cfi)` — the
    // pre-resize position, at the moment this fires, since `location` isn't
    // re-measured until that display resolves. Anchor the correction on the
    // same fallback so it targets the same pre-resize page epub.js does.
    rendition.on("resized", function (size, cfiOverride) {
      var target =
        cfiOverride ||
        (rendition && rendition.location && rendition.location.start
          ? rendition.location.start.cfi
          : null);
      scheduleResizeCorrection(target);
    });

    // A new section means new text nodes, so every block flattened off the
    // old ones is dead weight. Its stored highlights are attached by now,
    // and the first of them anywhere is what carries the mark patch in.
    rendition.on("rendered", function () {
      dropFlatCache();
      if (patchMarkRects()) repaintAnnotations();
    });

    rendition.on("relocated", function (location) {
      // A selection belongs to the passage, not to the page it was made on.
      // A drag turning the page under it carries its own geometry; otherwise
      // it stays while any of it is still in front of the reader — a
      // rotation re-paginated — and goes once the page has turned away from
      // it, which is the moment Books drops one too.
      // `emitSelection` clears on its own once a settled range has nothing
      // left in front of the reader, so this is one geometry walk, not two.
      if (sel && !sel.inDrag) emitSelection(false);
      try {
        currentSectionBase = String(location.start.cfi).split("!")[0];
      } catch (e) {
        currentSectionBase = null;
      }
    });

    // Arrow keys page the book when the content iframe has focus. Key events
    // inside the iframe never bubble to the host document (so the host's
    // keydown handler can't see them) — epub.js forwards them here instead.
    const prevPageKeys = new Set(["ArrowLeft", "ArrowUp", "H", "K"]);
    const nextPageKeys = new Set(["ArrowRight", "ArrowDown", "L", "J"]);
    rendition.on("keyup", function (e) {
      if (!e || !e.key) return;
      // Letter keys arrive lowercase without Shift; uppercase single-char keys
      // so h/j/k/l match the sets (arrow-key names are multi-char, unchanged).
      var k = e.key.length === 1 ? e.key.toUpperCase() : e.key;

      if (prevPageKeys.has(k)) {
        prev();
        e.preventDefault?.();
      } else if (nextPageKeys.has(k)) {
        next();
        e.preventDefault?.();
      }
    });
  }

  // `isEcho` marks an emission that re-states a position the host already
  // knows (the restore settle, a resize/rotation's corrected landing)
  // rather than reporting movement. The host renders echoes but must not
  // persist them or move `restoreCFI`: an echo write stamps a fresh clock
  // on an unmoved position, which out-orders a newer counterpart-format
  // position at the cross-format clock gate (see `RelocateData.isMovement`
  // in ReaderWebView.swift). The first emission after a CFI restore is an
  // echo even when it arrives through the debounced relocated handler, so
  // the flag is consumed here rather than trusted to the call sites — and
  // never by an explicit echo while the settle emission is still due, which
  // would spend it and leave that one to write.
  function emitRelocate(location, isEcho) {
    if (!restoreSettled || resizeSettling) return;
    var echo = !!isEcho;
    var data = buildRelocateData(location);
    if (restoreEchoPending) {
      if (!echo || (!relocateTimer && !unmuteFallbackTimer)) {
        restoreEchoPending = false;
        echo = true;
      }
      restoreEchoCfi = data.cfi || null;
    } else if (!echo && restoreEchoCfi !== null) {
      // Any movement ends it, so returning to the restored page still writes.
      if (data.cfi === restoreEchoCfi) {
        echo = true;
      } else {
        restoreEchoCfi = null;
      }
    }
    data.echo = echo;
    if (data.cfi && typeof window.__omnibusOnRelocate === "function") {
      relocateEmitted = true;
      window.__omnibusOnRelocate(JSON.stringify(data));
    }
  }

  // The reader's own move outranks a parked seek, and an applied one is done.
  function dropPendingSeek() {
    if (pendingSeek === null) return;
    pendingSeek = null;
    settledSeekId = pendingSeekId;
    pendingSeekId = null;
  }

  function next() {
    if (!rendition) return;
    restoreEchoCfi = null;
    dropPendingSeek();
    cancelResizeCorrection();
    return rendition.next();
  }

  function prev() {
    if (!rendition) return;
    restoreEchoCfi = null;
    dropPendingSeek();
    cancelResizeCorrection();
    return rendition.prev();
  }

  var sectionTurnStyleInstalled = false;

  // Keep the outgoing section's pixels over epub.js while it clears the old
  // iframe, lays out the adjacent section, and positions its landing page.
  // Without this atomic hand-off, a previous-section turn briefly exposes the
  // first page of that section before manager.prev() scrolls to its last page.
  function installSectionTurnStyle() {
    if (sectionTurnStyleInstalled || !document.head) return;
    sectionTurnStyleInstalled = true;
    var style = document.createElement("style");
    style.id = "__omnibus_section_turn";
    style.textContent =
      "::view-transition-old(root),::view-transition-new(root){animation:none;}" +
      "::view-transition-new(omnibus-page){animation:none;z-index:1;}" +
      "html.omn-section-next::view-transition-old(omnibus-page){" +
        "animation:omn-section-next 240ms cubic-bezier(.22,.72,.18,1) both;z-index:2;}" +
      "html.omn-section-prev::view-transition-old(omnibus-page){" +
        "animation:omn-section-prev 240ms cubic-bezier(.22,.72,.18,1) both;z-index:2;}" +
      "@keyframes omn-section-next{to{transform:translateX(-100%);}}" +
      "@keyframes omn-section-prev{to{transform:translateX(100%);}}" +
      "@media(prefers-reduced-motion:reduce){" +
        "html.omn-section-next::view-transition-old(omnibus-page)," +
        "html.omn-section-prev::view-transition-old(omnibus-page){animation:none;}}";
    document.head.appendChild(style);
  }

  function reportSectionLocation(result) {
    if (result && result.then) {
      result.then(reportTurnCommitted, reportTurnCommitted);
    } else {
      reportTurnCommitted();
    }
  }

  var sectionTurnInFlight = false;
  var sectionTurnToken = 0;

  // Mark a section turn in flight so new gestures can't capture a scroll
  // base mid-layout (or fight the View Transition overlay). Returns the
  // matching release; a fail-open timeout clears a turn whose promises
  // never settle so gestures can't end up permanently disabled.
  function beginSectionTurn() {
    var token = ++sectionTurnToken;
    sectionTurnInFlight = true;
    var release = function () {
      if (sectionTurnToken === token) sectionTurnInFlight = false;
    };
    setTimeout(release, 1500);
    return release;
  }

  // Reset every bit of section-turn state (teardown, or a book swap while
  // a turn was mid-flight): the gesture gate, the direction classes, and
  // the container's view-transition-name, so a later mount starts clean
  // and no other future View Transition accidentally captures the page.
  function endSectionTurn() {
    sectionTurnToken++;
    sectionTurnInFlight = false;
    document.documentElement.classList.remove("omn-section-next", "omn-section-prev");
    if (rendition && rendition.manager && rendition.manager.container) {
      rendition.manager.container.style.viewTransitionName = "";
    }
  }

  // Whether the spine has a section on the `dir` side of the one being
  // shown. Defaults to true on any surprise so the manager keeps the last
  // word — callers only use `false` to skip a turn entirely.
  function hasAdjacentSection(manager, dir) {
    try {
      var view = manager.views && manager.views.last && manager.views.last();
      var section = view && view.section;
      if (!section) return true;
      return !!(dir > 0 ? section.next() : section.prev());
    } catch (e) {
      return true;
    }
  }

  // Cross a spine boundary explicitly. A requestAnimationFrame hand-off is
  // unreliable here because WKWebView can stop scheduling frames immediately
  // after the final compositor transform is cleared. Returns false without
  // turning when there is no adjacent section (the book's first/last page):
  // the manager call would be a no-op there, stranding the resisted drag
  // offset on screen — and the View Transition would slide a snapshot of
  // the page over an identical copy of itself.
  function turnAcrossSection(dir) {
    if (!rendition || !rendition.manager) return false;
    var manager = rendition.manager;
    if (!hasAdjacentSection(manager, dir)) return false;
    cancelResizeCorrection();
    var release = beginSectionTurn();
    var runTurn = function () {
      return dir > 0 ? manager.next() : manager.prev();
    };
    // The View Transition snapshots the destination the moment its update
    // callback settles. The manager resolves when the incoming section has
    // *laid out*, which is a frame before it has painted — snapshotting there
    // is what showed a blank frame mid-turn through the front matter, where
    // every page is its own spine item (#2295).
    var runTurnPainted = function () {
      return Promise.resolve(runTurn()).then(afterPaint);
    };

    // A same-document View Transition captures the old iframe before
    // manager.prev()/next() synchronously clears it, waits for the returned
    // layout promise, then reveals only the fully positioned destination.
    // The named page snapshot continues in the swipe direction; everything
    // else renders as a static snapshot of the settled destination for the
    // ~240ms transition (the page counter catches up when reportLocation
    // fires after the update).
    if (typeof document.startViewTransition === "function" && manager.container) {
      installSectionTurnStyle();
      manager.container.style.viewTransitionName = "omnibus-page";
      var turnClass = dir > 0 ? "omn-section-next" : "omn-section-prev";
      document.documentElement.classList.add(turnClass);
      var transition = null;
      try {
        transition = document.startViewTransition(runTurnPainted);
      } catch (e) {
        document.documentElement.classList.remove(turnClass);
      }
      if (transition) {
        var updated = transition.updateCallbackDone;
        if (updated && updated.then) {
          updated.then(function () {
            reportTurnCommitted();
          }, function () {
            /* manager failure is reported by epub.js */
          });
        }
        var finished = transition.finished;
        if (finished && finished.then) {
          finished.then(function () {
            document.documentElement.classList.remove(turnClass);
            release();
          }, function () {
            document.documentElement.classList.remove(turnClass);
            release();
          });
        } else {
          release();
        }
        return true;
      }
    }

    // Call the manager immediately instead of queueing through rendition.
    // Its built-in prev() waits for layout before positioning the last page of
    // the prior section; its next() similarly lands at the next section start.
    var result = runTurn();
    reportSectionLocation(result);
    if (result && result.then) {
      result.then(release, release);
    } else {
      release();
    }
    return true;
  }

  // The self-hosted @font-face sheet for the reader's named faces, handed in as
  // `opts.fontsHref` — iOS passes its bundled `omnibus-reader://app/reader-fonts.css`,
  // web the equivalent `/assets/reader-fonts/reader-fonts.css`. Webfonts don't
  // cascade into the section iframe, so the sheet is linked inside every
  // section. Absent → nothing is linked and the named stacks degrade to Georgia.
  var currentFontsHref = null;

  // Reader-owned `font-family` stack, or null for Original (no override — the
  // publisher's faces win). Applied per section by applyFontFamily.
  var currentFontFamily = null;

  // Upsert the per-section font override. The rule is `body,body *` so a named
  // face beats element-level publisher rules (Apple Books parity), and under
  // Original the element is left EMPTY rather than given `inherit` or a var()
  // fallback: any declaration on `body *`, even `inherit`, flattens publisher
  // fonts, and an unset custom property computes to `unset` = `inherit`.
  function applyFontFamily(doc) {
    if (!doc || !doc.head) return;
    var style = doc.getElementById("__omnibus_font");
    if (!style) {
      style = doc.createElement("style");
      style.id = "__omnibus_font";
      doc.head.appendChild(style);
    }
    style.textContent = currentFontFamily
      ? "body,body *{font-family:" + currentFontFamily + "!important;}"
      : "";
  }

  // Repaint the marks once a face change has actually reflowed the section.
  // Force style+layout first so faces declared a moment ago start loading —
  // read earlier, `fonts.ready` is the already-settled promise and the repaint
  // lands on the fallback-font layout.
  function armFontRepaint(doc) {
    try {
      void doc.documentElement.offsetHeight;
      if (doc.fonts && doc.fonts.ready && doc.fonts.ready.then) {
        doc.fonts.ready.then(scheduleAnnotationRepaint, function () {});
      }
    } catch (e) {
      /* detached section */
    }
  }

  // Inject the book's own stylesheets as inline <style>. epub.js rewrites each
  // section `<link>` to a `blob:` URL, but the sandboxed iframe's opaque origin
  // can't load a parent-minted blob (and the app CSP blocks fetching it too),
  // so the publisher CSS silently drops and prose renders as UA defaults. We
  // instead read the CSS straight out of epub.js's in-memory archive (JSZip)
  // and inline it — an inline <style> the iframe honours. Fire-and-forget and
  // fully guarded so a parsing hiccup can never stall or break the render.
  function inlineBookStylesheets(doc) {
    try {
      if (!book || !book.archive || !book.packaging || doc.__omnibusBookCss) {
        return;
      }
      doc.__omnibusBookCss = true;
      var manifest = book.packaging.manifest || {};
      var resources = book.resources;
      var paths = [];
      Object.keys(manifest).forEach(function (id) {
        var item = manifest[id];
        if (item && item.type === "text/css" && item.href) {
          try {
            paths.push(book.resolve(item.href));
          } catch (e) {
            /* unresolvable href — skip */
          }
        }
      });
      paths.forEach(function (path) {
        // Nothing comes back for a sheet the zip lacks; the rest still go in.
        var read = book.archive.getText(path);
        if (!read) return;
        read
          .then(function (css) {
            if (!css || !doc.head) return;
            var style = doc.createElement("style");
            style.setAttribute("data-omnibus-book-css", "");
            // The sheet's url()s are relative to the sheet, and inline they
            // would resolve against the section: point them at epub.js's
            // copies of the book's files, as it does for the <link> it rewrites.
            style.textContent = resources
              ? resources.substitute(css, path)
              : css;
            // Prepend so book CSS sits ahead of the reader baseline, which
            // only touches html/body and should win any tie (e.g. hyphens).
            doc.head.insertBefore(style, doc.head.firstChild);
          })
          .catch(function () {
            /* unreadable asset — leave prose on UA defaults */
          });
      });
    } catch (e) {
      /* never let styling break rendering */
    }
  }

  // epub.js drops a file it can't read from replacementUrls, which shifts every
  // later copy one place off its asset: chapters, sheets and fonts then all get
  // the next file's copy. Rebuild the table by asset as soon as it is filled,
  // before epub.js rewrites the book's sheets with it. A file the book lacks
  // keeps no copy, so its link stays as written and the host still hears of it.
  function alignReplacementsOnOpen(b) {
    var replacements = b.replacements;
    b.replacements = function () {
      var self = this;
      var res = self.resources;
      var fill = res.replacements;
      res.replacements = function () {
        return fill.apply(res, arguments).then(function (urls) {
          var cache = (self.archive && self.archive.urlCache) || {};
          res.replacementUrls = res.urls.map(function (href) {
            return cache[self.resolve(href)];
          });
          return urls;
        });
      };
      return replacements.apply(self, arguments);
    };
  }

  var FONT_EXT_RE = /\.(woff2|woff|ttf|otf|ttc)$/i;
  var FONT_MIME = {
    woff2: "font/woff2",
    woff: "font/woff",
    ttf: "font/ttf",
    otf: "font/otf",
    ttc: "font/collection",
  };

  // Whether an asset is a font: the manifest type when the publisher got it
  // right, the extension when it did not (media types for fonts are all over
  // the map in real books).
  function isFontAsset(item) {
    var href = String((item && item.href) || "").split(/[?#]/)[0];
    var type = String((item && item.type) || "");
    return (
      FONT_EXT_RE.test(href) ||
      /^(font\/|application\/(x-)?font|application\/vnd\.ms-opentype)/i.test(type)
    );
  }

  function fontMimeFor(href) {
    var m = /\.([a-z0-9]+)$/i.exec(String(href).split(/[?#]/)[0]);
    return (m && FONT_MIME[m[1].toLowerCase()]) || null;
  }

  // Re-point every font asset in epub.js's replacement table from the blob:
  // it minted to a data: URI, then regenerate the CSS blobs from the patched
  // table. The section's own <link> stylesheet then carries data: @font-face
  // sources from birth. This has to happen BEFORE the section is serialized:
  // the browser requests a section's fonts during epub.js's first layout of
  // it, before any content hook runs, so a copy added later — however it is
  // ordered — cannot stop the blob: request the web CSP's `font-src` refuses
  // (no `blob:`; `data:` is allowed). Resolves to the number of assets
  // re-pointed and never rejects.
  function inlineFontReplacements(b) {
    try {
      var res = b && b.resources;
      if (!res || !b.archive || !res.assets || !res.urls || !res.replacementUrls) {
        return Promise.resolve(0);
      }
      // alignReplacementsOnOpen keeps the parallel arrays in step; should they
      // fall out of it anyway, the book is left to epub.js's own copies.
      if (res.replacementUrls.length !== res.urls.length) return Promise.resolve(0);
      var jobs = [];
      res.assets.forEach(function (item, i) {
        if (!isFontAsset(item)) return;
        var mime = fontMimeFor(item.href);
        var read;
        try {
          read = b.archive.getBase64(b.resolve(item.href)); // undefined when missing
        } catch (e) {
          read = null;
        }
        if (!read || !read.then) return;
        jobs.push(
          read.then(
            function (dataUri) {
              if (!dataUri) return 0;
              // epub.js's mime table predates woff2; stamp the real type.
              res.replacementUrls[i] = mime
                ? dataUri.replace(/^data:[^;,]*/, "data:" + mime)
                : dataUri;
              return 1;
            },
            function () {
              return 0; /* unreadable entry — leave the blob: alone */
            }
          )
        );
      });
      if (!jobs.length) return Promise.resolve(0);
      return Promise.all(jobs).then(function (counts) {
        var n = counts.reduce(function (a, c) { return a + c; }, 0);
        if (!n) return 0;
        return res.replaceCss().then(
          function () { return n; },
          function () { return n; }
        );
      });
    } catch (e) {
      return Promise.resolve(0);
    }
  }

  // Every section waits for the font table, then is re-substituted from the
  // ORIGINAL serialized markup — the `output` epub.js's own serialize hook
  // received and wrote `section.output` from synchronously; ours resolves
  // later and so wins. Section.render awaits hook promises, which is what
  // makes the first section deterministic rather than a race with the
  // rendition's display queue.
  function installFontSerializeHook(b, patched) {
    if (!b.spine || !b.spine.hooks || !b.spine.hooks.serialize) return;
    b.spine.hooks.serialize.register(function (output, section) {
      return patched.then(function (n) {
        if (n && b.resources && typeof output === "string") {
          section.output = b.resources.substitute(output, section.url);
        }
      });
    });
  }

  // Reader-owned hyperlink colour. Apple/Kindle paint links with their own
  // accent and ignore the publisher's — so links stay a consistent, legible
  // colour instead of whatever hue (or `:hover` red) a given book's CSS ships.
  // Theme-aware: a dark-ground blue would wash out on the light/sepia grounds.
  function linkColorForTheme(name) {
    switch (name) {
      case "light":
      case "sepia":
        return "#2f6fd0";
      default:
        return "#6fa8e6";
    }
  }

  // Reader-owned foreground. Publisher styles often put `color` directly on a
  // classed body (e.g. Calibre's `.calibre{color:#000}`), whose specificity
  // beats epub.js's plain `body` theme rule.
  function foregroundColorForTheme(name) {
    switch (name) {
      case "light":
        return "#2a2725";
      case "black":
        return "#ffffff";
      case "sepia":
        return "#3b3029";
      default:
        return "#f5f3f0";
    }
  }

  // Page grounds, keyed by theme token. Mirrored by the per-theme `--rd-page`
  // token in theme.css and by `Palette.readerPage` in the iOS design system —
  // change all three together or the chrome strips stop matching the page.
  // Black matches Apple Books' dark reading theme on macOS: a pure-black page
  // under bright #ffffff text.
  var PAGE_GROUNDS = {
    light: "#fcfbfa",
    dark: "#201e1b",
    black: "#000000",
    sepia: "#ede4d0",
  };

  function backgroundColorForTheme(name) {
    return PAGE_GROUNDS[name] || PAGE_GROUNDS.dark;
  }

  // Push the current theme's reader-owned colours into a section as CSS vars
  // the baseline stylesheet reads. Runs per section and on every theme swap.
  //
  // A variable rather than a stylesheet swap is the whole point: one rule reads
  // it, so a theme change is a value changing in place and can never turn into
  // a cascade race between the ground the reader left and the one it picked.
  function applyThemeColors(doc) {
    if (doc && doc.documentElement) {
      doc.documentElement.style.setProperty(
        "--omn-bg",
        backgroundColorForTheme(currentTheme)
      );
      doc.documentElement.style.setProperty(
        "--omn-fg",
        foregroundColorForTheme(currentTheme)
      );
      doc.documentElement.style.setProperty(
        "--omn-link",
        linkColorForTheme(currentTheme)
      );
    }
  }

  // Per-section content enhancement, registered on epub.js's content hook so it
  // runs for every rendered spine item. The Apple/Kindle-parity fixes the
  // sandboxed iframe would otherwise drop: the book's own stylesheet,
  // hyphenation for justified prose (off by CSS default), the reader's own
  // faces loaded *inside* the iframe, and the reader's `font-family` override
  // layer — empty under Original, so the publisher's faces win. A book's
  // *embedded* faces are not handled here and cannot be: they are requested
  // during the section's first layout, before this hook ever runs (see
  // inlineFontReplacements).
  function installContentEnhancements() {
    if (!rendition || !rendition.hooks || !rendition.hooks.content) return;
    rendition.hooks.content.register(function (contents) {
      var doc = contents.document;
      if (!doc || !doc.head) return;

      inlineBookStylesheets(doc);

      // Hyphenation needs a language for its dictionary; inherit the book's,
      // defaulting to English, without clobbering a per-document `lang`.
      var meta = book && book.packaging && book.packaging.metadata;
      var lang = (meta && meta.language) || "en";
      if (doc.documentElement && !doc.documentElement.getAttribute("lang")) {
        doc.documentElement.setAttribute("lang", lang);
      }

      if (currentFontsHref && !doc.getElementById("__omnibus_fonts")) {
        var link = doc.createElement("link");
        link.id = "__omnibus_fonts";
        link.rel = "stylesheet";
        link.href = currentFontsHref;
        doc.head.appendChild(link);
      }

      applyThemeColors(doc);

      // Reader baseline / override layer. The split mirrors Apple Books and
      // Kindle: the reading system owns colour (and font, size, spacing,
      // margins, justification — set elsewhere), while the publisher keeps
      // structure — weight, style, headings, alignment, indents, small-caps.
      //
      // Appended last, and `!important` on both ground and ink so a publisher
      // hue can't override the theme. Include `body` itself: descendants
      // inheriting from a publisher-coloured, classed body otherwise stay black
      // in Black/Dark themes. Only *real* links — `a` with an `href` — get the
      // reader's accent. Scoping to `[href]` also spares body text that
      // Gutenberg wraps in a self-closing *named* anchor (`<a id="chapN"/>`, no
      // href), which the HTML parser leaves open across the chapter.
      //
      // The ground is one rule over `html,body` only — never `body *`, which
      // would paint every element its own opaque box.
      if (!doc.getElementById("__omnibus_baseline")) {
        var style = doc.createElement("style");
        style.id = "__omnibus_baseline";
        style.textContent =
          "html,body{-webkit-hyphens:auto;-ms-hyphens:auto;hyphens:auto;}" +
          "html,body{background:var(--omn-bg,#201e1b)!important;}" +
          "body,body *{color:var(--omn-fg,#f5f3f0)!important;}" +
          "a:not([href]){cursor:auto;}" +
          "a[href]{color:var(--omn-link,#4a86d8)!important;text-decoration:none;}" +
          // WebKit's own touch selection is what made selecting a sentence
          // feel like a fight: its long-press recogniser and the drag-to-turn
          // handler claim the same touch, and its handles and loupe are laid
          // out against the iframe's full multi-column width, so they land in
          // the wrong column. The host switches WebKit's text interaction off
          // for the whole view (#2655); this keeps the section unselectable
          // beneath that, so the glue's selection engine owns the range and
          // the host draws it.
          "html,body,body *{-webkit-user-select:none!important;" +
          "user-select:none!important;-webkit-touch-callout:none!important;}";
        doc.head.appendChild(style);
      }

      applyFontFamily(doc);
      armFontRepaint(doc);
    });
  }

  // ── Host-drawn text selection ──────────────────────────────────────
  // The glue owns the *range*; the host owns every pixel of it. WebKit's
  // selection is switched off at the web view, and the section kept
  // unselectable beneath that (see the baseline stylesheet), so this engine
  // reads geometry out of the DOM and the host draws the tint,
  // the handles, and the menu as real UIKit layers — which is what makes
  // selecting a sentence feel like the rest of the phone rather than like a
  // web page inside it.
  //
  // Everything crossing the bridge is in HOST-WINDOW coordinates: the host
  // has no notion of the section iframe, which in paginated flow is as wide
  // as the whole chapter and slides under the viewport as pages turn.
  //
  // Two granularities, the way the system text view has two. The long press
  // and the drag that follows it move by the *word*, so the finger aims at a
  // phrase; the handles that come up afterwards move by the *character*, so
  // a comma can be left out and a word can be split. And a range may run
  // across pages: hold a handle at the edge and the page turns under it.

  // A selection boundary lands between tokens, and a token is a run of
  // non-space characters — punctuation included.
  //
  // Letters-and-digits was the obvious granule and the wrong one: a boundary
  // could then never land on a full stop, a comma or a quotation mark, so the
  // end of a sentence was literally unreachable and a lone dash could not be
  // selected at all.
  function isSpace(ch) {
    return ch === "" || /\s/.test(ch);
  }

  // Where a token may not run past. Anything else — a <span>, an <em>, a
  // footnote link — is inline markup that a token can legitimately cross.
  var BLOCK_TAGS = {
    P: 1, DIV: 1, LI: 1, BLOCKQUOTE: 1, SECTION: 1, ARTICLE: 1, ASIDE: 1,
    TD: 1, TH: 1, DD: 1, DT: 1, FIGCAPTION: 1, PRE: 1, BODY: 1,
    H1: 1, H2: 1, H3: 1, H4: 1, H5: 1, H6: 1,
  };

  function blockRootOf(node) {
    var el = node && node.nodeType === 1 ? node : node && node.parentNode;
    while (el && el.nodeType === 1) {
      if (BLOCK_TAGS[el.nodeName]) return el;
      el = el.parentNode;
    }
    return null;
  }

  // A block's text as one string, plus the map back to (text node, offset).
  // Token boundaries are then plain string arithmetic, and a word broken
  // across inline markup — `<em>hel</em>lo`, or a mid-word footnote anchor —
  // is still one token rather than two. A line the page breaks — a <br>, a
  // nested block — adds a space no segment owns, so a token never runs across
  // it and `flatPointAt` never lands inside it.
  function flatten(root, doc) {
    var walker = textWalker(doc, root);
    var probe = doc.createRange();
    var segs = [];
    var text = "";
    var lastBlock = null;
    var node;
    while ((node = walker.nextNode())) {
      if (node.nodeType !== 3) {
        text += " ";
        continue;
      }
      if (!node.data || !node.data.length) continue;
      // Text the page never shows — a hidden page-number marker, a <style>
      // left in the body — would otherwise weld onto the word beside it.
      // Undrawn whitespace stays, as in `textLayout`: it still parts the
      // words either side of it.
      if (/\S/.test(node.data) && !nodeDraws(probe, node)) continue;
      var block = blockRootOf(node);
      if (blockBreak(lastBlock, block)) text += " ";
      lastBlock = block;
      segs.push({ node: node, at: text.length, len: node.data.length });
      text += node.data;
    }
    return { text: text, segs: segs };
  }

  // Flattened blocks, keyed by the element they were built from.
  //
  // `extendSelectionTo` runs on every `touchmove`, and `blockRootOf` stops at
  // the nearest block tag — which in a book whose chapter is one undivided
  // <div> (plenty are) is the whole chapter. Rebuilt per event, that is the
  // chapter's text concatenated sixty times a second.
  //
  // Safe to hold across a drag: the index is node identity and offsets, plus
  // which nodes draw at all — and neither re-pagination nor a typography
  // change hides or shows text. Only a new section does, which is what
  // `rendered` below invalidates on.
  var flatCache = typeof Map === "function" ? new Map() : null;

  function flattenCached(root, doc) {
    if (!flatCache) return flatten(root, doc);
    var hit = flatCache.get(root);
    if (hit) return hit;
    var flat = flatten(root, doc);
    flatCache.set(root, flat);
    return flat;
  }

  function dropFlatCache() {
    if (flatCache) flatCache.clear();
  }

  function flatIndexOf(flat, node, offset) {
    for (var i = 0; i < flat.segs.length; i++) {
      if (flat.segs[i].node === node) return flat.segs[i].at + offset;
    }
    return -1;
  }

  // Where two segments meet, a start belongs to the one after and an end to
  // the one before: hidden text dropped from between them would otherwise
  // land inside the range, and its CFI would anchor on the marker.
  function flatPointAt(flat, index, isStart) {
    for (var i = 0; i < flat.segs.length; i++) {
      var seg = flat.segs[i];
      var segEnd = seg.at + seg.len;
      if (isStart ? index < segEnd : index <= segEnd) {
        return { node: seg.node, offset: Math.max(0, index - seg.at) };
      }
    }
    var last = flat.segs[flat.segs.length - 1];
    return last ? { node: last.node, offset: last.len } : null;
  }

  // The whole token under a caret, as a Range.
  //
  // Snapping to tokens is what makes the first drag feel deliberate: the
  // selection never stops mid-word, so it always reads as a phrase, and the
  // reader can aim at a word rather than at a character. Apple Books and
  // Kindle both select at this granularity for exactly that reason — and both
  // carry the punctuation, which is what lets a drag reach the end of a
  // sentence. Trimming it back is what the handles are for.
  function tokenRangeAt(doc, node, offset) {
    var root = blockRootOf(node);
    if (!root) return null;
    var flat = flattenCached(root, doc);
    var index = flatIndexOf(flat, node, offset);
    if (index < 0) return null;

    var text = flat.text;
    var start = index;
    var end = index;
    if (isSpace(text.charAt(end))) {
      // The caret landed in the gap between tokens. Take the one behind it
      // when there is one — that is the one the finger was nearest — else
      // scan forward to the next.
      if (start > 0 && !isSpace(text.charAt(start - 1))) {
        end = start;
      } else {
        while (end < text.length && isSpace(text.charAt(end))) end++;
        start = end;
      }
    }
    while (start > 0 && !isSpace(text.charAt(start - 1))) start--;
    while (end < text.length && !isSpace(text.charAt(end))) end++;
    if (start === end) return null;

    var from = flatPointAt(flat, start, true);
    var to = flatPointAt(flat, end, false);
    if (!from || !to) return null;
    try {
      var range = doc.createRange();
      range.setStart(from.node, from.offset);
      range.setEnd(to.node, to.offset);
      return range;
    } catch (e) {
      return null;
    }
  }

  // The caret itself, as a collapsed Range — the character-granularity target.
  function collapsedRangeAt(doc, node, offset) {
    try {
      var range = doc.createRange();
      range.setStart(node, offset);
      range.collapse(true);
      return range;
    } catch (e) {
      return null;
    }
  }

  // The offset from host-window coordinates into a section's own viewport.
  function frameOffset(win) {
    try {
      var frame = win && win.frameElement;
      if (frame) {
        var r = frame.getBoundingClientRect();
        return { x: r.left, y: r.top };
      }
    } catch (e) {
      /* cross-origin safety */
    }
    return { x: 0, y: 0 };
  }

  function renderedContents() {
    var list = (rendition && rendition.getContents && rendition.getContents()) || [];
    if (!Array.isArray(list)) list = list && list.document ? [list] : [];
    return list;
  }

  function contentsForDocument(doc) {
    var list = renderedContents();
    for (var i = 0; i < list.length; i++) {
      if (list[i].document === doc) return list[i];
    }
    return list[0] || null;
  }

  // The text position under a point given in host-window coordinates.
  function caretAtHostPoint(x, y) {
    var list = renderedContents();
    for (var i = 0; i < list.length; i++) {
      var doc = list[i].document;
      var win = list[i].window;
      if (!doc || !win || !doc.caretRangeFromPoint) continue;
      var off = frameOffset(win);
      var caret = doc.caretRangeFromPoint(x - off.x, y - off.y);
      // Only a caret inside real text is something to snap a word to; a hit
      // on an image or on block padding resolves to an element node.
      if (caret && caret.startContainer && caret.startContainer.nodeType === 3) {
        return {
          doc: doc,
          win: win,
          node: caret.startContainer,
          offset: caret.startOffset,
        };
      }
    }
    return null;
  }

  // The box of one character of a text node, in the section's viewport
  // coordinates, or null when there is no character at that index.
  function charBox(doc, node, index) {
    if (index < 0 || index >= (node.length || 0)) return null;
    var probe = doc.createRange();
    probe.setStart(node, index);
    probe.setEnd(node, index + 1);
    var rects = probe.getClientRects();
    return rects.length ? rects[rects.length - 1] : null;
  }

  // Where a caret sits, in its document's viewport coordinates. Measured off
  // the character beside it rather than off a collapsed range, whose box some
  // engines report empty.
  function caretRect(doc, node, offset) {
    var ahead = charBox(doc, node, offset);
    if (ahead) return { left: ahead.left, top: ahead.top, height: ahead.height };
    var behind = charBox(doc, node, offset - 1);
    if (behind) return { left: behind.right, top: behind.top, height: behind.height };
    var probe = doc.createRange();
    probe.setStart(node, offset);
    probe.collapse(true);
    var box = probe.getBoundingClientRect();
    return { left: box.left, top: box.top, height: box.height };
  }

  // The range spanning two ranges, whichever order they were made in.
  function spanning(doc, a, b) {
    var aFirst = a.compareBoundaryPoints(Range.START_TO_START, b) <= 0;
    var first = aFirst ? a : b;
    var last = aFirst ? b : a;
    var range = doc.createRange();
    range.setStart(first.startContainer, first.startOffset);
    range.setEnd(last.endContainer, last.endOffset);
    return range;
  }

  // The boxes of the *text* a range covers: one per text-node fragment per
  // line, in the range's own document coordinates.
  //
  // `range.getClientRects()` is not that. It also returns the border box of
  // every element the range wholly contains — a middle paragraph, an image
  // between two — so a selection run across three paragraphs came back as a
  // block over the second one, indent and ragged last line included. Walking
  // the text nodes yields nothing but glyphs.
  function textRects(range) {
    var out = [];
    eachTextPiece(range, function (node, from, to, boxes) {
      pushRects(out, boxes);
    });
    return out;
  }

  // The boxes a range tints and the text it reads as, from one walk.
  //
  // `Range.toString()` is not that text. It is every text node between the
  // two ends whether or not it renders — a hidden page-number marker, a
  // `[hidden]` block, a <style> a converter left in the body — and it is what
  // a highlight used to store, while the tint beside it showed none of it. A
  // fragment's text is kept here exactly when the fragment is tinted.
  function textLayout(range) {
    var rects = [];
    var text = "";
    var lastBlock = null;
    var broke = false;
    eachTextPiece(range, function (node, from, to, boxes) {
      if (node.nodeType !== 3) {
        broke = true;
        return;
      }
      var slice = node.data.slice(from, to);
      var before = rects.length;
      pushRects(rects, boxes);
      if (rects.length > before) {
        // A <br> or a new block breaks the line whether or not the source
        // has whitespace there — minified markup has none.
        var block = blockRootOf(node);
        if (broke || blockBreak(lastBlock, block)) text += " ";
        lastBlock = block;
        broke = false;
        text += slice;
      } else if (!/\S/.test(slice)) {
        // Whitespace that lays out as nothing — the source's line break
        // between two paragraphs — still parts the words either side of it.
        text += " ";
      }
    });
    // Collapsed: the source's own line breaks and indentation are invisible
    // on the page but come out as ragged breaks anywhere the passage is
    // re-set — a note, a quote card, a paste.
    return { rects: rects, text: text.replace(/\s+/g, " ").trim() };
  }

  // Each text-node fragment a range covers, in document order:
  // `visit(node, from, to, boxes)` with the slice of the node inside the
  // range and the client rects that slice paints — none for hidden text. A
  // <br> the range crosses is visited too, with no slice and no boxes.
  function eachTextPiece(range, visit) {
    if (!range) return;
    var doc = range.startContainer.ownerDocument;
    if (!doc) return;
    var root = range.commonAncestorContainer;
    if (root.nodeType === 3) {
      var boxes = visibleText(root) ? range.getClientRects() : NO_BOXES;
      visit(root, range.startOffset, range.endOffset, boxes);
      return;
    }
    var walker = textWalker(doc, root);
    var node = range.startContainer;
    walker.currentNode = node;
    // Only text nodes and <br>s are walked, so an element start container
    // (which the engine never produces, but a stored CFI could) advances to
    // the first one under it.
    if (node.nodeType !== 3) node = walker.nextNode();
    // Every text node between the two containers is inside the range, so the
    // walk stops *on* the end container rather than asking the range about
    // each node. This runs per highlight on every tap and once a frame while
    // a page turns under a drag, where two range ops per node is real cost.
    var endIsText = range.endContainer.nodeType === 3;
    var piece = doc.createRange();
    while (node) {
      if (node.nodeType !== 3) {
        visit(node, 0, 0, NO_BOXES);
      } else {
        var from = node === range.startContainer ? range.startOffset : 0;
        var to = node === range.endContainer ? range.endOffset : node.data.length;
        var shown = NO_BOXES;
        if (visibleText(node)) {
          piece.setStart(node, from);
          piece.setEnd(node, to);
          shown = piece.getClientRects();
        }
        visit(node, from, to, shown);
      }
      if (endIsText && node === range.endContainer) break;
      node = walker.nextNode();
      // An element end container — which a stored CFI can produce — has no
      // text node to stop on, so that case still asks the range.
      if (!endIsText && node && range.comparePoint(node, 0) > 0) break;
    }
  }

  // A box that paints something. Text the page never shows — `display:none`,
  // a <style> or <script> in the body — lays out as no box at all, and text
  // squeezed to nothing (`font-size: 0`) as boxes with no area.
  function drawn(r) {
    return !!r && r.width > 0 && r.height > 0;
  }

  function drawsAny(list) {
    for (var i = 0; i < list.length; i++) {
      if (drawn(list[i])) return true;
    }
    return false;
  }

  function pushRects(out, list) {
    for (var i = 0; i < list.length; i++) {
      if (drawn(list[i])) out.push(list[i]);
    }
  }

  var NO_BOXES = [];

  // Whether a text node's element lets it paint. `visibility: hidden` text
  // still lays out boxes — the gap it leaves is real — so its rects alone
  // would keep it; WebKit's own selection text, the web reader's, drops it.
  function visibleText(node) {
    var el = node.parentNode;
    if (!el || el.nodeType !== 1) return true;
    var view = el.ownerDocument.defaultView;
    var style = view && view.getComputedStyle ? view.getComputedStyle(el) : null;
    return !style || style.visibility === "visible";
  }

  // The whole-node form of the test `eachTextPiece` applies per fragment.
  function nodeDraws(probe, node) {
    if (!visibleText(node)) return false;
    probe.selectNodeContents(node);
    return drawsAny(probe.getClientRects());
  }

  // Text nodes and the <br>s that render, in document order. A <br> is a line
  // break the page shows with no character in the source to show it; one in
  // hidden markup lays out no box and breaks nothing.
  function textWalker(doc, root) {
    return doc.createTreeWalker(
      root,
      NodeFilter.SHOW_TEXT | NodeFilter.SHOW_ELEMENT,
      {
        acceptNode: function (n) {
          if (n.nodeType === 3) return NodeFilter.FILTER_ACCEPT;
          return n.localName === "br" && n.getClientRects().length
            ? NodeFilter.FILTER_ACCEPT
            : NodeFilter.FILTER_SKIP;
        },
      },
      false
    );
  }

  // Whether the page starts a new line between drawn text in block `from`
  // and drawn text in block `to`. By layout, not by tag: a floated drop cap
  // or a paragraph set inline is a block tag whose text runs on in the line.
  function blockBreak(from, to) {
    if (!from || !to || from === to) return false;
    if (from.contains(to)) return setsOwnLines(to);
    if (to.contains(from)) return setsOwnLines(from);
    return setsOwnLines(from) || setsOwnLines(to);
  }

  function setsOwnLines(el) {
    var view = el.ownerDocument.defaultView;
    var style = view && view.getComputedStyle ? view.getComputedStyle(el) : null;
    if (!style) return true;
    if (style.getPropertyValue("float") !== "none") return false;
    var position = style.getPropertyValue("position");
    if (position === "absolute" || position === "fixed") return false;
    var display = style.getPropertyValue("display");
    return display !== "contents" && display.indexOf("inline") !== 0;
  }

  // The page in front of the reader, in host-window coordinates.
  function pageBox() {
    var c = pageContainer();
    return c ? c.getBoundingClientRect() : null;
  }

  // How many columns share the page: two in a spread, else one.
  function pageColumns() {
    var m = rendition && rendition.manager;
    return (m && m.layout && m.layout.divisor) || 1;
  }

  // Which column of the section a host-window x falls in, counted from the
  // left of the page on screen: 0 (and 1 in a spread) is in front of the
  // reader, negative is behind them, anything larger is still to come.
  function columnAt(x, box) {
    var d = pageDelta();
    if (!d) return 0;
    var step = d / pageColumns();
    var from = x - box.left;
    var col = Math.floor(from / step);
    // A point exactly on a boundary belongs to the column it closes, not the
    // one it opens: the last character of a spread's right-hand column sits
    // on `box.right`, which would otherwise floor past the last column and
    // read as off-page, putting it out of a handle's reach.
    if (col > 0 && from - col * step < 0.5) col -= 1;
    return col;
  }

  function columnOnPage(col) {
    return col >= 0 && col < pageColumns();
  }

  // One row per visual line of a range's `textRects`, in reading order, in
  // host-window coordinates.
  //
  // `getClientRects` fragments a line at every inline element boundary, so a
  // sentence crossing an <em> comes back as three abutting boxes — drawn as
  // given, they show seams and doubled corners where they meet. Rows are
  // merged per column: a range that runs across the page break has a line at
  // the same height in both columns, and those are two rows, not one.
  function lineRows(raw, win) {
    var off = frameOffset(win);
    var box = pageBox();
    var rows = [];
    for (var i = 0; i < raw.length; i++) {
      var r = raw[i];
      var col = box ? columnAt((r.left + r.right) / 2 + off.x, box) : 0;
      var row = null;
      for (var k = 0; k < rows.length; k++) {
        if (rows[k].col !== col) continue;
        // Same line iff the boxes share most of their height. Superscripts
        // and inline images sit on the line without matching its box.
        var overlap = Math.min(rows[k].bottom, r.bottom) - Math.max(rows[k].top, r.top);
        var shorter = Math.min(rows[k].bottom - rows[k].top, r.height);
        if (overlap > shorter * 0.5) {
          row = rows[k];
          break;
        }
      }
      if (row) {
        row.left = Math.min(row.left, r.left);
        row.right = Math.max(row.right, r.right);
        row.top = Math.min(row.top, r.top);
        row.bottom = Math.max(row.bottom, r.bottom);
      } else {
        rows.push({ col: col, left: r.left, right: r.right, top: r.top, bottom: r.bottom });
      }
    }

    // Reading order — column first, so the host's handles hang off the true
    // ends of a range that crosses the page break.
    rows.sort(function (a, b) {
      return a.col - b.col || a.top - b.top || a.left - b.left;
    });

    // `getClientRects` measures the *font* box, not the line box, so on
    // generously leaded prose the bars come back with a stripe of page
    // between them. A gap no wider than the lines are tall is that leading,
    // and is closed halfway from each side, which makes a paragraph one
    // continuous block the way the system's own is — without needing to know
    // the line height. A wider gap is a figure, a heading or a break: there,
    // and at the selection's own ends, a row grows by half the leading alone.
    var lead = Infinity;
    for (var g = 1; g < rows.length; g++) {
      if (rows[g].col !== rows[g - 1].col) continue;
      var between = rows[g].top - rows[g - 1].bottom;
      if (isLeading(between, rows[g - 1], rows[g]) && between < lead) lead = between;
    }
    var half = lead === Infinity ? 0 : lead / 2;
    var grown = [];
    for (var e = 0; e < rows.length; e++) {
      var above = e > 0 && rows[e - 1].col === rows[e].col ? rows[e - 1] : null;
      var below = e + 1 < rows.length && rows[e + 1].col === rows[e].col ? rows[e + 1] : null;
      grown.push({
        up: growToward(above ? rows[e].top - above.bottom : null, above, rows[e], half),
        down: growToward(below ? below.top - rows[e].bottom : null, rows[e], below, half),
      });
    }
    for (var h = 0; h < rows.length; h++) {
      rows[h].top -= grown[h].up;
      rows[h].bottom += grown[h].down;
    }

    var out = [];
    for (var j = 0; j < rows.length; j++) {
      out.push({
        col: rows[j].col,
        x: rows[j].left + off.x,
        y: rows[j].top + off.y,
        width: rows[j].right - rows[j].left,
        height: rows[j].bottom - rows[j].top,
      });
    }
    return out;
  }

  // Whether the gap between two consecutive rows is the leading of set text
  // rather than something standing between the lines.
  function isLeading(gap, a, b) {
    return gap > 0 && gap <= Math.min(a.bottom - a.top, b.bottom - b.top);
  }

  // How far a row grows across `gap` toward its neighbour — `null` for none,
  // the selection's own end: all of its half of leading, else half the
  // leading at most, and never into the neighbour's box.
  function growToward(gap, a, b, half) {
    if (gap === null) return half;
    if (gap <= 0) return 0;
    if (isLeading(gap, a, b)) return gap / 2;
    return Math.min(half, gap / 2);
  }

  // What the host draws: only the rows on the page in front of the reader —
  // a range may run onto the next page, which is off-screen but still inside
  // the chapter-wide iframe — plus whether each end of the range is among
  // them, so a handle is only hung off an edge that is actually there. The
  // text rides along because it comes out of the same walk as the rows.
  function selectionGeometry(range, win) {
    var laid = textLayout(range);
    var geo = rowsOnPage(laid.rects, win);
    geo.text = laid.text;
    return geo;
  }

  // Hit-testing a tap runs this for every highlight in the section, so it
  // takes the rows alone rather than building text to throw away.
  function lineRects(range, win) {
    return rowsOnPage(textRects(range), win).rects;
  }

  function rowsOnPage(raw, win) {
    var rows = lineRows(raw, win);
    var rects = [];
    for (var i = 0; i < rows.length; i++) {
      if (!columnOnPage(rows[i].col)) continue;
      rects.push({
        x: rows[i].x, y: rows[i].y, width: rows[i].width, height: rows[i].height,
      });
    }
    return {
      rects: rects,
      startOnPage: rows.length > 0 && columnOnPage(rows[0].col),
      endOnPage: rows.length > 0 && columnOnPage(rows[rows.length - 1].col),
    };
  }

  // Whether a drag target is on the page in front of the reader. A point in
  // the margin beside the text resolves to the nearest caret, which at the
  // edge of a column can be the first word of the *next* page — extending to
  // it would grow the range into text the reader cannot see.
  function targetOnPage(target, win) {
    var box = pageBox();
    if (!box) return true;
    var off = frameOffset(win);
    var left;
    if (target.collapsed) {
      var doc = target.startContainer.ownerDocument;
      left = caretRect(doc, target.startContainer, target.startOffset).left;
    } else {
      var rects = textRects(target);
      if (!rects.length) return false;
      left = (rects[0].left + rects[0].right) / 2;
    }
    return columnOnPage(columnAt(left + off.x, box));
  }

  // Whether a press actually landed on text. `caretRangeFromPoint` answers
  // with the *nearest* text for any point, so without this a long press on an
  // image, or on the empty page below a chapter's last line, selected the
  // word closest to it.
  //
  // Measured against the character beside the caret rather than against the
  // token it resolved to: in justified prose an inter-word space is a box of
  // its own and can run to tens of pixels, and a press landing in one is
  // still a press on the line — held to the token's own edge it would select
  // nothing at all.
  function pressOnText(caret, x, y) {
    var off = frameOffset(caret.win);
    // Both neighbours, not the first one that exists. A caret rounds to the
    // nearer character boundary, so a press in the far half of a stretched
    // space resolves to the *following* word — and measured against that
    // word's first glyph alone, a press still inside the space reads as off
    // the text. The two halves of one gap have to behave alike.
    return inCharBox(charBox(caret.doc, caret.node, caret.offset), off, x, y) ||
      inCharBox(charBox(caret.doc, caret.node, caret.offset - 1), off, x, y);
  }

  function inCharBox(box, off, x, y) {
    if (!box) return false;
    return x >= box.left + off.x - 10 && x <= box.right + off.x + 10 &&
      y >= box.top + off.y - 8 && y <= box.bottom + off.y + 8;
  }

  function hasSelection() {
    return !!(sel && sel.range && !sel.range.collapsed);
  }

  // `dragging` mutes the two expensive parts — the CFI and the
  // overlapping-highlight scan — while the finger is still moving; the host
  // only needs geometry and text until the drag settles.
  function emitSelection(dragging) {
    if (!sel || typeof window.__omnibusOnSelection !== "function") return;
    var geo = selectionGeometry(sel.range, sel.win);
    var rects = geo.rects;
    // Settled with none of it in front of the reader — the finger lifted
    // while a turn was still landing — is no selection at all. Mid-drag the
    // empty frame is reported as such, so the tint clears as the page slides
    // out rather than lingering over the one sliding in.
    if (!rects.length && !dragging) {
      clearSelection();
      return;
    }
    var first = rects[0];
    var last = rects[rects.length - 1];
    var cfi = sel.cfiRange;
    var existing = sel.existing || null;
    if (!dragging) {
      // Keep the CFI this range already settled on when it can't be
      // recomputed. A re-emit after a relocate runs against a re-created
      // `Contents`, and storing the null back would leave the menu on screen
      // with its Highlight silently doing nothing — the host needs a CFI to
      // anchor one.
      try {
        var recomputed = sel.contents ? sel.contents.cfiFromRange(sel.range) : null;
        if (recomputed) cfi = recomputed;
      } catch (e) {
        /* keep the settled one */
      }
      existing = overlappingAnnotation(sel.range);
      sel.cfiRange = cfi;
      sel.existing = existing;
    }
    try {
      window.__omnibusOnSelection(JSON.stringify({
        cfiRange: cfi,
        // What the page shows, not `Range.toString()` — see `textLayout`.
        text: geo.text,
        rects: rects,
        start: geo.startOnPage && first
          ? { x: first.x, y: first.y, height: first.height }
          : null,
        end: geo.endOnPage && last
          ? { x: last.x + last.width, y: last.y, height: last.height }
          : null,
        existing: existing,
        dragging: !!dragging,
      }));
    } catch (e) {
      /* ignore handler errors */
    }
  }

  // At most one emit per frame while a finger is moving: `touchmove` outruns
  // the display, and each emit costs a layout read plus a bridge hop.
  function scheduleSelectionEmit() {
    if (selEmitRaf) return;
    selEmitRaf = requestAnimationFrame(function () {
      selEmitRaf = 0;
      emitSelection(true);
    });
  }

  function beginSelectionAt(x, y) {
    var caret = caretAtHostPoint(x, y);
    if (!caret) return false;
    if (!pressOnText(caret, x, y)) return false;
    var token = tokenRangeAt(caret.doc, caret.node, caret.offset);
    if (!token) return false;
    sel = {
      doc: caret.doc,
      win: caret.win,
      contents: contentsForDocument(caret.doc),
      anchor: token.cloneRange(),
      range: token,
      cfiRange: null,
      existing: null,
      // The long press is a *word* gesture; see `beginEdgeDrag` for the other.
      granularity: "word",
      // Where this drag began, and whether it has gone anywhere — see
      // `noteDragTravel`.
      dragFrom: null,
      dragMoved: false,
      // A finger is on it: the drag's own emits carry the geometry, and a
      // page turning underneath is the drag's doing, not a reason to drop it.
      inDrag: true,
    };
    // Same shape `extendSelectionTo` writes: `fireEdgeTurn` reads `fx`, and a
    // point missing it would abort the turn on an `undefined` comparison.
    selLastPoint = { x: x, y: y, fx: x };
    // Reported as a drag: the finger is still down, and the host holds its
    // menu back until the range settles rather than opening one under it.
    emitSelection(true);
    return hasSelection();
  }

  // `fx` is where the finger actually is. A handle drag reports the caret
  // the finger is carrying — the touch's own travel added to where the caret
  // was grabbed, which keeps the range from jumping on the grab — and that
  // point trails the finger by the grab offset, so it is the finger, not the
  // caret, that has to reach the edge to turn the page.
  function extendSelectionTo(x, y, fx) {
    if (!sel || !sel.inDrag) return;
    var finger = typeof fx === "number" && isFinite(fx) ? fx : x;
    selLastPoint = { x: x, y: y, fx: finger };
    noteDragTravel(finger, y);
    trackEdge(finger);
    var target = dragTargetAt(x, y, finger);
    if (!target) return;
    var next = spanning(sel.doc, sel.anchor, target);
    // A handle pulled onto the other end stops one character short of it — a
    // selection never collapses under a drag, the way a text field's doesn't.
    if (next.collapsed) return;
    sel.range = next;
    scheduleSelectionEmit();
  }

  // Pin the edge the host is *not* dragging, so the drag reads as moving one
  // end of the range. Pulling one end past the other then flips them, the way
  // a text field does, because the pinned edge is a fixed point to span from.
  function beginEdgeDrag(edge) {
    if (!sel) return;
    var anchor = sel.doc.createRange();
    if (edge === "start") {
      anchor.setStart(sel.range.endContainer, sel.range.endOffset);
    } else {
      anchor.setStart(sel.range.startContainer, sel.range.startOffset);
    }
    anchor.collapse(true);
    sel.anchor = anchor;
    // The press chose a word; the handles are for its edges. By the
    // character, as Books, Notes and the system text view all move theirs —
    // snapped to the word they could never leave out a comma or split one.
    sel.granularity = "character";
    sel.inDrag = true;
    sel.dragFrom = null;
    sel.dragMoved = false;
  }

  function endSelectionDrag() {
    cancelEdgeTurn();
    if (selEmitRaf) {
      cancelAnimationFrame(selEmitRaf);
      selEmitRaf = 0;
    }
    if (sel) sel.inDrag = false;
    emitSelection(false);
  }

  function clearSelection() {
    cancelEdgeTurn();
    selLastPoint = null;
    if (selEmitRaf) {
      cancelAnimationFrame(selEmitRaf);
      selEmitRaf = 0;
    }
    if (!sel) return;
    sel = null;
    if (typeof window.__omnibusOnSelectionCleared === "function") {
      try {
        window.__omnibusOnSelectionCleared("");
      } catch (e) {
        /* ignore handler errors */
      }
    }
  }

  // ── Turning the page under a selection ─────────────────────────────
  // Books and Kindle both do this: hold the finger, or a handle, at the edge
  // of the page and after a beat the page turns and the selection runs on
  // across it — for as long as the finger stays there. A range is one
  // document, so the turn stops at the chapter's edge: a CFI range cannot
  // span two sections, and neither can a highlight.
  //
  // The zone is the outer sliver of the stage past the text, never the text
  // itself: a handle parked on the last word of a justified line sits a
  // pixel from the column's edge, and a zone that reached it would turn the
  // page on any reader who paused to aim.
  var SELECT_EDGE_PX = 10;
  // How far the finger must travel before the zone will arm at all.
  var SELECT_EDGE_TRAVEL_PX = 16;
  var SELECT_EDGE_DWELL_MS = 600;
  var SELECT_EDGE_REPEAT_MS = 650;
  var SELECT_TURN_MS = 260;
  var selEdgeTimer = null;
  var selEdgeDir = 0;
  var selLastPoint = null;

  // Answered without caching until the package metadata is actually loaded:
  // the gesture handlers are installed before `book.opened` resolves, so a
  // memo taken then would pin every RTL book as LTR for the session.
  function bookIsRTL() {
    if (bookIsRTLMemo !== null) return bookIsRTLMemo;
    var meta = book && book.packaging && book.packaging.metadata;
    if (!meta) return false;
    bookIsRTLMemo = String(meta.direction || "").toLowerCase() === "rtl";
    return bookIsRTLMemo;
  }

  // Which edge zone a host-window x is in: right (1), left (-1), or neither.
  function edgeSideAt(x) {
    var box = pageBox();
    if (!box) return 0;
    if (x >= box.right - SELECT_EDGE_PX) return 1;
    if (x <= box.left + SELECT_EDGE_PX) return -1;
    return 0;
  }

  // Forward (1), back (-1), or neither, for a host-window x.
  //
  // Always neither for an RTL book. Those engines scroll negative, which is
  // why the swipe handler keeps them on the classic at-release turn and
  // `turnWithinSection` refuses them outright — so arming the dwell there
  // would run a timer whose turn can never fire, and leave the zone latched
  // behind it. One policy: RTL books select within the page.
  function edgeDirectionAt(x) {
    return bookIsRTL() ? 0 : edgeSideAt(x);
  }

  // Whether the finger has gone anywhere since the drag began.
  //
  // The zone may only arm after it has. A selection ending on the last word
  // of a justified line puts its end handle inside the zone already — and the
  // handle's touch box is biased further outward still — so a reader who
  // merely grabs it would have the page turn out from under them after the
  // dwell, without having moved at all. Latched rather than compared each
  // time, so a drag that leaves the edge and returns to it still turns.
  function noteDragTravel(finger, y) {
    if (!sel.dragFrom) sel.dragFrom = { x: finger, y: y };
    // Both axes: a handle that already sits in the edge zone — the end of a
    // selection that runs to the margin — is dragged straight *down* to take
    // in the lines below it, and a horizontal-only measure would never call
    // that travel, leaving the zone disarmed for the whole drag.
    var dx = finger - sel.dragFrom.x;
    var dy = y - sel.dragFrom.y;
    if (Math.sqrt(dx * dx + dy * dy) >= SELECT_EDGE_TRAVEL_PX) sel.dragMoved = true;
  }

  // The range's new end for a drag point, at the selection's granularity, or
  // null when there is nothing on this page to extend to.
  //
  // A finger in the margin, or off the stage altogether, means the end of
  // the line at that height — on *this* page. Left raw, the point falls in
  // the column gap, where a hit test can answer with text from the column
  // on either side, so it is pulled back inside the text first; and should
  // the engine still answer with another page's text, once more, further in.
  function dragTargetAt(x, y, finger) {
    // A finger at the edge means the end of the line, even while the caret
    // it carries is still a grab-offset short of it.
    var side = edgeSideAt(finger) || edgeSideAt(x);
    var probe = side ? textEdge(side, x) : x;
    for (var attempt = 0; attempt < 2; attempt++) {
      var caret = caretAtHostPoint(probe - side * 24 * attempt, y);
      // A point outside the section (the chrome, the next section) leaves
      // the range where it was rather than collapsing it under the finger.
      if (!caret || caret.doc !== sel.doc) return null;
      var target = sel.granularity === "character"
        ? collapsedRangeAt(caret.doc, caret.node, caret.offset)
        : tokenRangeAt(caret.doc, caret.node, caret.offset);
      if (!target) return null;
      if (targetOnPage(target, caret.win)) return target;
      if (!side) return null;
    }
    return null;
  }

  // The host-window x just inside the page's own text column on one side,
  // past the padding epub.js keeps as half the column gap.
  function textEdge(side, x) {
    var box = pageBox();
    if (!box) return x;
    var m = rendition && rendition.manager;
    var gap = (m && m.layout && m.layout.gap) || Math.floor(box.width / 12);
    var inset = gap / 2 + 1;
    return side > 0 ? box.right - inset : box.left + inset;
  }

  function cancelEdgeTurn() {
    if (selEdgeTimer) {
      clearTimeout(selEdgeTimer);
      selEdgeTimer = null;
    }
    selEdgeDir = 0;
  }

  // Fed every point of a drag. Entering a zone starts the dwell clock,
  // staying in it leaves the clock alone, leaving it stops the clock — so the
  // finger has to *rest* at the edge, and a drag that merely crosses it
  // turns nothing.
  function trackEdge(x) {
    var dir = sel && sel.dragMoved ? edgeDirectionAt(x) : 0;
    if (dir === selEdgeDir) return;
    cancelEdgeTurn();
    if (!dir) return;
    selEdgeDir = dir;
    selEdgeTimer = setTimeout(fireEdgeTurn, SELECT_EDGE_DWELL_MS);
  }

  function fireEdgeTurn() {
    selEdgeTimer = null;
    if (!sel || !sel.inDrag || !selLastPoint) return;
    var dir = selEdgeDir;
    if (!dir || edgeDirectionAt(selLastPoint.fx) !== dir) {
      selEdgeDir = 0;
      return;
    }
    // At the chapter's edge the zone is left armed so nothing fires again
    // until the finger leaves it and comes back.
    if (!turnWithinSection(dir)) return;
    // Once the page has landed, run the range on to the finger — the caret
    // under it is on the new page now — then keep turning while it stays.
    selEdgeTimer = setTimeout(function () {
      selEdgeTimer = null;
      if (!sel || !sel.inDrag || !selLastPoint) return;
      extendSelectionTo(selLastPoint.x, selLastPoint.y, selLastPoint.fx);
      if (selEdgeDir === dir && !selEdgeTimer) {
        selEdgeTimer = setTimeout(fireEdgeTurn, SELECT_EDGE_REPEAT_MS);
      }
    }, SELECT_TURN_MS + 40);
  }

  // One page forward or back, only if the neighbouring page is in this
  // section. RTL books scroll negative in some engines (see the gesture
  // handler's fallback), so they keep the selection to one page.
  function turnWithinSection(dir) {
    var c = pageContainer();
    var d = pageDelta();
    if (!c || !d || bookIsRTL()) return false;
    finishTurnAnim();
    var base = c.scrollLeft;
    var target = base + dir * d;
    if (target < -0.5 || target > maxScroll(c) + 0.5) return false;
    animateOffsetTo(c, base, 0, -dir * d, SELECT_TURN_MS);
    return true;
  }

  // ── Books-style page-turn (touch) ──────────────────────────────────
  // The default paginated manager pages by moving `container.scrollLeft`
  // in steps of `layout.delta`, with the whole section rendered as
  // adjacent columns — so the neighbouring page's pixels already exist.
  // Motion never touches scrollLeft directly though: every scrollLeft
  // write fires the manager's scroll listener and its layout-reading
  // location machinery, which visibly stutters a slow drag. Instead the
  // drag and the snap animate a translateX on the container's children
  // (compositor-only, invisible to epub.js) and the landing commits ONE
  // scrollLeft assignment + transform clear in the same frame — one
  // scroll event, one relocation, so the page counter and progress
  // persistence ride the existing path exactly once per turn.
  // Section boundaries (first/last page of a chapter) have no adjacent
  // pixels, so a View Transition keeps the outgoing raster over epub.js while
  // the adjacent section lays out, then completes the slide over the ready
  // destination page.

  var turnAnim = null; // in-flight snap animation

  function pageContainer() {
    return (rendition && rendition.manager && rendition.manager.container) || null;
  }

  function pageDelta() {
    var m = rendition && rendition.manager;
    if (m && m.layout && m.layout.delta) return m.layout.delta;
    var c = pageContainer();
    return c ? c.clientWidth : 0;
  }

  function maxScroll(c) {
    return Math.max(0, c.scrollWidth - c.clientWidth);
  }

  // The drag/snap offset, as a translateX on every view child of the
  // scroll container (visually identical to scrolling the clipped box).
  function setViewOffset(c, px) {
    var scale = window.devicePixelRatio || 1;
    var aligned = Math.round(px * scale) / scale;
    for (var i = 0; i < c.children.length; i++) {
      c.children[i].style.transform = aligned ? "translate3d(" + aligned + "px,0,0)" : "";
    }
  }

  // Promote the views to their own compositor layer for the duration of a
  // gesture. Without this WebKit rasterizes the section iframe lazily
  // (visible strip only), so a slow drag exposes not-yet-painted content
  // popping in at the leading edge frame by frame; with a promoted layer
  // the section is rasterized once and the drag just shifts a texture.
  function armViews(c, on) {
    for (var i = 0; i < c.children.length; i++) {
      c.children[i].style.willChange = on ? "transform" : "";
    }
  }

  // Land the visual offset: one scrollLeft assignment + transform clear
  // in the same frame, so epub.js sees a single settled scroll.
  function commitOffset(c, base, px) {
    c.scrollLeft = Math.max(0, Math.min(maxScroll(c), base - px));
    setViewOffset(c, 0);
    armViews(c, false);
    reportTurnCommitted();
    if (sel && sel.inDrag) scheduleSelectionEmit();
  }

  // The page counter is a readout of the page in front of the reader, so it
  // has to land when the turn does. An animated within-section turn scrolls
  // the container itself rather than going through `rendition.next()`, which
  // left the report to epub.js's own scroll listener and then to the 400ms
  // coalescing window on top — so the label sat a whole turn behind the page
  // (#2295). Every such turn ends here, which is the moment the position is
  // settled and there is exactly one of them to report.
  function reportTurnCommitted() {
    if (!rendition) return;
    if (rendition.reportLocation) rendition.reportLocation();
    flushRelocate();
  }

  // Emit the settled position now instead of at the end of the coalescing
  // window. Only for a committed turn: there is one position to report and no
  // burst to coalesce, and re-stating a position the host already holds is
  // free (it keys its persist on the CFI actually changing).
  function flushRelocate() {
    if (relocateTimer) {
      clearTimeout(relocateTimer);
      relocateTimer = null;
    }
    var loc = rendition && rendition.currentLocation
      ? rendition.currentLocation()
      : null;
    // Guarded on `start` rather than truthiness: `currentLocation` answers
    // with a promise while no view is displayed, and a promise has none.
    if (loc && loc.start) emitRelocate(loc);
  }

  // One rendering opportunity, bounded. WKWebView can stop scheduling frames
  // outright, and this is awaited inside a View Transition's update callback
  // — a rAF that never fires would hold the screen frozen on the old snapshot.
  function afterPaint() {
    return new Promise(function (resolve) {
      var settled = false;
      var settle = function () {
        if (settled) return;
        settled = true;
        resolve();
      };
      setTimeout(settle, 120);
      requestAnimationFrame(function () {
        requestAnimationFrame(settle);
      });
    });
  }

  function cancelTurnAnim() {
    if (!turnAnim) return;
    var a = turnAnim;
    turnAnim = null;
    if (a.raf) cancelAnimationFrame(a.raf);
    setViewOffset(a.container, 0);
    armViews(a.container, false);
  }

  // Land an in-flight snap instantly (its target is already the settled
  // page edge, so this is a fast-forward, never a visual glitch).
  function finishTurnAnim() {
    if (!turnAnim) return;
    var a = turnAnim;
    turnAnim = null;
    if (a.raf) cancelAnimationFrame(a.raf);
    commitOffset(a.container, a.base, a.targetPx);
  }

  function animateOffsetTo(c, base, fromPx, toPx, ms) {
    finishTurnAnim();
    var reduced = window.matchMedia &&
      window.matchMedia("(prefers-reduced-motion: reduce)").matches;
    if (fromPx === toPx || reduced) {
      commitOffset(c, base, toPx);
      return;
    }
    armViews(c, true);
    var a = { container: c, base: base, targetPx: toPx, raf: 0 };
    var start = null;
    turnAnim = a;
    function easeOutCubic(t) { return 1 - Math.pow(1 - t, 3); }
    function step(ts) {
      if (turnAnim !== a) return;
      if (start === null) start = ts;
      var t = Math.min(1, (ts - start) / ms);
      if (t < 1) {
        setViewOffset(c, fromPx + (toPx - fromPx) * easeOutCubic(t));
        // The tint is host-drawn, so it does not ride the transform the way
        // a mark does: re-measure it each frame of a turn under a drag, and
        // it slides out with the page instead of hanging over the next one.
        if (sel && sel.inDrag) scheduleSelectionEmit();
        a.raf = requestAnimationFrame(step);
      } else {
        turnAnim = null;
        commitOffset(c, base, toPx);
      }
    }
    a.raf = requestAnimationFrame(step);
  }

  // ── Curl page-turn ─────────────────────────────────────────────────
  // Under the Curl setting the host draws the turn: UIKit curls snapshots of
  // this page and its neighbours, which `peek` shows in place one at a time
  // for the host to capture (`PageCurlHost.swift`). A swipe toward a neighbour
  // the host holds is the host's; any other swipe is still this file's slide.
  // Gutter taps all go to the host, which falls back to `turnSlide`.
  var curlOn = false;
  var curlReady = { next: false, prev: false };
  var peekInFlight = false;

  function setCurlReady(on, next, prev) {
    curlOn = !!on;
    curlReady = { next: !!next, prev: !!prev };
  }

  function curlOwns(dir) {
    return curlOn && (dir > 0 ? curlReady.next : curlReady.prev);
  }

  // "page" in this section, "section" across a spine boundary, or "none".
  function neighbourKind(dir) {
    var c = pageContainer();
    var d = pageDelta();
    if (!c || !d || bookIsRTL()) return "none";
    var target = c.scrollLeft + dir * d;
    if (target >= -0.5 && target <= maxScroll(c) + 0.5) return "page";
    var m = rendition && rendition.manager;
    return m && hasAdjacentSection(m, dir) ? "section" : "none";
  }

  // Resolves once nothing is moving the page — a section turn, a slide, a
  // resize correction — so a snapshot taken after it shows a settled page,
  // with what the host decides by: the column count, the host-window x where
  // a spread's columns meet (the curl's spine), and what lies either side.
  // Fails open after 1.5s.
  function whenSettled() {
    return new Promise(function (resolve) {
      var tries = 0;
      (function check() {
        var moving = sectionTurnInFlight || turnAnim || resizeSettling;
        if (!moving || ++tries > 30) {
          afterPaint().then(function () {
            var box = pageBox();
            resolve({
              columns: pageColumns(),
              spine: box ? box.left + box.width / 2 : null,
              next: neighbourKind(1),
              prev: neighbourKind(-1),
            });
          });
          return;
        }
        setTimeout(check, 50);
      })();
    });
  }

  // Shift the neighbouring page into view without moving epub.js's scroll;
  // `peek(0)` puts the page back. Resolves once the shift has painted.
  function peek(dir) {
    var c = pageContainer();
    var d = pageDelta();
    if (!c || !d) return Promise.resolve(false);
    if (dir !== 0 && neighbourKind(dir) !== "page") return Promise.resolve(false);
    finishTurnAnim();
    peekInFlight = dir !== 0;
    armViews(c, dir !== 0);
    setViewOffset(c, -dir * d);
    return afterPaint().then(function () { return true; });
  }

  // Land a turn the host has already shown, with no motion of our own.
  // Resolves once the destination has painted.
  function turnInstant(dir) {
    peekInFlight = false;
    dropPendingSeek();
    var kind = neighbourKind(dir);
    if (kind === "page") {
      var c = pageContainer();
      finishTurnAnim();
      commitOffset(c, c.scrollLeft, -dir * pageDelta());
      return afterPaint().then(function () { return true; });
    }
    if (kind !== "section") return Promise.resolve(false);
    var manager = rendition.manager;
    cancelResizeCorrection();
    var release = beginSectionTurn();
    var result = dir > 0 ? manager.next() : manager.prev();
    // The host holds its cover up until this answers, so it is bounded like
    // `beginSectionTurn`: a manager promise that never settles reads as a
    // failed turn, which the host recaptures from.
    var STALLED = {};
    var stalled = new Promise(function (resolve) {
      setTimeout(function () { resolve(STALLED); }, 1500);
    });
    return Promise.race([Promise.resolve(result), stalled])
      .then(function (won) {
        if (won === STALLED) return false;
        return afterPaint().then(function () {
          reportTurnCommitted();
          return true;
        });
      }, function () {
        return false;
      })
      .then(function (turned) {
        release();
        return turned;
      });
  }

  // A gutter tap: the host's to draw when it is curling, else the slide.
  function turnTap(dir) {
    if (curlOn && typeof window.__omnibusOnTurnRequest === "function") {
      window.__omnibusOnTurnRequest(String(dir));
      return;
    }
    turnAnimated(dir);
  }

  // Animate one page forward/back when the neighbouring page is rendered
  // in this section; use the atomic section hand-off at a boundary.
  function turnAnimated(dir) {
    dropPendingSeek();
    var c = pageContainer();
    var d = pageDelta();
    if (!c || !d) {
      if (dir > 0) next(); else prev();
      return;
    }
    finishTurnAnim();
    var base = c.scrollLeft;
    var target = base + dir * d;
    if (target < -0.5 || target > maxScroll(c) + 0.5) {
      // A false return means the book's edge; the tap pulled nothing, so
      // there is no offset to settle — just don't turn.
      turnAcrossSection(dir);
      return;
    }
    animateOffsetTo(c, base, 0, -dir * d, 260);
  }

  // Touch page-turn for mobile: a horizontal drag slides the page under the
  // finger and snaps on release (past 30% of a page, or a flick), and a tap
  // in the outer 20% gutters plays the same animated turn. Attached to each
  // section iframe's document and the host reading surface, which also covers
  // the margins around the iframe. Touch-only, so desktop mouse navigation is
  // untouched; mobile CSS hides the visible gutter buttons.
  function installGestureNav() {
    if (!rendition) return;
    var attachAll = function () {
      var list = (rendition.getContents && rendition.getContents()) || [];
      if (!Array.isArray(list)) list = list && list.document ? [list] : [];
      for (var i = 0; i < list.length; i++) {
        installGestureHandlers(list[i].document, false);
      }
      return list.length;
    };
    // Attach inside each rendered section. Re-run idempotently after every
    // relocation because chapter changes swap the iframe document.
    rendition.on("rendered", attachAll);
    rendition.on("relocated", attachAll);
    // The host listener covers stage margins and the passive bottom bar. A
    // touch belongs to one document tree, so this cannot double-handle events
    // received by the section iframe.
    installGestureHandlers(document, true);
  }

  function installGestureHandlers(doc, isHost) {
    if (!doc || doc.__omnibusGestures) return;
    doc.__omnibusGestures = true;
    var sx = 0, sy = 0, st = 0;
    var dragAxis = null, dragBase = 0, dragVx = 0;
    var dragPx = 0, dragIntentPx = 0, dragPending = null, dragRaf = 0;
    var velocitySamples = [];
    // Long-press-to-select: armed on touchdown, disarmed by movement.
    var pressTimer = null, pressAt = null;
    // This touch is drawing a selection, so it is not a page gesture.
    var selecting = false;
    // This touch lands while a selection is up, so its job is to dismiss it.
    var dismissing = false;
    // This touch began on a page shifted for a snapshot: it may tap, but what
    // is under it is the neighbouring page, so nothing may be hit-tested.
    var peekTouch = false;
    // A second finger joined this sequence, and this stays true until the last
    // one lifts. Every page gesture is single-finger and decides itself from
    // state captured for the *first* touch — `sx` and `dragBase` — so a later
    // finger read against that state answers for a touch that never happened.
    var multiTouch = false;

    // A touch point in host-window coordinates. `clientX/Y` inside a section
    // is relative to an iframe that is as wide as the chapter and slides
    // under the viewport, so it has to be rebased before it crosses over.
    function hostPoint(t) {
      if (isHost) return { x: t.clientX, y: t.clientY };
      var off = { x: 0, y: 0 };
      try {
        var frame = (doc.defaultView || {}).frameElement;
        if (frame) {
          var r = frame.getBoundingClientRect();
          off = { x: r.left, y: r.top };
        }
      } catch (err) {
        /* cross-origin safety */
      }
      return { x: t.clientX + off.x, y: t.clientY + off.y };
    }

    function cancelPress() {
      if (pressTimer) {
        clearTimeout(pressTimer);
        pressTimer = null;
      }
    }

    function nowMs() {
      return window.performance && performance.now ? performance.now() : Date.now();
    }
    // `clientX` is relative to the moving iframe on iOS, so using it creates
    // a feedback loop: each transform changes the next gesture coordinate.
    function stableX(t) {
      if (typeof t.screenX === "number" && isFinite(t.screenX)) return t.screenX;
      var x = t.clientX;
      if (!isHost) {
        try {
          var fe = (doc.defaultView || {}).frameElement;
          if (fe) x += fe.getBoundingClientRect().left;
        } catch (err) { /* cross-origin safety */ }
      }
      return x;
    }
    function sampleVelocity(x, now) {
      velocitySamples.push({ x: x, t: now });
      while (velocitySamples.length > 2 && velocitySamples[1].t < now - 100) {
        velocitySamples.shift();
      }
      var first = velocitySamples[0];
      dragVx = now > first.t ? (x - first.x) / (now - first.t) : 0;
    }
    function stopDragRaf(flush) {
      if (dragRaf) {
        cancelAnimationFrame(dragRaf);
        dragRaf = 0;
      }
      if (flush && dragPending !== null) {
        var c = pageContainer();
        if (c) setViewOffset(c, dragPending);
      }
      dragPending = null;
    }
    // Apply at most one drag offset per frame — touchmove can outpace the
    // display, and per-event writes are wasted work.
    function applyDrag() {
      dragRaf = 0;
      if (dragAxis !== "x" || dragPending === null) return;
      var c = pageContainer();
      if (c) setViewOffset(c, dragPending);
    }
    function springBack() {
      stopDragRaf(true);
      if (dragAxis === "x") {
        var c = pageContainer();
        if (c) animateOffsetTo(c, dragBase, dragPx, 0, 180);
      }
      dragAxis = null;
    }

    var skipTap = false;

    doc.addEventListener("touchstart", function (e) {
      cancelPress();
      selecting = false;
      dismissing = false;
      // Before every early return below: each of them leaves `sx`/`dragBase`
      // unset, and the flag is what stops a later lift being measured against
      // them anyway. A drag already in flight is handed back rather than
      // stranded at its offset.
      if (e.touches && e.touches.length > 1) {
        if (dragAxis === "x") springBack();
        multiTouch = true;
        dragAxis = "none";
        return;
      }
      // The only finger on the glass, so whatever the last sequence was, this
      // is a fresh one. Self-healing on purpose: a sequence that ended in a
      // cancel rather than a lift must not leave the flag raised over it.
      multiTouch = false;
      // A section turn is still laying out (or its View Transition is
      // holding the screen): a gesture started now would capture a stale
      // scroll base and fight the hand-off. Ignore the touch entirely.
      peekTouch = false;
      if (sectionTurnInFlight) {
        dragAxis = "none";
        skipTap = true;
        return;
      }
      // A peek is up for a snapshot: no drag or press may start on the shifted
      // page, but a tap still turns or toggles the chrome once it lifts.
      if (peekInFlight) {
        dragAxis = "none";
        skipTap = false;
        peekTouch = true;
        if (e.touches && e.touches.length === 1) {
          var pt0 = e.touches[0];
          sx = stableX(pt0);
          sy = pt0.clientY;
          st = nowMs();
        }
        return;
      }
      // A live selection owns the screen. Its handles and menu are host
      // views that take their own touches, so anything reaching the page is
      // a tap-away — never a page turn under a menu about a passage on it.
      if (hasSelection()) {
        dragAxis = "none";
        skipTap = false;
        dismissing = true;
        if (e.touches && e.touches.length === 1) {
          var dt = e.touches[0];
          sx = stableX(dt);
          sy = dt.clientY;
          st = nowMs();
        }
        return;
      }
      // Host install: gestures over the reading surface (stage incl.
      // its margins, and the passive bottom bar) are page gestures;
      // buttons, links, sheets, and drawers keep their own touch
      // semantics untouched.
      if (isHost) {
        var tg = e.target;
        var onSurface = tg && tg.closest && tg.closest(".rd-stage, .rd-bottom");
        var onControl = tg && tg.closest && tg.closest("button, a, [role=\"button\"], input, textarea, .rd-drawer, .rd-aa-panel, .rd-note-composer, .rd-search-drawer, .m-sheet, .m-sheet-scrim");
        if (!onSurface || onControl) { dragAxis = "none"; skipTap = true; return; }
      }
      skipTap = false;
      if (!e.touches || e.touches.length !== 1) { dragAxis = "none"; return; }
      var t = e.touches[0];
      sx = stableX(t);
      sy = t.clientY;
      st = nowMs();
      dragAxis = null;
      dragPx = 0;
      dragIntentPx = 0;
      dragVx = 0;
      velocitySamples = [];
      // A new touch catches a settling page at its destination.
      finishTurnAnim();
      var c = pageContainer();
      dragBase = c ? c.scrollLeft : 0;

      // Arm the long press. Near UIKit's own 0.5s: short enough that holding
      // a word feels answered, long enough that a swipe which starts with a
      // moment's settle isn't mistaken for one. Movement past the slop in
      // `touchmove` disarms it, the way `allowableMovement` does.
      pressAt = hostPoint(t);
      pressTimer = setTimeout(function () {
        pressTimer = null;
        if (dragAxis !== null) return;
        // Held this long, the touch is not a tap whatever it found. Without
        // this a press that selects nothing — on an illustration, or on the
        // empty page below a chapter's last line — falls through to the tap
        // handler on lift and turns the page or toggles the chrome.
        skipTap = true;
        if (!beginSelectionAt(pressAt.x, pressAt.y)) return;
        selecting = true;
        // The finger is now drawing a selection, so this touch can no longer
        // become a page drag either.
        dragAxis = "none";
      }, 420);
    }, { passive: true });

    doc.addEventListener("touchmove", function (e) {
      if (selecting) {
        // Keep the page still under a selection being drawn, and extend to
        // the word the finger is over.
        e.preventDefault();
        if (e.touches.length === 1) {
          var sp = hostPoint(e.touches[0]);
          extendSelectionTo(sp.x, sp.y);
        }
        return;
      }
      if (pressTimer && e.touches.length === 1) {
        // Movement past the press slop means this is a swipe, not a hold.
        var pt = e.touches[0];
        if (Math.abs(stableX(pt) - sx) > 10 || Math.abs(pt.clientY - sy) > 10) {
          cancelPress();
        }
      }
      if (multiTouch || bookIsRTL() || dismissing || dragAxis === "none") return;
      if (e.touches.length !== 1) { springBack(); return; }
      var t = e.touches[0];
      var x = stableX(t);
      var dx = x - sx;
      if (dragAxis === null) {
        // The dead zone protects taps and long-press selection. The reader is
        // paginated, so late horizontal intent may engage despite vertical
        // finger drift.
        if (Math.abs(dx) < 8) return;
        // The host's pan recognizer takes this one and curls the page.
        if (curlOwns(dx < 0 ? 1 : -1)) {
          dragAxis = "none";
          cancelPress();
          return;
        }
        dragAxis = "x";
        cancelPress();
        sx = x;
        sy = t.clientY;
        dx = 0;
        velocitySamples = [{ x: x, t: nowMs() }];
        var ac = pageContainer();
        if (ac) armViews(ac, true);
      }
      e.preventDefault();

      var now = nowMs();
      sampleVelocity(x, now);
      var c = pageContainer();
      if (!c) return;
      var d = pageDelta();
      var lo = Math.max(dragBase - maxScroll(c), d ? -d : -Infinity);
      var hi = Math.min(dragBase, d ? d : Infinity);
      dragIntentPx = d ? Math.max(-d, Math.min(d, dx)) : dx;

      // Within a section the page tracks the finger exactly. At a chapter
      // edge, a short resisted pull communicates the boundary while the full
      // gesture intent remains available to choose the next section.
      var resisted = dx;
      if (resisted < lo) resisted = lo + (resisted - lo) * 0.18;
      if (resisted > hi) resisted = hi + (resisted - hi) * 0.18;
      var edge = d ? Math.min(48, d * 0.12) : 48;
      dragPx = Math.max(lo - edge, Math.min(hi + edge, resisted));
      dragPending = dragPx;
      if (!dragRaf) dragRaf = requestAnimationFrame(applyDrag);
    }, { passive: false });

    doc.addEventListener("touchcancel", function (e) {
      cancelPress();
      if (selecting) {
        selecting = false;
        endSelectionDrag();
        return;
      }
      springBack();
      // A cancel with fingers left down is the system taking the gesture
      // mid-sequence; the rest of it is no more a page gesture than the part
      // already seen. The clear below is belt-and-braces — `touchstart`
      // already heals the flag for the next sequence — so deleting it alone
      // changes no behaviour a test can see; the recovery is the contract,
      // not either line on its own.
      if (e && e.touches && e.touches.length) {
        dragAxis = "none";
        return;
      }
      multiTouch = false;
    }, { passive: true });

    doc.addEventListener("touchend", function (e) {
      cancelPress();
      var axis = dragAxis;
      // Settle the range the finger drew: this is the emit that carries the
      // CFI and the overlapping highlight, which the drag emits leave out.
      if (selecting) {
        selecting = false;
        dragAxis = null;
        skipTap = false;
        endSelectionDrag();
        return;
      }
      // A finger is still on the glass, or one was alongside this one earlier
      // in the sequence. Neither a tap nor a turn can be read off it: `sx` and
      // `dragBase` belong to a different finger. Clearing `dragAxis` here is
      // what used to re-arm the drag for the finger still down — against a
      // `dragBase` of 0, which the settle then wrote to `scrollLeft`, landing
      // the reader on the chapter's first page.
      if (multiTouch || (e.touches && e.touches.length)) {
        // `springBack` rather than a bare `stopDragRaf`: this handler may have
        // armed a drag and be learning about the other finger only now — a
        // lift that reports one still down, with no `touchstart` for it, is
        // what a touch sequence captured to another document looks like.
        // Dropping the raf there would leave the page at its dragged offset.
        // A no-op when no drag was armed, which is the ordinary case.
        springBack();
        if (e.touches && e.touches.length) {
          dragAxis = "none";
          return;
        }
        multiTouch = false;
        dragAxis = null;
        skipTap = false;
        dismissing = false;
        return;
      }
      stopDragRaf(axis === "x");
      dragAxis = null;
      if (dismissing) {
        dismissing = false;
        // A tap anywhere on the page puts the selection away — and does
        // nothing else. Turning the page or toggling the chrome on the same
        // tap would be two answers to one gesture.
        if (e.changedTouches && e.changedTouches.length) {
          var dt = e.changedTouches[0];
          if (Math.abs(stableX(dt) - sx) < 10 &&
              Math.abs(dt.clientY - sy) < 10 &&
              nowMs() - st < 700) {
            clearSelection();
          }
        }
        return;
      }
      // A touch whose outcome is already decided yields no *tap*. It is not
      // read before the drag block below, though: a long press that selected
      // nothing leaves the touch free to become a swipe, and returning here
      // with `axis === "x"` would strand the page at its dragged offset —
      // `stopDragRaf(true)` has just flushed that offset to the DOM and only
      // the drag block brings it back.
      var tapSuppressed = skipTap;
      skipTap = false;
      if (!e.changedTouches || !e.changedTouches.length) return;
      var t = e.changedTouches[0];
      var endX = stableX(t);
      var endAt = nowMs();
      var dx = endX - sx;
      var dy = t.clientY - sy;
      var dt = endAt - st;

      if (axis === "x") {
        var c = pageContainer(), d = pageDelta();
        if (!c || !d) return;
        sampleVelocity(endX, endAt);
        var dir = 0;
        // Synthesized and real slow drags can reverse slightly at lift-off;
        // velocity only overrides position for an actual short flick.
        if (Math.abs(dragVx) > 0.45 && dt < 650) dir = dragVx < 0 ? 1 : -1;
        else if (Math.abs(dragIntentPx) > d * 0.3) dir = dragIntentPx < 0 ? 1 : -1;
        if (dir === 0) {
          animateOffsetTo(c, dragBase, dragPx, 0, 180);
          return;
        }
        dropPendingSeek();
        var target = dragBase + dir * d;
        if (target < -0.5 || target > maxScroll(c) + 0.5) {
          // Preserve the resisted drag in the outgoing snapshot so it
          // continues smoothly instead of flashing back to centre first.
          // At the book's first/last page there is nothing to turn to —
          // settle the pulled page back instead of stranding the offset.
          if (!turnAcrossSection(dir)) {
            animateOffsetTo(c, dragBase, dragPx, 0, 180);
          }
          return;
        }
        var remaining = Math.abs((-dir * d) - dragPx) / d;
        animateOffsetTo(c, dragBase, dragPx, -dir * d, 150 + remaining * 120);
        return;
      }

      // Past the drag block, so a touch that began on a control still ends
      // here rather than reaching the turns below.
      if (tapSuppressed) return;

      // RTL fallback: the classic swipe-at-release turn.
      if (bookIsRTL() && Math.abs(dx) > 45 && Math.abs(dx) > Math.abs(dy) * 1.5) {
        if (dx < 0) next(); else prev();
        return;
      }

      // Otherwise a stationary tap. A highlight under it wins, the reader's own
      // or others' — the passage is the more specific target — then the outer
      // 20% gutters turn the page, and anything else toggles the chrome.
      if (Math.abs(dx) < 10 && Math.abs(dy) < 10 && dt < 500) {
        var tap = hostPoint(t);
        var hit = peekTouch ? null : annotationAtHostPoint(tap.x, tap.y, e.target);
        if (hit) {
          emitAnnotationTap(hit);
          return;
        }
        var w = window.innerWidth || 360;
        if (tap.x > w * 0.8) turnTap(1);
        else if (tap.x < w * 0.2) turnTap(-1);
        // A centre tap toggles the reader chrome for distraction-free reading.
        else emitToggleChrome();
      }
    }, { passive: true });
  }

  // Ask the host to toggle the reader chrome (top/bottom bars). The bars are
  // native views; rather than reach them from here (it would split state
  // across two owners), we signal through the same `__omnibusOn*` bridge the
  // rest of the glue uses and let the host flip its own state — the single
  // source of truth.
  function emitToggleChrome() {
    if (typeof window.__omnibusOnToggleChrome === "function") {
      window.__omnibusOnToggleChrome("");
    }
  }

  function setFontSize(px) {
    if (!rendition) return;
    rendition.themes.fontSize(px + "px");
    currentFontSize = px;
    applyMarkStyles();
    scheduleAnnotationRepaint();
  }

  // Paint the *host* document the same ground as the page.
  //
  // The stage is inset from the safe areas, so the bands above and below it are
  // host document, not book. Left on the stylesheet's dark fallback they stay
  // dark behind a white page — which reads as a broken frame around the prose
  // now that the chrome floats over those bands instead of covering them.
  function applyHostGround(name) {
    if (!document.documentElement) return;
    document.documentElement.style.setProperty(
      "--page",
      backgroundColorForTheme(name)
    );
  }

  function setTheme(name) {
    if (!rendition) return;
    currentTheme = name;
    applyHostGround(name);
    applyMarkStyles();
    shared.setInk(foregroundColorForTheme(name));
    // Re-tint reader-owned colours in every rendered section for the new ground.
    try {
      rendition.getContents().forEach(function (c) {
        applyThemeColors(c.document);
      });
    } catch (e) {
      /* no rendered sections yet */
    }
  }

  // A named stack, or null/"" for Original — which removes the override.
  function setFont(family) {
    if (!rendition) return;
    currentFontFamily = family || null;
    try {
      rendition.getContents().forEach(function (c) {
        applyFontFamily(c.document);
        armFontRepaint(c.document);
      });
    } catch (e) {
      /* no rendered sections yet */
    }
    scheduleAnnotationRepaint();
  }

  function setLineHeight(value) {
    if (!rendition) return;
    rendition.themes.override("line-height", value);
    currentLineHeight = Number(value) || currentLineHeight;
    applyMarkStyles();
    scheduleAnnotationRepaint();
  }

  function setMargins(maxWidth) {
    if (!rendition) return;
    rendition.themes.override("max-width", maxWidth);
    rendition.themes.override("margin", "0 auto");
    scheduleAnnotationRepaint();
  }

  function setJustify(on) {
    if (!rendition) return;
    rendition.themes.override("text-align", on ? "justify" : "start");
    scheduleAnnotationRepaint();
  }

  // Single vs two-page spread. "none" forces one column; "auto" lets epub.js
  // pair pages when the viewport is wide enough.
  function setSpread(mode) {
    if (!rendition) return;
    try {
      rendition.spread(mode);
    } catch (e) {
      /* older epub.js builds may not expose spread() */
    }
    scheduleAnnotationRepaint();
  }

  // marks-pane draws a highlight from `range.getClientRects()`, which also
  // returns the border box of any element the range wholly contains — a
  // middle paragraph, an image between two — and then *keeps* that box,
  // discarding the text boxes inside it as duplicates. So a highlight run
  // across three paragraphs was painted as a block over the second. Swap in
  // the text-only walk the selection tint uses. The class is not exported,
  // so it is patched through the first mark that exists, once — the method
  // lives on the base Mark, so Highlight and Underline both pick it up.
  // Answers true the one time it patched, and the caller repaints: the mark
  // that carried the patch in was drawn the old way.
  var markRectsPatched = false;

  function patchMarkRects() {
    if (markRectsPatched || !rendition || !rendition.manager || !rendition.manager.views) {
      return false;
    }
    var views = rendition.manager.views;
    var all = typeof views.all === "function" ? views.all() : [];
    for (var i = 0; i < all.length; i++) {
      var marks = all[i] && all[i].pane && all[i].pane.marks;
      if (!marks || !marks.length) continue;
      var proto = Object.getPrototypeOf(marks[0]);
      while (proto && !Object.prototype.hasOwnProperty.call(proto, "filteredRanges")) {
        proto = Object.getPrototypeOf(proto);
      }
      if (!proto) continue;
      proto.filteredRanges = function () {
        return textRects(this.range);
      };
      markRectsPatched = true;
      return true;
    }
    return false;
  }

  // Re-render every attached view's marks pane from live range rects.
  // epub.js only repaints marks inside a view reframe, and expand() skips
  // the reframe whenever a reflow lands on the same quantized column count —
  // so a font-size step (or webfont swap) that keeps the page count leaves
  // every highlight frozen at the previous layout's pixel rects. Ported from
  // the web fork (frontend-js/src/vendor/reader/epub-reader-glue.js); `applyMarkStyles`
  // restyles marks but never re-measures them, so it is not a substitute.
  function repaintAnnotations() {
    if (!rendition || !rendition.manager || !rendition.manager.views) return;
    var views = rendition.manager.views;
    var all = typeof views.all === "function" ? views.all() : [];
    for (var i = 0; i < all.length; i++) {
      var pane = all[i] && all[i].pane;
      if (!pane) continue;
      try {
        pane.render();
      } catch (e) {
        /* view mid-teardown */
      }
    }
    shared.render();
  }

  // Repaint once the pending reflow has settled: after the next paint
  // (double rAF), plus a timer backstop for settles the frame pass runs
  // ahead of (webfont activation, epub.js's own debounced expand).
  function scheduleAnnotationRepaint() {
    requestAnimationFrame(function () {
      requestAnimationFrame(repaintAnnotations);
    });
    if (annotationRepaintTimer) clearTimeout(annotationRepaintTimer);
    annotationRepaintTimer = setTimeout(function () {
      annotationRepaintTimer = null;
      repaintAnnotations();
    }, 450);
  }

  // How a mark is drawn, as one host-document rule.
  //
  // epub.js hands its `styles` to the mark's `<g>` as presentation
  // attributes. `fill` inherits down to the `<rect>`s it draws, but geometry
  // properties like `rx` don't — and the blend has to follow the reading
  // theme, which an attribute set once at insert time can't. A stylesheet
  // does both, and a CSS rule outranks a presentation attribute, so this is
  // the last word on either.
  //
  // The blend is the whole trick: `multiply` on a light page keeps black
  // type black under the colour, and `screen` on a dark one keeps white type
  // white. Use either on the wrong ground and the passage goes muddy.
  function markStyleCss(theme) {
    var light = theme === "light" || theme === "sepia";
    return (
      "#stage svg g[ref^='hl-']{" +
      "mix-blend-mode:" + (light ? "multiply" : "screen") + ";" +
      // Opacity on the *group*, not the fill: the rects below are grown
      // until they touch, and group opacity composites the whole set once,
      // so the overlaps don't darken into seams the way per-shape alpha
      // would.
      // The blend leaves the type alone at any strength — `screen` maps white
      // to white and `multiply` maps black to black — so this trades against
      // nothing but how loud the mark is.
      "opacity:" + (light ? "0.42" : "0.62") + ";}" +
      // Square. Rounded ends made a marked paragraph read as a stack of
      // separate pills rather than as one continuous run of marked text.
      "#stage svg g[ref^='hl-'] rect{" +
      // Every paint inside the group is fully opaque, and the group's own
      // `opacity` above does all the fading — that is the only way the mark
      // comes out one flat colour. epub.js merges its own defaults into the
      // style object (`Object.assign({fill:"yellow","fill-opacity":"0.3"},
      // styles)`), so without this the fill runs at 0.3 against whatever else
      // is painted at 1 and the mark bands into three tones: a bright rim, a
      // washed middle, and a dark seam where consecutive lines overlap.
      "fill-opacity:1;" +
      // Grown about its own centre, and only vertically — see `markScaleY`.
      "transform-box:fill-box;transform-origin:center;" +
      "transform:scaleY(" + markScaleY() + ");}" +
      // The note cue is a rule under the passage, so it neither blends nor
      // fades — it has to stay legible over its own highlight.
      "#stage svg g[ref='omn-note']{mix-blend-mode:normal;}" +
      // epub.js draws an underline as a `<line>` *plus* a bounding `<rect>`
      // with `fill:none`. That rect inherits the group's stroke, so the cue
      // came out as a box around the passage rather than a rule under it.
      "#stage svg g[ref='omn-note'] rect{stroke:none;}"
    );
  }

  // How much to grow a mark so consecutive lines meet, as a vertical scale.
  //
  // `getClientRects` measures the font box while the lines are set on the
  // line box, and the difference is the leading — which is exactly what
  // shows through as a stripe between the lines of a highlighted paragraph.
  // The 1.15 is roughly the share of the line box the glyphs occupy, so the
  // ratio is the leading the current line-height adds back.
  //
  // Scaling is what keeps the growth vertical. Growing the rect with a
  // stroke, as this used to, also pushed the mark half a stroke past the
  // first letter — so a highlight looked like it began on the space before
  // the word rather than on the word.
  function markScaleY() {
    var scale = currentLineHeight / 1.15;
    return Math.round(Math.min(1.9, Math.max(1, scale)) * 1000) / 1000;
  }

  function applyMarkStyles() {
    var style = document.getElementById("__omnibus_marks");
    if (!style) {
      style = document.createElement("style");
      style.id = "__omnibus_marks";
      document.head.appendChild(style);
    }
    style.textContent = markStyleCss(currentTheme);
  }

  // Solid fills — transparency is applied once via `fill-opacity` above.
  // Baking alpha into the colour too would multiply with it (0.3 x 0.3) and
  // render the highlight nearly invisible.
  var HIGHLIGHT_COLORS = {
    amber:  "rgb(245, 158, 11)",
    green:  "rgb(34, 197, 94)",
    blue:   "rgb(59, 130, 246)",
    rose:   "rgb(244, 63, 94)",
    violet: "rgb(139, 92, 246)",
  };

  // The cfiRange of a highlight the selection runs through, if any, so the
  // host can offer "Remove Highlight" the way Apple Books does when your
  // selection touches one.
  //
  // Compared as live DOM ranges rather than by parsing CFI strings: epub.js
  // can hand back the range for a stored annotation, and boundary-point
  // comparison is then exact and standard.
  function overlappingAnnotation(range) {
    if (!rendition || !rendition.annotations) return null;
    var store = rendition.annotations._annotations;
    if (!store || !range) return null;
    var keys = Object.keys(store);
    for (var i = 0; i < keys.length; i++) {
      var entry = store[keys[i]];
      if (!entry || entry.type !== "highlight") continue;
      try {
        var other = rendition.getRange(entry.cfiRange);
        if (!other) continue;
        // Overlap iff each range begins before the other ends.
        var otherStartsBeforeThisEnds =
          range.compareBoundaryPoints(Range.START_TO_END, other) < 0;
        var thisStartsBeforeOtherEnds =
          other.compareBoundaryPoints(Range.START_TO_END, range) < 0;
        if (otherStartsBeforeThisEnds && thisStartsBeforeOtherEnds) {
          return entry.cfiRange;
        }
      } catch (e) {
        /* a stored range in another section can't be resolved here */
      }
    }
    return null;
  }

  function windowOfRange(range) {
    try {
      var doc = range.startContainer.ownerDocument;
      return (doc && doc.defaultView) || null;
    } catch (e) {
      return null;
    }
  }

  // What a tap at a point opens, in host-window coordinates: the reader's own
  // highlight there and the dotted line there, either of which may be missing,
  // or null for neither.
  //
  // Hit-tested here rather than bound to the mark's own DOM listener: that
  // listener fires on `touchstart`, so a swipe that merely *began* on a
  // highlighted word opened a menu about it, and the tap also reached the
  // document as a page tap — two events for one touch, which the host could
  // only ever pair up by arrival time.
  function annotationAtHostPoint(x, y, target) {
    var own = ownHighlightAt(x, y);
    // A link keeps its own tap.
    var onLink = target && target.closest && target.closest("a[href]");
    var line = onLink ? null : shared.at(x, y);
    if (!own && !line) return null;
    return {
      cfiRange: own ? own.cfiRange : null,
      rects: own ? own.rects : [],
      line: line,
    };
  }

  // The reader's own highlight under a point, with the same per-line geometry
  // a selection reports so the host anchors one menu the same way for both.
  function ownHighlightAt(x, y) {
    if (!rendition || !rendition.annotations) return null;
    var store = rendition.annotations._annotations;
    if (!store) return null;
    var keys = Object.keys(store);
    for (var i = 0; i < keys.length; i++) {
      var entry = store[keys[i]];
      if (!entry || entry.type !== "highlight") continue;
      // A string compare against the current spine item before the expensive
      // part: `getRange` parses a CFI and walks the DOM, and a well-marked
      // book has hundreds of these — paying that for every one on every tap
      // is what would put a stutter on turning the page.
      if (currentSectionBase &&
          String(entry.cfiRange).split("!")[0] !== currentSectionBase) {
        continue;
      }
      var range = null;
      try {
        range = rendition.getRange(entry.cfiRange);
      } catch (e) {
        continue;
      }
      var win = range && windowOfRange(range);
      if (!win) continue;
      var rects = lineRects(range, win);
      for (var k = 0; k < rects.length; k++) {
        var r = rects[k];
        // A little slop: a finger aiming at a line of type lands low, and
        // the mark is only as tall as the line box.
        if (x >= r.x - 4 && x <= r.x + r.width + 4 &&
            y >= r.y - 6 && y <= r.y + r.height + 6) {
          return { cfiRange: entry.cfiRange, rects: rects };
        }
      }
    }
    return null;
  }

  function emitAnnotationTap(hit) {
    if (typeof window.__omnibusOnAnnotationTap !== "function" || !hit) return;
    try {
      window.__omnibusOnAnnotationTap(JSON.stringify(hit));
    } catch (e) {
      /* ignore handler errors */
    }
  }

  function addAnnotation(cfiRange, color, hasNote) {
    if (!rendition) return;
    var fill = HIGHLIGHT_COLORS[color] || HIGHLIGHT_COLORS.amber;
    // No DOM listener on the mark — taps are hit-tested at touchend against
    // `annotationAtHostPoint`, which keeps one touch to one outcome.
    var onTap = function () {};
    // `fill` inherits from the <g> down to the rects marks-pane draws; the
    // stylesheet above does the rest.
    rendition.annotations.add(
      "highlight", cfiRange, {}, onTap, "hl-" + color, { fill: fill }
    );
    if (patchMarkRects()) repaintAnnotations();
    // A note is otherwise invisible on the page: without a cue, the only way
    // to find your own annotation is to remember where you left it.
    if (hasNote) {
      rendition.annotations.add(
        "underline", cfiRange, {}, onTap,
        "omn-note",
        { stroke: fill, "stroke-opacity": "0.95", "stroke-width": "2" }
      );
    }
  }

  function removeAnnotation(cfiRange) {
    if (!rendition) return;
    removeMark(cfiRange, "highlight");
    removeMark(cfiRange, "underline");
  }

  // `annotations.remove` throws when the mark isn't there, and the note
  // underline only exists for some highlights.
  function removeMark(cfiRange, type) {
    try {
      rendition.annotations.remove(cfiRange, type);
    } catch (e) {
      /* not present */
    }
  }

  function clearAnnotations() {
    if (!rendition || !rendition.annotations) return;
    var store = rendition.annotations._annotations;
    if (!store) return;
    var keys = Object.keys(store);
    for (var i = 0; i < keys.length; i++) {
      var entry = store[keys[i]];
      if (entry && (entry.type === "highlight" || entry.type === "underline")) {
        removeMark(entry.cfiRange, entry.type);
      }
    }
  }

  // Marks others' highlights on the page: `[{ id, cfi, createdAt, text, hasNote }]`,
  // replacing the last list. Drawn in a layer of their own, so nothing the
  // reader does to a highlight of theirs touches one.
  function setSharedHighlights(highlights) {
    shared.set(highlights);
  }

  function clearSharedHighlights() {
    shared.open(null);
    shared.set([]);
  }

  // Tints the line of the highlight with this id while its list is open; null ends it.
  function openSharedHighlight(id) {
    shared.open(id);
  }

  function destroy() {
    clearSharedHighlights();
    if (!rendition) return;
    teardown();
  }

  // Walk the nested TOC into a flat [{label, href, level}] list and hand it
  // to the host. Level is the nesting depth (0 = top), used to indent
  // the contents drawer. Re-emittable on demand via requestToc().
  // Where a TOC entry starts, in whole-book pages and percent.
  //
  // Only resolvable once the locations pass has run, which is why the toc is
  // emitted twice — once bare so the contents list is usable immediately, then
  // again with positions. Backs the page numbers in the contents list and the
  // "which chapter is this?" readout while scrubbing.
  function tocEntryPosition(href) {
    if (!sectionRanges || !book || !book.spine || !href) return null;
    var section;
    try {
      section = book.spine.get(String(href).split("#")[0]);
    } catch (e) {
      return null;
    }
    if (!section || typeof section.cfiBase !== "string") return null;
    var range = sectionRanges["epubcfi(" + section.cfiBase];
    if (!range) return null;
    var total = (book.locations && book.locations.total) || 0;
    return {
      page: range.first + 1,
      pct: total > 0 ? Math.round((range.first / total) * 100) : 0,
    };
  }

  function collectToc(items, level, out) {
    if (!items) return;
    for (var i = 0; i < items.length; i++) {
      var href = items[i].href || "";
      var entry = {
        label: (items[i].label || "").trim(),
        href: href,
        level: level,
      };
      var at = tocEntryPosition(href);
      if (at) {
        entry.page = at.page;
        entry.pct = at.pct;
      }
      out.push(entry);
      if (items[i].subitems) collectToc(items[i].subitems, level + 1, out);
    }
  }

  function emitToc() {
    if (typeof window.__omnibusOnToc !== "function") return;
    var out = [];
    if (book && book.navigation && book.navigation.toc) {
      collectToc(book.navigation.toc, 0, out);
    }
    try {
      window.__omnibusOnToc(JSON.stringify(out));
    } catch (e) {
      /* ignore handler errors */
    }
  }

  function requestToc() {
    emitToc();
  }

  // epub.js's own content-link handling (wired in its Rendition constructor,
  // ahead of any hook this file registers) calls the *plain* `rendition
  // .display(href)` on every `<a href>` tap inside the book — bypassing both
  // corrections `display()` below applies (zero-size anchor resolution and
  // the fonts/theme settle-then-redisplay), which is why in-book links land
  // a page or two off while TOC/CFI navigation (which already goes through
  // `display()`) is accurate. epub.js emits a "linkClicked" event with the
  // fully-resolved in-book path *before* issuing that plain display, so we
  // piggyback on its own resolution (no need to reimplement href/base-tag
  // parsing) and re-run the same href through our corrected `display()`.
  // epub.js's own plain display() still fires first, but `rendition.display`
  // serializes calls through an internal queue and short-circuits a
  // still-in-flight one when a newer call arrives — the same "call display,
  // then call it again" pattern `displaySettled()` already relies on to
  // correct TOC navigation — so our corrected redisplay simply supersedes
  // the stale uncorrected one before the user sees it settle.
  function installContentLinkNav() {
    if (!rendition || !rendition.hooks || !rendition.hooks.content) return;
    rendition.hooks.content.register(function (contents) {
      if (!contents || typeof contents.on !== "function") return;
      contents.on("linkClicked", function (href) {
        if (!book || !book.path) return;
        display(book.path.relative(href));
      });
    });
  }

  // Navigate to a TOC href or a CFI (highlight / bookmark target).
  // Display `target`, then re-display it once the section's fonts/theme have
  // settled. The first pass measures the target's column in a freshly
  // rendered iframe whose metrics can still shift (webfont swap, theme
  // injection) — the reflow leaves the viewport pages past the target, and
  // the follow-up display corrects it against the final layout.
  // Wait for the active section's webfonts to settle, then re-display
  // `target` against the final layout. Returns a promise resolving once the
  // corrective redisplay completes, so callers can sequence on it.
  function redisplayWhenSettled(target, stillCurrent) {
    var doc = null;
    try {
      var contents = rendition.getContents();
      var c = contents && contents[0];
      doc = c && c.document;
    } catch (e) {
      /* best effort */
    }
    var ready =
      doc && doc.fonts && doc.fonts.ready ? doc.fonts.ready : Promise.resolve();
    // The web build's section iframe is sandboxed WITHOUT allow-scripts, and
    // a promise minted by a scripting-disabled realm never settles — awaiting
    // fonts.ready bare would hang forever there. Race it against a bounded
    // timer: where fonts.ready works (mobile WebView opts into scripts) the
    // correction stays font-accurate, and elsewhere the timer still
    // redisplays after the layout has settled.
    var bounded = Promise.race([
      ready,
      new Promise(function (res) {
        setTimeout(res, 1500);
      }),
    ]);
    return bounded
      .then(function () {
        return new Promise(function (res) {
          setTimeout(res, 80);
        });
      })
      .then(function () {
        if (stillCurrent && !stillCurrent()) return;
        if (rendition) return rendition.display(target);
      });
  }

  // Hide the stage while a navigation corrects itself.
  //
  // `displaySettled` lands a first pass, waits for fonts/injected CSS, then
  // re-displays — and that correction is a visible twitch on every chapter
  // jump. The book-open path already hides exactly this behind the host's
  // loading overlay; navigation had no equivalent.
  //
  // The stage's own opacity is the veil rather than a colour-filled overlay:
  // the web view is transparent and the host paints the reader ground beneath
  // it, so fading the stage out reveals the correct page colour in every
  // theme, with nothing to keep in sync.
  var settleFadeToken = 0;

  function beginSettleFade() {
    // Without scripts in the section iframe `fonts.ready` never settles, so
    // the correction only lands on `redisplayWhenSettled`'s 1.5s fail-safe —
    // far too long to hold a blank stage. Those builds keep the old visible
    // correction rather than trading a twitch for a stall.
    if (!scriptedContentAllowed) return function () {};

    var stage = rendition && rendition.manager && rendition.manager.container;
    if (!stage) return function () {};

    var token = ++settleFadeToken;
    // Out instantly — a fade-out would show the very frame we're hiding.
    stage.style.transition = "none";
    stage.style.opacity = "0";

    var reveal = function () {
      if (settleFadeToken !== token) return;
      settleFadeToken++;
      stage.style.transition = "opacity 180ms ease-out";
      stage.style.opacity = "1";
    };
    // Fail-open: a settle chain that never resolves must not leave the reader
    // showing a blank page forever.
    setTimeout(reveal, 2500);
    return reveal;
  }

  // Drop the veil outright (teardown, or a book swap mid-navigation) so a
  // later mount can never start with a hidden stage.
  function endSettleFade() {
    settleFadeToken++;
    var stage = rendition && rendition.manager && rendition.manager.container;
    if (!stage) return;
    stage.style.transition = "";
    stage.style.opacity = "";
  }

  function displaySettled(target) {
    if (!rendition) return;
    var reveal = beginSettleFade();
    rendition
      .display(target)
      .then(function () {
        return redisplayWhenSettled(target);
      })
      .then(reveal, function () {
        /* target may be gone after a teardown */
        reveal();
      });
  }

  // Saved positions are viewport-start CFIs — exact column boundaries — and
  // epub.js's column rounding can land `display(cfi)` one spread EARLY for a
  // boundary CFI (the target then sits just past the visible range). Compare
  // the target against the settled viewport and page once toward it. One
  // bounded step, best effort: anything further off is left where it landed.
  function nudgeToTarget(target) {
    try {
      var loc = rendition && rendition.currentLocation();
      if (!loc || !loc.start || !loc.end) return Promise.resolve();
      var cmp = new ePub.CFI();
      if (cmp.compare(target, loc.end.cfi) >= 0) {
        return rendition.next();
      }
      if (cmp.compare(target, loc.start.cfi) < 0) {
        return rendition.prev();
      }
    } catch (e) {
      /* CFI compare is best effort */
    }
    return Promise.resolve();
  }

  // Drop any pending or in-flight resize correction and resume relocates
  // immediately. A user-initiated turn (next/prev, a swipe across a
  // section) mid-burst is real reading movement: muting through the
  // correction — or worse, letting a correction already in flight land
  // afterward and stomp the turn's own relocate with a stale echo of the
  // pre-resize target — leaves the page indicator, restore anchor, and
  // persist trigger out of step with where the reader actually turned to
  // (review finding on #2081). Bumping the generation is what lets a
  // correction chain already past this point (mid `display()`/settle)
  // notice it's stale and skip its landing instead.
  function cancelResizeCorrection() {
    resizeCorrectionGen++;
    if (resizeCorrectionTimer) {
      clearTimeout(resizeCorrectionTimer);
      resizeCorrectionTimer = null;
    }
    resizeSettling = false;
    resizeCorrectionTarget = null;
  }

  // The corrected, echo-tagged counterpart to epub.js's own resize-driven
  // re-display (issue #2081). `resizeSettling` mutes every relocate —
  // including the raw, uncorrected ones epub.js's own onResized fires
  // straight through `rendition.display()` — from the first "resized"
  // event of a burst until this fires once, reporting the settled, nudged
  // landing as a single echo. `RelocateData.isMovement` in
  // ReaderWebView.swift is what keeps the host from persisting it or
  // moving `restoreCFI`.
  function finishResizeCorrection(r, gen) {
    // Superseded by a user turn (cancelResizeCorrection) or a newer resize
    // burst — that path already resumed relocates (or will report its own
    // landing); this one has nothing current to say.
    if (gen !== resizeCorrectionGen) return;
    resizeSettling = false;
    if (rendition !== r) return;
    var loc = null;
    try {
      loc = rendition.currentLocation();
    } catch (e) {
      /* not ready */
    }
    if (loc && loc.start) {
      emitRelocate(loc, true);
    } else if (rendition.location) {
      emitRelocate(rendition.location, true);
    }
  }

  // Re-display the pre-resize target through the same settle-then-redisplay
  // and nudgeToTarget correction the boot restore gets, rather than trusting
  // epub.js's own plain `display()`. Mirrors the boot-restore chain in
  // init() rather than calling displaySettled(), which does not nudge.
  function runResizeCorrection() {
    resizeCorrectionTimer = null;
    var target = resizeCorrectionTarget;
    resizeCorrectionTarget = null;
    var r = rendition;
    if (!target || !r) {
      resizeSettling = false;
      return;
    }
    resizeCorrectionGen++;
    var gen = resizeCorrectionGen;
    var reveal = beginSettleFade();
    r.display(target)
      .then(function () {
        return redisplayWhenSettled(target);
      })
      .then(function () {
        if (gen === resizeCorrectionGen) return nudgeToTarget(target);
      })
      .catch(function () {
        /* keep whatever landed */
      })
      .then(function () {
        reveal();
        finishResizeCorrection(r, gen);
      });
  }

  // Coalesce the two racing resize paths (epub.js's own window-resize
  // listener and installStageResizeWatch's container ResizeObserver) into
  // one corrected redisplay per burst. Anchored to the FIRST target seen —
  // not whichever raw, uncorrected redisplay happens to land last — so a
  // mid-burst measurement can't walk the anchor away from the page the
  // reader was actually on, and repeated rotations can't accumulate drift.
  function scheduleResizeCorrection(target) {
    if (!target || !rendition) return;
    if (!resizeSettling) {
      resizeSettling = true;
      resizeCorrectionTarget = target;
    }
    if (resizeCorrectionTimer) clearTimeout(resizeCorrectionTimer);
    resizeCorrectionTimer = setTimeout(runResizeCorrection, RESIZE_CORRECTION_DEBOUNCE_MS);
  }

  function display(target) {
    if (!rendition || !target) return;
    restoreEchoCfi = null;
    dropPendingSeek();
    var t = String(target);
    var hash = t.indexOf("#");
    // CFIs and bare hrefs pass straight through. Fragment hrefs resolve to
    // the anchor's first *rendered* element first — Gutenberg-style TOCs
    // point at zero-size <a id> markers, and epub.js rounds an empty box to
    // the next column, landing a page past the chapter heading.
    if (hash > 0 && t.indexOf("epubcfi(") !== 0 && book && book.spine) {
      var section = book.spine.get(t.slice(0, hash));
      var id = t.slice(hash + 1);
      if (section) {
        section
          .load(book.load.bind(book))
          .then(function (doc) {
            var el = doc.getElementById(id);
            var probe = el;
            while (probe && !probe.childNodes.length) {
              probe = probe.nextElementSibling;
            }
            var cfi = null;
            try {
              cfi = section.cfiFromElement(probe || el);
            } catch (e) {
              /* fall back to the raw href below */
            }
            displaySettled(cfi || t);
          })
          .catch(function () {
            displaySettled(t);
          });
        return;
      }
    }
    displaySettled(t);
  }

  // Jump to a fraction (0–1) of the whole book — the scrubber's and the
  // cross-format jumps' contract. Positions come from the locations pass, so a
  // seek that arrives first is parked until it lands rather than guessed at.
  // The host sends one only once the page is ready, so a restore has settled.
  // `id` comes back as `settledSeek` once the seek is applied or dropped.
  function seek(fraction, id) {
    if (!rendition) return;
    var f = Number(fraction);
    if (!isFinite(f)) return;
    pendingSeek = Math.max(0, Math.min(1, f));
    pendingSeekId = id === undefined ? null : id;
    applyPendingSeek();
  }

  // A jump target already on screen is a restatement, not movement (#1972) —
  // the web glue's guard of the same name. `rendition.location` trails a turn
  // by a frame, so the drawn page is read first.
  function jumpIsCurrent(cfi) {
    try {
      if (!rendition) return false;
      var loc = rendition.currentLocation();
      if (!loc || !loc.start) loc = rendition.location;
      if (!loc || !loc.start) return false;
      var c = new ePub.CFI();
      var s = loc.start.cfi;
      if (c.compare(cfi, s) === 0) return true;
      var e = loc.end ? loc.end.cfi : null;
      return !!e && c.compare(cfi, s) >= 0 && c.compare(cfi, e) < 0;
    } catch (err) {
      return false;
    }
  }

  function applyPendingSeek() {
    if (pendingSeek === null || !book || !book.locations || !locationsReady) return;
    var cfi = book.locations.cfiFromPercentage(pendingSeek);
    var moves = !!cfi && !jumpIsCurrent(cfi);
    // Before the landing goes out: a rotation's settle would mute it, and its
    // correction would redisplay the pre-jump page.
    if (moves) cancelResizeCorrection();
    // The landing goes out first, as itself: folded into the jump's report it
    // would be the host's first relocate, which it never saves. Its own report
    // may be in the debounce, or still a frame from firing at all.
    if (relocateTimer && rendition.location) {
      clearTimeout(relocateTimer);
      relocateTimer = null;
      emitRelocate(rendition.location);
    } else if (!relocateEmitted) {
      var loc = null;
      try {
        loc = rendition.currentLocation();
      } catch (e) {
        /* not rendered yet */
      }
      if (loc && loc.start) emitRelocate(loc);
    }
    dropPendingSeek();
    // No move: leave the restore's echo standing, and the stage still.
    if (!moves) return;
    // A jump is movement: its landing must not be spent as the restore's echo,
    // or the host renders it and never saves it.
    restoreEchoPending = false;
    display(cfi);
  }

  function copyText(text) {
    if (!text) return;
    try {
      if (navigator.clipboard && navigator.clipboard.writeText) {
        navigator.clipboard.writeText(text);
      }
    } catch (e) {
      /* clipboard unavailable */
    }
  }

  function shareText(text) {
    if (!text) return;
    // Native bridge first: WKWebView exposes no usable Web Share API, so the
    // host installs this shim and presents the OS share sheet itself.
    if (typeof window.__omnibusOnShareText === "function") {
      try {
        window.__omnibusOnShareText(text);
      } catch (e) {
        /* ignore handler errors */
      }
      return;
    }
    try {
      if (navigator.share) {
        navigator.share({ text: text }).catch(function () {});
      } else {
        copyText(text);
      }
    } catch (e) {
      copyText(text);
    }
  }

  // In-book search. Walks each spine section, loads it, runs epub.js's
  // section.find(query), and hands a flat [{ cfi, excerpt, chapter }] array
  // back via __omnibusOnSearchResults. Section loads are throttled by the
  // promise chain so a large book doesn't open every section at once.
  function search(query) {
    if (typeof window.__omnibusOnSearchResults !== "function") return;
    if (!book || !book.spine || !query || !query.trim()) {
      window.__omnibusOnSearchResults(JSON.stringify([]));
      return;
    }
    var q = query.trim();
    var results = [];
    var chain = Promise.resolve();
    book.spine.each(function (section) {
      chain = chain.then(function () {
        if (results.length >= 80) return null;
        return section
          .load(book.load.bind(book))
          .then(function () {
            var found = section.find(q) || [];
            var placer = {
              doc: section.document,
              cfiOf: function (el) { return section.cfiFromElement(el); },
            };
            for (var i = 0; i < found.length && results.length < 80; i++) {
              var chap = findChapter(section.href, found[i].cfi, placer);
              results.push({
                cfi: found[i].cfi,
                excerpt: (found[i].excerpt || "").trim(),
                chapter: chap ? chap.title : "",
              });
            }
            section.unload();
          })
          .catch(function () {
            /* skip unreadable section */
          });
      });
    });
    chain.then(function () {
      window.__omnibusOnSearchResults(JSON.stringify(results));
    });
  }

  // Render a quote card to a canvas and trigger a PNG download. Drawn directly
  // (rather than rasterizing DOM) because the card is a fixed, bespoke layout —
  // a solid background, an italic serif quote, and an attribution footer — so
  // hand-drawing yields crisp output with no heavyweight DOM-capture dependency.
  // Draw the quote card onto an offscreen canvas — the shared renderer behind
  // the export / share / copy actions. Returns null on a bad payload.
  function renderQuoteCanvas(json) {
    var o;
    try {
      o = JSON.parse(json);
    } catch (e) {
      return null;
    }
    var ratios = { "1:1": [1080, 1080], "4:5": [1080, 1350], "9:16": [1080, 1920], "3:4": [1080, 1440] };
    var dim = ratios[o.ratio] || ratios["1:1"];
    var W = dim[0], H = dim[1];
    var canvas = document.createElement("canvas");
    canvas.width = W;
    canvas.height = H;
    var ctx = canvas.getContext("2d");
    if (!ctx) return null;
    var pad = Math.round(W * 0.1);
    ctx.fillStyle = o.bg || "#1a1a1a";
    ctx.fillRect(0, 0, W, H);
    ctx.fillStyle = o.ink || "#ffffff";
    ctx.textBaseline = "top";

    // Header kicker.
    ctx.font = "600 " + Math.round(W * 0.018) + "px ui-monospace, monospace";
    ctx.globalAlpha = 0.55;
    ctx.fillText("OMNIBUS · QUOTE", pad, pad);
    ctx.globalAlpha = 1;

    // Quote body — word-wrapped italic serif.
    var quote = "“" + (o.text || "") + "”";
    var fontPx = Math.round(W * 0.052);
    ctx.font = "italic " + fontPx + "px Georgia, 'Times New Roman', serif";
    var maxW = W - pad * 2;
    var words = quote.split(/\s+/);
    var lines = [];
    var line = "";
    for (var i = 0; i < words.length; i++) {
      var test = line ? line + " " + words[i] : words[i];
      if (ctx.measureText(test).width > maxW && line) {
        lines.push(line);
        line = words[i];
      } else {
        line = test;
      }
    }
    if (line) lines.push(line);
    var lineH = Math.round(fontPx * 1.3);
    var blockH = lines.length * lineH;
    var startY = Math.max(pad * 2.2, (H - blockH) / 2 - lineH);
    for (var j = 0; j < lines.length; j++) {
      ctx.fillText(lines[j], pad, startY + j * lineH);
    }

    // Attribution footer.
    var footY = H - pad - Math.round(W * 0.06);
    ctx.globalAlpha = 0.85;
    ctx.fillRect(pad, footY - Math.round(W * 0.02), W - pad * 2, 2);
    ctx.font = Math.round(W * 0.022) + "px ui-sans-serif, system-ui, sans-serif";
    ctx.fillText((o.author || "").toUpperCase(), pad, footY);
    ctx.font = "italic " + Math.round(W * 0.026) + "px Georgia, serif";
    ctx.fillText(o.subtitle || "", pad, footY + Math.round(W * 0.035));
    ctx.globalAlpha = 1;
    return { canvas: canvas, name: (o.filename || "omnibus-quote") + ".png", title: o.subtitle || "Quote" };
  }

  function downloadBlob(blob, name) {
    var url = URL.createObjectURL(blob);
    var a = document.createElement("a");
    a.href = url;
    a.download = name;
    document.body.appendChild(a);
    a.click();
    document.body.removeChild(a);
    setTimeout(function () {
      URL.revokeObjectURL(url);
    }, 1000);
  }

  function exportQuoteCard(json) {
    var r = renderQuoteCanvas(json);
    if (!r) return;
    r.canvas.toBlob(function (blob) {
      if (!blob) return;
      downloadBlob(blob, r.name);
    }, "image/png");
  }

  // Native share sheet with the rendered PNG. The host's
  // `__omnibusOnShareImage` shim takes priority (WKWebView has no usable Web
  // Share API — the host presents the real sheet); after that, Web Share where it
  // can take files, then a plain download (desktop browsers, older WebViews).
  function shareQuoteCard(json) {
    var r = renderQuoteCanvas(json);
    if (!r) return;
    if (typeof window.__omnibusOnShareImage === "function") {
      try {
        window.__omnibusOnShareImage(JSON.stringify({
          name: r.name,
          dataUrl: r.canvas.toDataURL("image/png"),
        }));
      } catch (e) {
        /* ignore handler errors */
      }
      return;
    }
    r.canvas.toBlob(function (blob) {
      if (!blob) return;
      try {
        var f = new File([blob], r.name, { type: "image/png" });
        if (navigator.canShare && navigator.canShare({ files: [f] })) {
          navigator.share({ files: [f], title: r.title }).catch(function () {
            /* user dismissed the sheet */
          });
          return;
        }
      } catch (e) {
        /* File/Web Share unsupported */
      }
      downloadBlob(blob, r.name);
    }, "image/png");
  }

  // Copy the rendered PNG to the clipboard; falls back to a download when
  // ClipboardItem is unavailable.
  function copyQuoteCardImage(json) {
    var r = renderQuoteCanvas(json);
    if (!r) return;
    r.canvas.toBlob(function (blob) {
      if (!blob) return;
      try {
        if (navigator.clipboard && window.ClipboardItem) {
          var item = new ClipboardItem({ "image/png": blob });
          navigator.clipboard.write([item]).catch(function () {
            downloadBlob(blob, r.name);
          });
          return;
        }
      } catch (e) {
        /* ClipboardItem unsupported */
      }
      downloadBlob(blob, r.name);
    }, "image/png");
  }

  window.OmnibusReader = {
    init: init,
    next: next,
    prev: prev,
    turnSlide: turnAnimated,
    setCurlReady: setCurlReady,
    neighbourKind: neighbourKind,
    whenSettled: whenSettled,
    peek: peek,
    turnInstant: turnInstant,
    setFontSize: setFontSize,
    setTheme: setTheme,
    setFont: setFont,
    setLineHeight: setLineHeight,
    setMargins: setMargins,
    setJustify: setJustify,
    setSpread: setSpread,
    addAnnotation: addAnnotation,
    removeAnnotation: removeAnnotation,
    clearAnnotations: clearAnnotations,
    setSharedHighlights: setSharedHighlights,
    clearSharedHighlights: clearSharedHighlights,
    openSharedHighlight: openSharedHighlight,
    requestToc: requestToc,
    display: display,
    seek: seek,
    beginSelectionAt: beginSelectionAt,
    extendSelectionTo: extendSelectionTo,
    beginEdgeDrag: beginEdgeDrag,
    endSelectionDrag: endSelectionDrag,
    clearSelection: clearSelection,
    copyText: copyText,
    shareText: shareText,
    search: search,
    exportQuoteCard: exportQuoteCard,
    shareQuoteCard: shareQuoteCard,
    copyQuoteCardImage: copyQuoteCardImage,
    destroy: destroy,
  };
})();
