/* Omnibus docs: what the stamped markup can't do on its own.
 *
 * - The contents bar becomes a drawer below 1000px, opened by the header's
 *   Contents button (without JS it sits above the article instead).
 * - The filter box narrows the contents bar to the pages whose titles match.
 * - "On this page" lists the article's h2 and h3 headings and marks the one
 *   being read; each heading also gets a # link to itself.
 * - Code blocks get a Copy button.
 *
 * Every page reads the same without this file.
 */
(function () {
  'use strict';

  var root = document.documentElement;
  var side = document.getElementById('side');
  var btn = document.querySelector('.menu-btn');
  var article = document.querySelector('.prose');

  // ── drawer ───────────────────────────────────────────────────
  if (side && btn) {
    var scrim = document.createElement('div');
    scrim.className = 'scrim';
    side.parentNode.insertBefore(scrim, side.nextSibling);
    var narrow = window.matchMedia('(max-width: 999.98px)');

    var setOpen = function (open, returnFocus) {
      side.classList.toggle('open', open);
      scrim.classList.toggle('open', open);
      root.classList.toggle('nav-open', open);
      btn.setAttribute('aria-expanded', String(open));
      if (open) {
        var current = side.querySelector('[aria-current="page"]') || side.querySelector('a');
        if (current) current.focus({ preventScroll: true });
        if (current) current.scrollIntoView({ block: 'center' });
      } else if (returnFocus) {
        btn.focus();
      }
    };

    btn.addEventListener('click', function () {
      setOpen(!side.classList.contains('open'), false);
    });
    scrim.addEventListener('click', function () { setOpen(false, true); });
    document.addEventListener('keydown', function (e) {
      if (e.key === 'Escape' && side.classList.contains('open')) setOpen(false, true);
    });
    side.addEventListener('click', function (e) {
      if (e.target.closest('a') && narrow.matches) setOpen(false, false);
    });
    var reset = function () { if (!narrow.matches) setOpen(false, false); };
    if (narrow.addEventListener) narrow.addEventListener('change', reset);
  }

  // keep the current page visible in a long contents bar on wide screens
  if (side && window.matchMedia('(min-width: 1000px)').matches) {
    var here = side.querySelector('[aria-current="page"]');
    if (here) {
      var top = here.offsetTop - side.clientHeight / 2;
      if (top > 0) side.scrollTop = top;
    }
  }

  // ── filter ───────────────────────────────────────────────────
  var filter = side && side.querySelector('.side-filter');
  if (filter) {
    var groups = Array.prototype.slice.call(side.querySelectorAll('.side-group'));
    var empty = document.createElement('p');
    empty.className = 'side-empty';
    empty.textContent = 'No pages match.';
    empty.hidden = true;
    filter.parentNode.insertBefore(empty, filter.nextSibling);

    filter.addEventListener('input', function () {
      var q = filter.value.trim().toLowerCase();
      var any = false;
      groups.forEach(function (g) {
        var groupHit = g.querySelector('.side-h').textContent.toLowerCase().indexOf(q) !== -1;
        var shown = 0;
        g.querySelectorAll('li').forEach(function (li) {
          var hit = !q || groupHit || li.textContent.toLowerCase().indexOf(q) !== -1;
          li.hidden = !hit;
          if (hit) shown++;
        });
        g.hidden = shown === 0;
        if (shown) any = true;
      });
      empty.hidden = any;
    });
    filter.addEventListener('keydown', function (e) {
      if (e.key !== 'Enter') return;
      var first = side.querySelector('.side-group:not([hidden]) li:not([hidden]) a');
      if (first) window.location.href = first.href;
    });
  }

  if (!article) return;

  // ── heading links and "On this page" ─────────────────────────
  var heads = Array.prototype.slice.call(article.querySelectorAll('h2[id], h3[id]'));
  var texts = heads.map(function (h) { return h.textContent.trim(); });
  heads.forEach(function (h, i) {
    var a = document.createElement('a');
    a.className = 'anchor';
    a.href = '#' + h.id;
    a.textContent = '#';
    a.setAttribute('aria-label', 'Link to “' + texts[i] + '”');
    h.appendChild(a);
  });

  var h2s = heads.filter(function (h) { return h.tagName === 'H2'; });
  var layout = document.querySelector('.docs');
  // a tabbed page (a spec change) navigates with its tabs, and its hidden panels' headings are not on this page yet
  if (h2s.length >= 2 && layout && !article.querySelector('.panel')) {
    var toc = document.createElement('nav');
    toc.className = 'toc';
    toc.setAttribute('aria-label', 'On this page');
    var title = document.createElement('p');
    title.className = 'toc-h';
    title.textContent = 'On this page';
    var list = document.createElement('ul');
    var links = heads.map(function (h, i) {
      var li = document.createElement('li');
      if (h.tagName === 'H3') li.className = 'sub';
      var a = document.createElement('a');
      a.href = '#' + h.id;
      a.textContent = texts[i];
      li.appendChild(a);
      list.appendChild(li);
      return a;
    });
    toc.appendChild(title);
    toc.appendChild(list);
    layout.appendChild(toc);
    layout.classList.add('has-toc');

    if (window.IntersectionObserver) {
      var visible = new Set();
      var mark = function () {
        var pick = -1;
        heads.forEach(function (h, i) { if (visible.has(h)) pick = pick === -1 ? i : pick; });
        if (pick === -1) {
          // between headings: the last one scrolled past
          heads.forEach(function (h, i) { if (h.getBoundingClientRect().top < 120) pick = i; });
        }
        links.forEach(function (a, i) { a.classList.toggle('on', i === pick); });
      };
      var io = new IntersectionObserver(function (entries) {
        entries.forEach(function (e) {
          if (e.isIntersecting) visible.add(e.target); else visible.delete(e.target);
        });
        mark();
      }, { rootMargin: '-64px 0px -55% 0px' });
      heads.forEach(function (h) { io.observe(h); });
    }
  }

  // ── copy buttons ─────────────────────────────────────────────
  if (navigator.clipboard) {
    article.querySelectorAll('pre').forEach(function (pre) {
      var b = document.createElement('button');
      b.type = 'button';
      b.className = 'copy';
      b.textContent = 'Copy';
      b.addEventListener('click', function () {
        var code = pre.querySelector('code') || pre;
        navigator.clipboard.writeText(code.textContent.replace(/\n$/, '')).then(function () {
          b.textContent = 'Copied';
          setTimeout(function () { b.textContent = 'Copy'; }, 1600);
        }, function () {
          b.textContent = 'Press ⌘C';
        });
      });
      pre.appendChild(b);
    });
  }
})();
