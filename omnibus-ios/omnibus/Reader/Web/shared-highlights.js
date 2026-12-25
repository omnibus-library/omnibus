// Other readers' highlights on the EPUB page: which passages to mark, the dotted
// line under each, and what a tap on one lists.
//
// One file, two copies, kept identical by a test: frontend-js/src/vendor/reader/ for
// the web reader and omnibus-ios/omnibus/Reader/Web/ for the iOS app. The two reader
// glues differ, so everything they would have to agree on lives here, and each only
// says when to draw and when a tap happened.
//
// Marks have an SVG layer of their own over each rendered section. They are not epub.js
// annotations: epub.js keys those by range and type alone, so a mark on exactly the
// reader's own highlighted range would replace it.
(function () {
  "use strict";

  // Two highlights are one passage when each end is at most this many words apart...
  var PASSAGE_END_WORDS = 3;
  // ...and they share at least this much of the longer one.
  var PASSAGE_SHARED_PART = 0.5;

  // The line sits this far below the text's box, clear of the solid line the iOS reader
  // draws at the box's foot under a highlight with a note.
  var DOTS_BELOW = 2;
  var DOT_SIZE = 2;
  var DOT_STEP = 5;
  var DOTS_OPACITY = 0.72;
  var TINT_OPACITY = 0.2;

  // How far a tap may land from a marked word: a finger aims low.
  var SLOP_X = 4;
  var SLOP_Y = 6;

  var SVG = "http://www.w3.org/2000/svg";
  var WORD_CHARACTER = /[\p{L}\p{N}]/u;
  // Soft hyphens and zero-width characters, which a stored passage may or may not hold.
  var INVISIBLE = /[\s\u00ad\u200b-\u200d\u2060\ufeff]+/g;

  // Text.

  function display(el) {
    var win = el.ownerDocument.defaultView;
    return win ? win.getComputedStyle(el).display : "";
  }

  // The nearest element around `node` that sets its own lines.
  function blockOf(node, known) {
    var el = node.parentNode;
    while (el && el.nodeType === 1) {
      if (!known.has(el)) known.set(el, !/^(inline|contents)/.test(display(el)));
      if (known.get(el)) return el;
      el = el.parentNode;
    }
    return null;
  }

  // Each text node a range covers, with the slice inside the range and the boxes that
  // slice paints: none for text the page hides.
  function pieces(range) {
    var start = range.startContainer;
    var doc = start.ownerDocument;
    var walker = doc.createTreeWalker(range.commonAncestorContainer, 4 /* SHOW_TEXT */);
    // From the range's own start: a chapter holds thousands of text nodes, and this
    // runs for every highlight in it.
    walker.currentNode = start;
    var node = start.nodeType === 3 ? start : walker.nextNode();
    var out = [];
    var part = doc.createRange();
    for (; node && range.comparePoint(node, 0) <= 0; node = walker.nextNode()) {
      // An element start container puts text ahead of the range in the walk.
      if (node !== start && range.comparePoint(node, node.data.length) < 0) continue;
      var from = node === start ? range.startOffset : 0;
      var to = node === range.endContainer ? range.endOffset : node.data.length;
      if (from >= to) continue;
      part.setStart(node, from);
      part.setEnd(node, to);
      out.push({ node: node, from: from, to: to, boxes: painted(part.getClientRects()) });
    }
    return out;
  }

  function painted(list) {
    return Array.prototype.filter.call(list, function (r) {
      return r.width > 0 && r.height > 0;
    });
  }

  // The words the page shows in a range, with where each piece of the text starts. A new
  // block parts the words either side of it, as it does on the page.
  function shownText(range) {
    var known = new Map();
    var text = "";
    var starts = [];
    var last = null;
    pieces(range).forEach(function (piece) {
      if (!piece.boxes.length) {
        text += " ";
        return;
      }
      var block = blockOf(piece.node, known);
      if (last && block !== last) text += " ";
      last = block;
      starts.push({ node: piece.node, from: piece.from, to: piece.to, at: text.length });
      text += piece.node.data.slice(piece.from, piece.to);
    });
    return { text: text, starts: starts };
  }

  function tidy(text) {
    return text.replace(/\s+/g, " ").trim();
  }

  // What two spellings of one passage have in common, however each was copied: by the
  // browser (line breaks between blocks, `text-transform` applied), by the iOS reader or
  // by an e-reader.
  function bare(text) {
    return text.normalize("NFKC").replace(INVISIBLE, "").toLowerCase();
  }

  // Another file of the book can hold other words at the same place. Text the page hides
  // counts either way, since older highlights stored it.
  function holds(range, text) {
    if (!text) return false;
    var wanted = bare(text);
    return bare(shownText(range).text) === wanted || bare(range.toString()) === wanted;
  }

  // The words of `text` as [start, end) offsets.
  function wordsIn(text) {
    var words = [];
    if (typeof Intl !== "undefined" && Intl.Segmenter) {
      var segments = new Intl.Segmenter(undefined, { granularity: "word" }).segment(text);
      Array.from(segments).forEach(function (s) {
        if (s.isWordLike) words.push([s.index, s.index + s.segment.length]);
      });
      return words;
    }
    var each = /[\p{L}\p{N}]+(?:['\u2019][\p{L}\p{N}]+)*/gu;
    for (var m = each.exec(text); m; m = each.exec(text)) {
      words.push([m.index, m.index + m[0].length]);
    }
    return words;
  }

  // Ranges.

  // Whether `a`'s start (or end) comes before `b`'s, for two ranges of one document.
  function startsBefore(a, b) {
    return a.compareBoundaryPoints(0 /* START_TO_START */, b) < 0;
  }

  function endsBefore(a, b) {
    return a.compareBoundaryPoints(2 /* END_TO_END */, b) < 0;
  }

  // A range from `first`'s start to `last`'s end.
  function spanning(first, last) {
    var range = first.cloneRange();
    range.setEnd(last.endContainer, last.endOffset);
    return range;
  }

  // A range drawn in to the text it shows. A highlight can end at the next paragraph's
  // first letter, or start at the last one's end, and show none of that paragraph.
  function drawnIn(range) {
    var shown = pieces(range).filter(function (piece) {
      return piece.boxes.length;
    });
    if (!shown.length) return range;
    var last = shown[shown.length - 1];
    var within = range.cloneRange();
    within.setStart(shown[0].node, shown[0].from);
    within.setEnd(last.node, last.to);
    return within;
  }

  // Whether `b`, which starts no earlier than `a`, carries on its line: they overlap, or
  // no word and no paragraph break lies between them. Both ranges are drawn in.
  function touches(a, b) {
    // END_TO_START compares b's start with a's end.
    if (b.compareBoundaryPoints(3 /* END_TO_START */, a) <= 0) return true;
    var known = new Map();
    if (blockOf(a.endContainer, known) !== blockOf(b.startContainer, known)) return false;
    var gap = a.cloneRange();
    gap.collapse(false);
    gap.setEnd(b.startContainer, b.startOffset);
    return !WORD_CHARACTER.test(shownText(gap).text);
  }

  // The unbroken lines a section's highlights draw as: each `{ marks, range }`.
  function joined(marks) {
    var lines = [];
    marks
      .slice()
      .sort(function (a, b) {
        if (startsBefore(a.range, b.range)) return -1;
        return startsBefore(b.range, a.range) ? 1 : 0;
      })
      .forEach(function (mark) {
        var line = lines[lines.length - 1];
        if (!line || !touches(line.range, mark.range)) {
          lines.push({ marks: [mark], range: mark.range.cloneRange() });
          return;
        }
        line.marks.push(mark);
        if (endsBefore(line.range, mark.range)) line.range = spanning(line.range, mark.range);
      });
    return lines;
  }

  // One box per row of text in a range, in the section's own coordinates. Pieces of one
  // row merge, so inline markup leaves no seam; the widest piece sets the row's foot, so
  // a drop cap or a superscript doesn't move the line.
  function rowsOf(range) {
    var rows = [];
    pieces(range).forEach(function (piece) {
      piece.boxes.forEach(function (box) {
        var row = rows[rows.length - 1];
        var shared = row ? Math.min(row.bottom, box.bottom) - Math.max(row.top, box.top) : 0;
        var near = row && Math.abs(box.left - row.right) < 4 * box.height;
        if (row && near && shared > 0.5 * Math.min(row.bottom - row.top, box.height)) {
          row.left = Math.min(row.left, box.left);
          row.right = Math.max(row.right, box.right);
          if (box.width > row.widest) {
            row.widest = box.width;
            row.top = box.top;
            row.bottom = box.bottom;
          }
        } else {
          rows.push({
            left: box.left,
            right: box.right,
            top: box.top,
            bottom: box.bottom,
            widest: box.width,
          });
        }
      });
    });
    return rows;
  }

  // Passages.

  // Offset in a line's text of a place inside the line.
  function offsetIn(starts, length, container, offset, atEnd) {
    var point = container.ownerDocument.createRange();
    point.setStart(container, offset);
    var found = atEnd ? 0 : length;
    for (var i = 0; i < starts.length; i++) {
      var s = starts[i];
      if (s.node === container) {
        return s.at + Math.min(Math.max(offset, s.from), s.to) - s.from;
      }
      // Not in a text node: the nearest text inside the highlight.
      var after = point.comparePoint(s.node, 0) >= 0;
      if (!atEnd && after) return s.at;
      if (atEnd && !after) found = s.at + s.to - s.from;
    }
    return found;
  }

  // The notes on a line grouped by passage: `{ range, marks }`, oldest passage first.
  // Each is compared with the oldest highlight in a passage, so a chain of near misses
  // can't drift into one.
  function passagesOf(line) {
    var shown = shownText(line.range);
    var words = wordsIn(shown.text);
    var wordSpan = function (range) {
      var from = offsetIn(shown.starts, shown.text.length, range.startContainer, range.startOffset, false);
      var to = offsetIn(shown.starts, shown.text.length, range.endContainer, range.endOffset, true);
      var first = 0;
      while (first < words.length && words[first][1] <= from) first++;
      var last = first;
      while (last < words.length && words[last][0] < to) last++;
      return [first, last];
    };
    var same = function (a, b) {
      var shared = Math.min(a[1], b[1]) - Math.max(a[0], b[0]);
      var longer = Math.max(a[1] - a[0], b[1] - b[0]);
      return (
        Math.abs(a[0] - b[0]) <= PASSAGE_END_WORDS &&
        Math.abs(a[1] - b[1]) <= PASSAGE_END_WORDS &&
        shared >= PASSAGE_SHARED_PART * longer
      );
    };
    var passages = [];
    line.marks
      .filter(function (mark) {
        return mark.item.hasNote;
      })
      .sort(oldestFirst)
      .forEach(function (mark) {
        var span = wordSpan(mark.range);
        var passage = passages.find(function (p) {
          return same(p.span, span);
        });
        if (!passage) {
          passages.push({ span: span, marks: [mark], range: mark.range.cloneRange() });
          return;
        }
        passage.marks.push(mark);
        var first = startsBefore(mark.range, passage.range) ? mark.range : passage.range;
        var last = endsBefore(passage.range, mark.range) ? mark.range : passage.range;
        passage.range = spanning(first, last);
      });
    return passages;
  }

  function oldestFirst(a, b) {
    return a.item.createdAt - b.item.createdAt || a.item.id - b.item.id;
  }

  function newestIds(marks) {
    return marks
      .slice()
      .sort(oldestFirst)
      .reverse()
      .map(function (mark) {
        return mark.item.id;
      });
  }

  // The layer.

  function shape(name, attributes) {
    var el = document.createElementNS(SVG, name);
    Object.keys(attributes).forEach(function (key) {
      el.setAttribute(key, attributes[key]);
    });
    return el;
  }

  // Keeps `rendition()`'s marks. Everything is a no-op while it answers null.
  function create(rendition) {
    var items = [];
    var ink = "currentColor";
    // The id of a highlight on the line whose list is open.
    var openId = null;
    // Per rendered section: its lines, its layer and the document they belong to.
    var sections = new WeakMap();

    function views() {
      var r = rendition();
      var held = r && r.manager && r.manager.views;
      return held && typeof held.all === "function" ? held.all() : [];
    }

    // Whether a CFI is in a view's spine document, by its spine step alone: a book can
    // hold hundreds of highlights, and parsing each is what costs.
    function inSection(view, cfi) {
      var step = /^epubcfi\(\/\d+\/(\d+)/.exec(cfi || "");
      return !!step && Number(step[1]) === 2 * (view.index + 1);
    }

    // The highlights in a section whose words are the ones on its page.
    function marksIn(view) {
      return items.reduce(function (found, item) {
        if (!inSection(view, item.cfi)) return found;
        try {
          var range = view.contents.range(item.cfi);
          if (range && !range.collapsed && holds(range, item.text)) {
            found.push({ item: item, range: drawnIn(range) });
          }
        } catch (e) {
          /* a place this file doesn't have */
        }
        return found;
      }, []);
    }

    function section(view) {
      var doc = view.contents && view.contents.document;
      if (!doc || !view.element) return null;
      var held = sections.get(view);
      if (held && held.doc === doc) {
        if (held.items !== items) {
          held.items = items;
          held.lines = joined(marksIn(view));
        }
        return held;
      }
      held = { doc: doc, items: items, lines: joined(marksIn(view)), layer: null };
      sections.set(view, held);
      // A late image or webfont moves the text after the first draw.
      if (typeof view.on === "function") view.on("resized", render);
      if (doc.fonts && doc.fonts.ready) doc.fonts.ready.then(render, function () {});
      return held;
    }

    function draw(view, held) {
      if (held.layer && held.layer.parentNode !== view.element) held.layer = null;
      if (!held.lines.length) {
        if (held.layer) held.layer.remove();
        held.layer = null;
        return;
      }
      if (!held.layer) {
        held.layer = shape("svg", { class: "omn-shared", "pointer-events": "none", "aria-hidden": "true" });
        view.element.appendChild(held.layer);
      }
      var layer = held.layer;
      var frame = view.iframe.getBoundingClientRect();
      var around = view.element.getBoundingClientRect();
      layer.style.cssText =
        "position:absolute;overflow:visible;max-width:none;top:" + (frame.top - around.top) +
        "px;left:" + (frame.left - around.left) +
        "px;width:" + view.iframe.scrollWidth + "px;height:" + view.iframe.scrollHeight + "px;";
      layer.style.color = ink;
      layer.replaceChildren.apply(layer, held.lines.map(drawLine));
    }

    function drawLine(line) {
      var open = line.marks.some(function (mark) {
        return mark.item.id === openId;
      });
      var group = shape("g", { class: open ? "omn-shared-line is-open" : "omn-shared-line" });
      line.rows = rowsOf(line.range);
      line.rows.forEach(function (row) {
        if (open) {
          group.appendChild(shape("rect", {
            x: row.left,
            y: row.top,
            width: row.right - row.left,
            height: row.bottom - row.top,
            fill: "currentColor",
            "fill-opacity": TINT_OPACITY,
          }));
        }
        var y = row.bottom + DOTS_BELOW;
        group.appendChild(shape("line", {
          x1: row.left + DOT_SIZE / 2,
          x2: row.right - DOT_SIZE / 2,
          y1: y,
          y2: y,
          stroke: "currentColor",
          "stroke-opacity": DOTS_OPACITY,
          "stroke-width": DOT_SIZE,
          "stroke-linecap": "round",
          "stroke-dasharray": "0 " + DOT_STEP,
        }));
      });
      return group;
    }

    // Measures and draws again: after a section renders, and after anything that moves
    // its text.
    function render() {
      views().forEach(function (view) {
        try {
          var held = section(view);
          if (held) draw(view, held);
        } catch (e) {
          /* a section mid-teardown */
        }
      });
    }

    // Replaces the highlights: `{ id, cfi, createdAt, text, hasNote }` each.
    function set(next) {
      items = Array.isArray(next) ? next.slice() : [];
      render();
    }

    // The page's text colour, which the marks take.
    function setInk(color) {
      ink = color || "currentColor";
      views().forEach(function (view) {
        var held = sections.get(view);
        if (held && held.layer) held.layer.style.color = ink;
      });
    }

    // Tints the line holding highlight `id`, whose list is open; null tints none.
    function open(id) {
      if (openId === id) return;
      openId = id === undefined ? null : id;
      render();
    }

    // How far a point is outside a row, or null past the slop.
    function missing(row, x, y) {
      var dx = Math.max(row.left - x, x - row.right, 0);
      var dy = Math.max(row.top - y, y - row.bottom, 0);
      return dx <= SLOP_X && dy <= SLOP_Y ? dx + dy : null;
    }

    // The marked line at a point of the window, or null off every line:
    // `ids` of all its highlights, newest first; `passages` in the order to list them,
    // the tapped ones first, each with its words and the ids of its notes, newest first;
    // and `rects`, the rows of it on the page, in window coordinates.
    function at(x, y) {
      var best = null;
      views().forEach(function (view) {
        var held = sections.get(view);
        if (!held || !view.iframe) return;
        var frame = view.iframe.getBoundingClientRect();
        held.lines.forEach(function (line) {
          (line.rows || []).forEach(function (row) {
            var off = missing(row, x - frame.left, y - frame.top);
            if (off !== null && (!best || off < best.off)) {
              best = { off: off, line: line, row: row, frame: frame };
            }
          });
        });
      });
      if (!best) return null;
      // The nearest point inside the row tapped, so slop never picks a neighbour.
      var px = Math.min(Math.max(x - best.frame.left, best.row.left + 1), best.row.right - 1);
      var py = (best.row.top + best.row.bottom) / 2;
      var passages = passagesOf(best.line)
        .map(function (passage) {
          var tapped = rowsOf(passage.range).some(function (row) {
            return px >= row.left && px <= row.right && py >= row.top && py <= row.bottom;
          });
          return { passage: passage, tapped: tapped };
        })
        .sort(function (a, b) {
          if (a.tapped !== b.tapped) return a.tapped ? -1 : 1;
          if (startsBefore(a.passage.range, b.passage.range)) return -1;
          return startsBefore(b.passage.range, a.passage.range) ? 1 : 0;
        })
        .map(function (entry) {
          return {
            text: tidy(shownText(entry.passage.range).text),
            ids: newestIds(entry.passage.marks),
          };
        });
      return {
        ids: newestIds(best.line.marks),
        passages: passages,
        rects: onPage(best.line.rows, best.frame),
      };
    }

    // The first of `cfis` whose words are at a point of the window, or null.
    function under(cfis, x, y) {
      var found = null;
      views().forEach(function (view) {
        if (found || !view.contents || !view.iframe) return;
        var frame = view.iframe.getBoundingClientRect();
        found = cfis.find(function (cfi) {
          if (!inSection(view, cfi)) return false;
          try {
            return rowsOf(view.contents.range(cfi)).some(function (row) {
              return missing(row, x - frame.left, y - frame.top) !== null;
            });
          } catch (e) {
            return false;
          }
        }) || null;
      });
      return found;
    }

    // Rows in window coordinates, without those on pages not showing.
    function onPage(rows, frame) {
      var r = rendition();
      var box = r.manager.container.getBoundingClientRect();
      return rows
        .map(function (row) {
          return {
            x: row.left + frame.left,
            y: row.top + frame.top,
            width: row.right - row.left,
            height: row.bottom - row.top,
          };
        })
        .filter(function (rect) {
          var middle = rect.x + rect.width / 2;
          return middle >= box.left && middle <= box.right;
        });
    }

    function isOpen() {
      return openId !== null;
    }

    return {
      set: set,
      render: render,
      setInk: setInk,
      open: open,
      isOpen: isOpen,
      at: at,
      under: under,
    };
  }

  window.OmnibusSharedHighlights = { create: create };
})();
