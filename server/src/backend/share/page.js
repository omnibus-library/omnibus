// The public review page's only script. The page reads without it; this adds the
// spoiler reveal, the viewer's own date, dismissing the note about hosting
// Omnibus, and the touches that answer the reader:
// the book leaning toward the pointer and hopping when tapped, the ribbon's swing,
// the stoat ducking behind the sheet.
(function () {
  var still = matchMedia("(prefers-reduced-motion: reduce)");

  document.querySelectorAll(".spoiler").forEach(function (spoiler) {
    function reveal() {
      spoiler.classList.add("revealed");
      spoiler.setAttribute("aria-expanded", "true");
      spoiler.removeAttribute("aria-label");
      var text = spoiler.querySelector(".spoiler-text");
      if (text) text.removeAttribute("aria-hidden");
    }
    spoiler.addEventListener("click", reveal);
    spoiler.addEventListener("keydown", function (event) {
      if (event.key === "Enter" || event.key === " ") {
        event.preventDefault();
        reveal();
      }
    });
  });

  document.querySelectorAll("time[datetime]").forEach(function (time) {
    var date = new Date(time.getAttribute("datetime"));
    if (!isNaN(date)) {
      time.textContent = date.toLocaleDateString(undefined, {
        day: "numeric",
        month: "long",
        year: "numeric",
      });
    }
  });

  // The note about hosting Omnibus stays away for a visitor who dismissed it.
  var host = document.querySelector(".host");
  if (host) {
    var DISMISSED = "omn.hostNoteDismissed";
    // Storage can be blocked; the note then comes back on the next visit.
    function stored() {
      try {
        return localStorage.getItem(DISMISSED) === "1";
      } catch (error) {
        return false;
      }
    }
    var dismiss = host.querySelector(".host-dismiss");
    if (stored()) {
      host.hidden = true;
    } else if (dismiss) {
      dismiss.hidden = false;
      dismiss.addEventListener("click", function () {
        host.hidden = true;
        try {
          localStorage.setItem(DISMISSED, "1");
        } catch (error) {}
      });
    }
  }

  // Restarts a class-driven animation: off, a forced reflow, on again.
  function replay(element, name) {
    element.classList.remove(name);
    void element.offsetWidth;
    element.classList.add(name);
  }

  var stage = document.querySelector(".stage");
  var book = document.querySelector(".book");
  if (stage && book) {
    var cover = book.querySelector("img.cover");
    // A cover whose sides are within four percent of each other is a square one (an audiobook's).
    function shape() {
      var w = cover.naturalWidth;
      var h = cover.naturalHeight;
      if (w > 0 && h > 0 && Math.abs(w - h) / Math.max(w, h) <= 0.04) {
        book.dataset.shape = "square";
      }
    }
    if (cover) {
      if (cover.complete) shape();
      else cover.addEventListener("load", shape);
    }

    var fine = matchMedia("(hover: hover) and (pointer: fine)");
    function clamp(value) {
      return Math.max(-1, Math.min(1, value));
    }
    stage.addEventListener("pointermove", function (event) {
      if (still.matches || !fine.matches) return;
      var rect = book.getBoundingClientRect();
      var across = clamp(
        (event.clientX - (rect.left + rect.width / 2)) / (rect.width * 1.6),
      );
      var down = clamp(
        (event.clientY - (rect.top + rect.height / 2)) / (rect.height * 1.2),
      );
      book.style.setProperty("--ry", (across * 8).toFixed(2) + "deg");
      book.style.setProperty("--rx", (0 - down * 6).toFixed(2) + "deg");
    });
    stage.addEventListener("pointerleave", function () {
      book.style.removeProperty("--ry");
      book.style.removeProperty("--rx");
    });

    function celebrate() {
      if (book.querySelector(".burst")) replay(book, "is-celebrating");
    }
    book.addEventListener("click", function () {
      if (still.matches) return;
      replay(book, "is-hopping");
      celebrate();
    });
    // Once the book has settled and the stars have landed.
    if (!still.matches) setTimeout(celebrate, 950);
  }

  // The ribbon swings and the stoat ducks when touched.
  [
    [".bookmark", "is-swinging"],
    [".perch", "is-peeking"],
  ].forEach(function (pair) {
    var element = document.querySelector(pair[0]);
    if (!element) return;
    function play() {
      if (!still.matches) replay(element, pair[1]);
    }
    element.addEventListener("pointerenter", play);
    element.addEventListener("click", play);
  });
})();
