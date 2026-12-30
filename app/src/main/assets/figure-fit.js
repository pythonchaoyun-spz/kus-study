/*
 * figure-fit.js: keeps figure + caption units inside paginated CSS columns.
 * fitFigures(doc, pageW, pageH, opts?) -> [{unit, action, step, before, after}]
 * Call after images and fonts have loaded, and again after every layout pass.
 *
 * Layouts: horizontal-tb columns (left to right), and vertical-rl with either
 *   pageAxis 'x': pages side by side, right to left (no CSS columns), or
 *   pageAxis 'y': native CSS multicol, which stacks columns top to bottom.
 * "Block" below means the direction lines advance: down, or leftward in vertical-rl.
 */
(function (global) {
  'use strict';

  var DEFAULTS = {
    maxBlank: 0.25,   // tolerated blank at a page bottom (fraction of pageH)
    minImage: 0.15,   // smallest image height before spilling (fraction of pageH)
    longCaption: 1500,
    tolerance: 2      // px
  };
  var CAPTION_RE = /(^|[\s_-])(caption|figcaption|legend|fig-?cap|img-?cap|credit)/i;
  var WRAPPER_RE = /(^|[\s_-])(figure|fig|illus|illustration|image|img|photo|plate)/i;

  function arr(list) { return Array.prototype.slice.call(list); }
  function cs(el) { return el.ownerDocument.defaultView.getComputedStyle(el); }
  function tag(el) { return el.localName.toLowerCase(); }
  function textOf(el) { return (el.textContent || '').replace(/\s+/g, ' ').trim(); }

  function isCaption(el) {
    if (tag(el) === 'figcaption') return true;
    var marks = [el.getAttribute('class'), el.getAttribute('epub:type'), el.getAttribute('role')].join(' ');
    return CAPTION_RE.test(marks);
  }

  // An element that is the image itself, or only wraps it (p > a > img).
  function isHolder(el, img) {
    return el === img || (el.contains(img) && textOf(el) === '' && el.querySelectorAll('img').length === 1);
  }

  function findUnits(doc) {
    var units = [];
    arr(doc.querySelectorAll('img')).forEach(function (img) {
      var node = img, parent = img.parentElement;
      while (parent && parent !== doc.body && isHolder(parent, img)) {
        if (tag(parent) === 'figure') break;
        node = parent;
        parent = node.parentElement;
      }
      if (!parent) return;

      // figure or wrapper element that owns both image and caption
      var box = tag(node) === 'figure' ? node : parent;
      if (box !== doc.body && box.querySelectorAll('img').length === 1) {
        var kids = arr(box.children).filter(function (k) { return !k.contains(img) && textOf(k); });
        var marked = kids.filter(isCaption);
        var looksLikeBox = tag(box) === 'figure' ||
          WRAPPER_RE.test(box.getAttribute('class') || '');
        var onlyCaption = marked.length && marked.length === kids.length;
        if (looksLikeBox || onlyCaption) {
          var caps = looksLikeBox ? kids : marked;
          if (caps.length) {
            units.push({ box: box, img: img, captions: caps });
            return;
          }
        }
      }

      // bare image followed by marked caption sibling(s)
      var siblings = [], next = node.nextElementSibling;
      while (next && isCaption(next)) {
        siblings.push(next);
        next = next.nextElementSibling;
      }
      if (siblings.length) units.push({ box: null, holder: node, img: img, captions: siblings });
    });
    return units;
  }

  function geometry(doc, pageW, pageH, opts) {
    var root = doc.documentElement;
    var rs = cs(root);
    var hasColumns = function (st) { return st.columnWidth !== 'auto' || st.columnCount !== 'auto'; };
    var container = hasColumns(rs) ? root : doc.body;
    var s = cs(container);
    var r = container.getBoundingClientRect();
    var vertical = s.writingMode === 'vertical-rl';
    var axis = !vertical ? 'x' : (opts.pageAxis || (hasColumns(s) ? 'y' : 'x'));
    var gap = parseFloat(s.columnGap);
    // 'normal' is 1em between real columns, nothing between sliced pages
    if (isNaN(gap)) gap = vertical && axis === 'x' ? 0 : parseFloat(s.fontSize) || 16;
    function px(p) { return parseFloat(s[p]) || 0; }
    var g = {
      w: pageW, h: pageH, vertical: vertical, axis: axis,
      block: vertical ? pageW : pageH,
      gap: opts.columnGap != null ? opts.columnGap : gap,
      top: opts.pageTop != null ? opts.pageTop : r.top + px('paddingTop') + px('borderTopWidth'),
      left: opts.pageLeft != null ? opts.pageLeft : r.left + px('paddingLeft') + px('borderLeftWidth'),
      right: opts.pageRight != null ? opts.pageRight : r.right - px('paddingRight') - px('borderRightWidth'),
      container: container
    };
    g.column = function (rect) {
      var cx = rect.left + rect.width / 2, cy = rect.top + rect.height / 2;
      if (!vertical) return Math.floor((cx - g.left + g.gap / 2) / (g.w + g.gap));
      if (axis === 'x') return Math.floor((g.right - cx + g.gap / 2) / (g.w + g.gap));
      return Math.floor((cy - g.top + g.gap / 2) / (g.h + g.gap));
    };
    // Page-relative box: s..e along the block axis, a..b along the line.
    g.logical = function (rect) {
      var k = g.column(rect);
      if (!vertical) {
        var x = g.left + k * (g.w + g.gap);
        return { s: rect.top - g.top, e: rect.bottom - g.top, a: rect.left - x, b: rect.right - x, inline: g.w };
      }
      var right = g.right - (axis === 'x' ? k * (g.w + g.gap) : 0);
      var top = g.top + (axis === 'y' ? k * (g.h + g.gap) : 0);
      return { s: right - rect.right, e: right - rect.left, a: rect.top - top, b: rect.bottom - top, inline: g.h };
    };
    return g;
  }

  function textRects(el) {
    var doc = el.ownerDocument, out = [];
    var walker = doc.createTreeWalker(el, 4 /* SHOW_TEXT */);
    var node;
    while ((node = walker.nextNode())) {
      if (!node.nodeValue.trim()) continue;
      var range = doc.createRange();
      range.selectNodeContents(node);
      var rects = arr(range.getClientRects()).filter(function (r) { return r.width > 0.5 && r.height > 0.5; });
      if (!rects.length) out.push({ hidden: true });
      else rects.forEach(function (r) { out.push({ rect: r, parent: node.parentElement }); });
    }
    return out;
  }

  function outsidePage(rect, g, tol) {
    var l = g.logical(rect);
    return l.s < -tol || l.e > g.block + tol || l.a < -tol || l.b > l.inline + tol;
  }

  function clipped(rect, el, g, tol) {
    for (; el && el !== g.container && el !== el.ownerDocument.body; el = el.parentElement) {
      var s = cs(el);
      if (s.overflowX === 'visible' && s.overflowY === 'visible') continue;
      var b = el.getBoundingClientRect();
      if (rect.top < b.top - tol || rect.bottom > b.bottom + tol ||
          rect.left < b.left - tol || rect.right > b.right + tol) return true;
    }
    return false;
  }

  function contentSize(img) {
    var s = cs(img), r = img.getBoundingClientRect();
    function n(p) { return parseFloat(s[p]) || 0; }
    return {
      w: r.width - n('paddingLeft') - n('paddingRight') - n('borderLeftWidth') - n('borderRightWidth'),
      h: r.height - n('paddingTop') - n('paddingBottom') - n('borderTopWidth') - n('borderBottomWidth'),
      fit: s.objectFit
    };
  }

  // Last visible content before `el`: {column, end} or null.
  function previousEnd(el, g) {
    var doc = el.ownerDocument;
    var walker = doc.createTreeWalker(doc.body, 5 /* SHOW_ELEMENT | SHOW_TEXT */);
    var node, best = null;
    function take(r) {
      if (r.width < 0.5 || r.height < 0.5) return;
      var c = g.column(r);
      var end = g.logical(r).e;
      if (!best || c > best.column || (c === best.column && end > best.end)) {
        best = { column: c, end: end };
      }
    }
    while ((node = walker.nextNode())) {
      if (node === el || (el.compareDocumentPosition(node) & 4 /* FOLLOWING */)) break;
      if (node.nodeType === 3) {
        if (!node.nodeValue.trim()) continue;
        var range = doc.createRange();
        range.selectNodeContents(node);
        arr(range.getClientRects()).forEach(take);
      } else if (tag(node) === 'img') {
        arr(node.getClientRects()).forEach(take);
      }
    }
    return best;
  }

  function authorBreak(el) {
    for (; el && el !== el.ownerDocument.body; el = el.parentElement) {
      if (/column|page|left|right|always/.test(cs(el).breakBefore)) return true;
      if (el.previousElementSibling) break;
    }
    return false;
  }

  function inspect(u, g, opts, ignoreAuthorBreak) {
    var tol = opts.tolerance, failures = [];
    function fail(f) { if (failures.indexOf(f) < 0) failures.push(f); }
    var img = u.img, ir = img.getBoundingClientRect(), size = contentSize(img);
    var imgColumn = g.column(ir);
    var ratio = img.naturalWidth / img.naturalHeight;

    if (Math.abs(size.w - size.h * ratio) > Math.max(1.5, size.w * 0.02)) {
      if (size.fit === 'fill') fail('image-deformed');
      else if (size.fit === 'cover' || size.fit === 'none') fail('image-cropped');
    }
    if (outsidePage(ir, g, tol) || img.getClientRects().length > 1) fail('image-overflow');
    if (clipped(ir, img.parentElement, g, tol)) fail('image-cropped');

    var captionColumns = [];
    u.captions.forEach(function (cap) {
      textRects(cap).forEach(function (t) {
        if (t.hidden) return fail('text-hidden');
        if (outsidePage(t.rect, g, tol) || clipped(t.rect, t.parent, g, tol)) fail('text-cut');
        var c = g.column(t.rect);
        if (captionColumns.indexOf(c) < 0) captionColumns.push(c);
      });
      var s = cs(cap);
      if ((s.overflowY !== 'visible' && cap.scrollHeight > cap.clientHeight + tol) ||
          (s.overflowX !== 'visible' && cap.scrollWidth > cap.clientWidth + tol)) fail('text-cut');
    });

    var length = u.captions.map(textOf).join(' ').length;
    if (captionColumns.length) {
      if (captionColumns.indexOf(imgColumn) < 0) fail('image-caption-apart');
      else if (captionColumns.length > 1 && length <= opts.longCaption) fail('split');
    }

    var first = u.box || u.holder;
    var prev = previousEnd(first, g);
    var blank = 0;
    if (prev && imgColumn > prev.column && (ignoreAuthorBreak || !authorBreak(first))) {
      blank = Math.max(0, g.block - prev.end);
      if (blank > opts.maxBlank * g.block) fail('large-blank');
    }
    return {
      width: Math.round(size.w), height: Math.round(size.h),
      column: imgColumn, captionColumns: captionColumns, captionLength: length,
      blank: Math.round(blank), failures: failures
    };
  }

  /* ---- style changes, all recorded so the next pass can undo them ---- */

  function set(doc, el, props) {
    var log = doc.__figureFit || (doc.__figureFit = []);
    if (!log.some(function (e) { return e.el === el; })) {
      log.push({ el: el, style: el.getAttribute('style') });
    }
    Object.keys(props).forEach(function (k) { el.style.setProperty(k, props[k], 'important'); });
  }

  function reset(doc) {
    (doc.__figureFit || []).forEach(function (e) {
      if (e.style === null) e.el.removeAttribute('style');
      else e.el.setAttribute('style', e.style);
    });
    doc.__figureFit = [];
  }

  var FLOW = {
    'float': 'none', 'clear': 'both', 'position': 'static', 'transform': 'none',
    'width': 'auto', 'height': 'auto', 'min-width': '0', 'min-height': '0',
    'max-width': '100%', 'max-height': 'none', 'overflow': 'visible',
    'margin-left': '0', 'margin-right': '0', 'break-inside': 'auto'
  };

  function normalize(doc, u, g) {
    var flow = {};
    Object.keys(FLOW).forEach(function (k) { flow[k] = FLOW[k]; });
    var release = { 'overflow': 'visible', 'height': 'auto', 'max-height': 'none' };
    if (g.vertical) {
      // line length is the height; the block size (width) must be free
      flow['max-width'] = 'none';
      flow['max-height'] = '100%';
      flow['margin-top'] = flow['margin-bottom'] = '0';
      release = { 'overflow': 'visible', 'width': 'auto', 'max-width': 'none' };
    }
    var blocks = (u.box ? [u.box] : [u.holder]).concat(u.captions);
    for (var p = u.img.parentElement; p && p !== doc.body && p !== g.container; p = p.parentElement) {
      if (blocks.indexOf(p) >= 0) continue;
      var inside = u.box ? u.box.contains(p) : u.holder.contains(p);
      var s = cs(p);
      if (inside) blocks.push(p);
      else if (s.overflowX !== 'visible' || s.overflowY !== 'visible') {
        set(doc, p, release);
      }
    }
    u.captions.forEach(function (cap) {
      arr(cap.querySelectorAll('*')).forEach(function (el) {
        if (cs(el).overflow !== 'visible') blocks.push(el);
      });
    });
    blocks.forEach(function (el) {
      if (el === u.img) return;
      set(doc, el, flow);
      set(doc, el, {
        'display': 'block', 'white-space': 'normal', 'text-overflow': 'clip',
        '-webkit-line-clamp': 'unset', 'box-sizing': 'border-box'
      });
    });
  }

  function sizeImage(doc, u, g, w, ratio) {
    set(doc, u.img, {
      'display': 'block', 'float': 'none', 'position': 'static', 'transform': 'none',
      'width': w + 'px', 'height': (w / ratio) + 'px',
      'min-width': '0', 'min-height': '0', 'max-width': 'none', 'max-height': 'none',
      'margin': g.vertical ? 'auto 0' : '0 auto', 'padding': '0', 'border': '0', 'object-fit': 'contain',
      'break-inside': 'avoid'
    });
  }

  function setBreak(doc, u, g, on) {
    var el = u.box || u.holder;
    if (!(g.vertical && g.axis === 'x')) {
      set(doc, el, { 'break-before': on ? 'column' : 'auto' });
      return;
    }
    // Sliced pages have no fragmentation: push with a block-start margin.
    set(doc, el, { 'margin-right': '0px' });
    var prev = on && previousEnd(el, g);
    if (!prev) return;
    var target = (prev.column + 1) * (g.w + g.gap);
    var push = target - (g.right - u.img.getBoundingClientRect().right);
    if (push > 0) set(doc, el, { 'margin-right': push + 'px' });
  }

  function lineHeightOf(el) {
    return parseFloat(cs(el).lineHeight) || parseFloat(cs(el).fontSize) * 1.5;
  }

  // Padding needed to bring a block offset (from page 0) onto the line grid.
  function toGrid(offset, pitch) {
    var rest = ((offset % pitch) + pitch) % pitch;
    return rest < 0.5 || pitch - rest < 0.5 ? 0 : pitch - rest;
  }

  // Sliced pages only: keep spilling caption lines off the page edges.
  // Line spacing is adjusted to divide the page; font size is not touched.
  function alignCaption(doc, u, g) {
    if (!(g.vertical && g.axis === 'x' && g.gap === 0)) return;
    var line = lineHeightOf(u.captions[0]);
    var pitch = g.w / Math.max(1, Math.floor(g.w / line));
    u.captions.forEach(function (cap) {
      set(doc, cap, { 'line-height': pitch + 'px', 'margin': '0', 'padding': '0', 'border': '0' });
      arr(cap.querySelectorAll('*')).forEach(function (el) { set(doc, el, { 'line-height': 'inherit' }); });
    });
    var start = g.right - u.captions[0].getBoundingClientRect().right;
    set(doc, u.img, { 'margin-left': toGrid(start, pitch) + 'px' });
  }

  // Sliced pages only: the text after a changed unit must stay on the line grid.
  function alignTail(doc, u, g) {
    if (!(g.vertical && g.axis === 'x' && g.gap === 0)) return;
    var last = u.box || u.captions[u.captions.length - 1];
    set(doc, last, { 'margin-left': '0px' });
    var end = g.right - last.getBoundingClientRect().left;
    set(doc, last, { 'margin-left': toGrid(end, lineHeightOf(g.container)) + 'px' });
  }

  // Largest width in [lo, hi] accepted by test(), or null.
  function search(lo, hi, test) {
    if (hi < lo || !test(lo)) return null;
    if (test(hi)) return hi;
    for (var i = 0; i < 12 && hi - lo > 0.5; i++) {
      var mid = (lo + hi) / 2;
      if (test(mid)) lo = mid; else hi = mid;
    }
    test(lo);
    return lo;
  }

  function fitOne(doc, u, g, opts, before) {
    var ratio = u.img.naturalWidth / u.img.naturalHeight;
    // Never enlarge past what the template rendered.
    var full = Math.min(before.width || u.img.naturalWidth, g.w, g.h * ratio);
    // image width that occupies a given length of the block axis
    function widthFor(block) { return g.vertical ? block : block * ratio; }
    if (before.failures.indexOf('image-deformed') >= 0) full = Math.min(full, u.img.naturalWidth);
    var floor = Math.min(full, widthFor(g.block * opts.minImage));
    var long = before.captionLength > opts.longCaption;

    normalize(doc, u, g);
    sizeImage(doc, u, g, full, ratio);
    setBreak(doc, u, g, false);

    var prev = previousEnd(u.box || u.holder, g);
    var remaining = prev ? Math.max(0, g.block - prev.end) : g.block;
    var mayBreak = !!prev && remaining <= opts.maxBlank * g.block;

    function ok(w) {
      sizeImage(doc, u, g, w, ratio);
      return inspect(u, g, opts, true).failures.length === 0;
    }

    if (!long) {
      // Full size where it is
      if (ok(full)) return 'repair';
      // 1. leave blank space (only a tolerable amount)
      if (mayBreak) {
        setBreak(doc, u, g, true);
        if (ok(full)) return 'blank';
      }
      // 2. shrink the image
      if (search(floor, full, ok) !== null) return 'shrink';
    }

    // 3. caption flows on; image stays with the first caption lines
    setBreak(doc, u, g, mayBreak);
    var avail = mayBreak || !prev ? g.block : remaining;
    var target = Math.max(floor, Math.min(full, long ? widthFor(avail * 0.6) : floor));

    function together(w) {
      sizeImage(doc, u, g, w, ratio);
      alignCaption(doc, u, g);
      var f = inspect(u, g, opts, true).failures;
      return f.every(function (x) { return x === 'split'; });
    }
    if (search(floor, target, together) === null) {
      // Not even the smallest image fits here: a fresh page is the only option.
      setBreak(doc, u, g, true);
      if (search(floor, target, together) === null) together(floor);
    }
    return 'spill';
  }

  function describe(u, i) {
    var el = u.box || u.img;
    return tag(el) + (el.id ? '#' + el.id : '') + '[' + i + ']';
  }

  function fitFigures(doc, pageW, pageH, options) {
    var opts = {};
    Object.keys(DEFAULTS).forEach(function (k) { opts[k] = DEFAULTS[k]; });
    Object.keys(options || {}).forEach(function (k) { opts[k] = options[k]; });

    reset(doc); // no fitted width survives into a new pass

    return findUnits(doc).map(function (u, i) {
      var name = describe(u, i);
      if (!u.img.complete || !u.img.naturalWidth || !u.img.naturalHeight) {
        return { unit: name, action: 'none', step: 'image-not-loaded', before: null, after: null };
      }
      var g = geometry(doc, pageW, pageH, opts);
      var before = inspect(u, g, opts, false);
      if (!before.failures.length) {
        // Long captions may already span columns without needing any fitting.
        var naturallySpilled = before.captionColumns.length > 1;
        return { unit: name, action: naturallySpilled ? 'spill' : 'none', step: 'untouched', before: before, after: before };
      }
      var step = fitOne(doc, u, g, opts, before);
      alignTail(doc, u, g);
      var after = inspect(u, g, opts, false);
      var spilled = after.captionColumns.some(function (c) { return c !== after.column; }) ||
        after.captionColumns.length > 1;
      var action = spilled ? 'spill' : (after.width < before.width - 1 ? 'shrink' : 'none');
      // after.failures lists anything still wrong ('split' is expected for spill).
      if (spilled) after.failures = after.failures.filter(function (f) { return f !== 'split'; });
      return { unit: name, action: action, step: step, before: before, after: after };
    });
  }

  fitFigures.reset = reset;
  global.fitFigures = fitFigures;
  if (typeof module !== 'undefined' && module.exports) module.exports = fitFigures;
})(typeof window !== 'undefined' ? window : this);
