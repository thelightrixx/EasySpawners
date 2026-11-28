(function () {
  'use strict';

  var root = document.documentElement;
  var $ = function (s, r) { return (r || document).querySelector(s); };
  var $$ = function (s, r) { return Array.prototype.slice.call((r || document).querySelectorAll(s)); };
  var motion = window.matchMedia('screen and (prefers-reduced-motion: no-preference)');
  var contentAnimations = new WeakMap();
  motion.addEventListener('change', function () {
    if (!motion.matches) document.getAnimations().forEach(function (a) {
      if (a.id === 'content-update') a.cancel();
    });
  });
  function updateMarkup(el, html, resize) {
    if (el.innerHTML === html) return;
    var animated = motion.matches && el.animate && el.getClientRects().length;
    var before = animated && resize ? el.offsetHeight : 0;
    var previous = contentAnimations.get(el);
    var opacity = animated && previous && previous.playState === 'running' ? getComputedStyle(el).opacity : .66;
    if (previous) previous.cancel();
    el.innerHTML = html;
    if (!animated) return;
    var start = { opacity: opacity }, end = { opacity: 1 };
    var after = resize ? el.offsetHeight : 0;
    if (before !== after) {
      start.height = before + 'px';
      end.height = after + 'px';
    }
    var animation = el.animate([start, end], { duration: 190, easing: 'ease-out', id: 'content-update' });
    contentAnimations.set(el, animation);
  }
  function debounce(fn, ms) {
    var t = 0;
    return function () {
      var args = arguments, self = this;
      clearTimeout(t);
      t = setTimeout(function () { fn.apply(self, args); }, ms);
    };
  }
  function onScrollRaf(fn) {
    var tick = false;
    return function () {
      if (tick) return;
      tick = true;
      requestAnimationFrame(function () { tick = false; fn(); });
    };
  }
  function escAttr(s) { return String(s).replace(/"/g, '&quot;'); }
  function findAnchor(pageEl, anchor) {
    var list = pageEl.querySelectorAll('[data-anchor]');
    for (var i = 0; i < list.length; i++) {
      if (list[i].getAttribute('data-anchor') === anchor) return list[i];
    }
    return null;
  }
  function dec(s) {
    try { return decodeURIComponent(s); } catch (e) { return s; }
  }

  var ICON = {
    copy: '<svg viewBox="0 0 24 24" aria-hidden="true"><rect x="9" y="9" width="11" height="11" rx="2"/><path d="M5 15V6a2 2 0 0 1 2-2h8"/></svg>',
    check: '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="m5 12.5 4.5 4.5L19 7.5"/></svg>',
    note: '<svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="12" r="9"/><path d="M12 11v5M12 8h.01"/></svg>',
    warn: '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 3 2.5 20h19L12 3z"/><path d="M12 10v4M12 17h.01"/></svg>',
    danger: '<svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="12" r="9"/><path d="M12 7v6M12 16.5h.01"/></svg>',
    ok: '<svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="12" r="9"/><path d="m8 12.5 2.8 2.8L16 9.5"/></svg>',
    image: '<svg viewBox="0 0 24 24" aria-hidden="true"><rect x="3" y="4" width="18" height="16" rx="2"/><circle cx="9" cy="10" r="1.6"/><path d="m21 16-5-5-8 9"/></svg>',
    sun: '<circle cx="12" cy="12" r="4"/><path d="M12 2v2M12 20v2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M2 12h2M20 12h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4"/>',
    moon: '<path d="M21 12.8A9 9 0 1 1 11.2 3a7 7 0 0 0 9.8 9.8z"/>'
  };

  function esc(s) {
    return String(s).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
  }
  function slug(s) {
    return String(s).toLowerCase().replace(/ä/g, 'ae').replace(/ö/g, 'oe').replace(/ü/g, 'ue').replace(/ß/g, 'ss')
      .replace(/[^a-z0-9]+/g, '-').replace(/^-+|-+$/g, '') || 'abschnitt';
  }

  /* ---------- Syntax-Hervorhebung ---------- */
  function hlYaml(line) {
    var re = /(#.*$)|("(?:[^"\\]|\\.)*")|([A-Za-zäöüÄÖÜß_][\wäöüÄÖÜß\-]*)(?=:(?:\s|$))|\b(true|false)\b|(\b\d+(?:\.\d+)?\b)/g;
    var out = '', last = 0, m;
    while ((m = re.exec(line)) !== null) {
      out += esc(line.slice(last, m.index));
      var cls = m[1] ? 't-com' : m[2] ? 't-str' : m[3] ? 't-key' : m[4] ? 't-var' : 't-num';
      out += '<span class="' + cls + '">' + esc(m[0]) + '</span>';
      last = m.index + m[0].length;
    }
    return out + esc(line.slice(last));
  }
  function hlCmd(line) {
    if (line.charAt(0) !== '/') return esc(line);
    var re = /(^\/\S+)|(<[^>]*>)|(\[[^\]]*\])|(\s)(--?[A-Za-z][\w=\-]*)(?=\s|$)|(\bfilter:\w+|\b(?:amount|type)=)/g;
    var out = '', last = 0, m;
    while ((m = re.exec(line)) !== null) {
      out += esc(line.slice(last, m.index));
      if (m[1]) out += '<span class="t-cmd">' + esc(m[1]) + '</span>';
      else if (m[2]) out += '<span class="t-var">' + esc(m[2]) + '</span>';
      else if (m[3]) out += '<span class="t-num">' + esc(m[3]) + '</span>';
      else if (m[5]) out += m[4] + '<span class="t-key">' + esc(m[5]) + '</span>';
      else out += '<span class="t-key">' + esc(m[6]) + '</span>';
      last = m.index + m[0].length;
    }
    return out + esc(line.slice(last));
  }
  var LABEL = { cmd: 'Befehl', yaml: 'YAML', text: 'Text', shell: 'Terminal' };

  function copyText(text, btn) {
    function done() {
      clearTimeout(btn._copyTimer);
      btn.classList.remove('restored');
      btn.classList.add('done');
      btn.innerHTML = ICON.check + '<span>Kopiert</span>';
      btn._copyTimer = setTimeout(function () {
        btn.classList.remove('done');
        btn.classList.add('restored');
        btn.innerHTML = ICON.copy + '<span>Kopieren</span>';
      }, 1600);
    }
    function fallback() {
      var ta = document.createElement('textarea');
      ta.value = text; ta.style.position = 'fixed'; ta.style.opacity = '0';
      document.body.appendChild(ta); ta.select();
      try { document.execCommand('copy'); done(); } catch (e) { /* nicht möglich */ }
      document.body.removeChild(ta);
    }
    if (navigator.clipboard && navigator.clipboard.writeText) {
      navigator.clipboard.writeText(text).then(done, fallback);
    } else { fallback(); }
  }

  function buildCode(pre) {
    var lang = pre.getAttribute('data-lang') || 'text';
    var raw = pre.textContent.replace(/^\n+/, '').replace(/\s+$/, '');
    var lines = raw.split('\n').map(function (l) {
      return lang === 'yaml' ? hlYaml(l) : lang === 'cmd' ? hlCmd(l) : esc(l);
    });
    var wrap = document.createElement('div');
    wrap.className = 'code';
    wrap.innerHTML = '<div class="code-head"><span>' + (esc(pre.getAttribute('data-file') || LABEL[lang] || 'Text')) + '</span>' +
      '<button class="copy" type="button" aria-label="Code kopieren">' + ICON.copy + '<span>Kopieren</span></button></div>' +
      '<pre><code>' + lines.join('\n') + '</code></pre>';
    wrap.querySelector('button').addEventListener('click', function (e) { copyText(raw, e.currentTarget); });
    pre.parentNode.replaceChild(wrap, pre);
  }

  /* ---------- Seiten vorbereiten ---------- */
  var pageEls = $$('.page');
  var pages = pageEls.map(function (el) {
    return { id: el.getAttribute('data-id'), group: el.getAttribute('data-group'), title: el.getAttribute('data-title'), el: el };
  });
  var byId = {};
  pages.forEach(function (p) { byId[p.id] = p; });

  pages.forEach(function (p) {
    var used = {};
    function uniq(base) {
      var s = base, i = 2;
      while (used[s]) { s = base + '-' + (i++); }
      used[s] = true; return s;
    }
    $$('h2, h3', p.el).forEach(function (h) {
      var s = uniq(h.getAttribute('data-anchor') || slug(h.textContent));
      h.setAttribute('data-anchor', s);
      h.classList.add('anchor');
      h.insertAdjacentHTML('beforeend', ' <a class="hash" href="#/' + p.id + '/' + s + '" aria-label="Link zu diesem Abschnitt">#</a>');
    });
    $$('details', p.el).forEach(function (d) {
      var sm = $('summary', d);
      d.setAttribute('data-anchor', uniq(slug(sm ? sm.textContent : 'eintrag')));
    });
    $$('.cmd-card', p.el).forEach(function (c) {
      var cmd = c.getAttribute('data-cmd');
      var name = cmd.replace(/^\//, '');
      c.setAttribute('data-anchor', uniq(name));
      var chips = '';
      var perm = c.getAttribute('data-perm');
      var alias = c.getAttribute('data-alias');
      if (perm) chips += '<span class="chip"><b>Recht</b> <code>' + esc(perm) + '</code></span>';
      if (alias) chips += '<span class="chip"><b>Alias</b> ' + alias.split(/,\s*/).map(function (a) { return '<code>' + esc(a) + '</code>'; }).join(' ') + '</span>';
      var head = document.createElement('header');
      head.innerHTML = '<h3>' + esc(cmd) + '</h3><div class="chips">' + chips + '</div>';
      var body = document.createElement('div');
      body.className = 'body';
      while (c.firstChild) body.appendChild(c.firstChild);
      c.appendChild(head); c.appendChild(body);
    });
    p.el.insertAdjacentHTML('afterbegin', '<div class="crumb">' + esc(p.group) + '</div>');
  });

  $$('pre[data-lang]').forEach(buildCode);

  $$('.callout').forEach(function (c) {
    var t = c.classList.contains('danger') ? 'danger' : c.classList.contains('warn') ? 'warn' : c.classList.contains('ok') ? 'ok' : 'note';
    c.insertAdjacentHTML('afterbegin', ICON[t]);
  });


  $$('.shot').forEach(function (s) {
    s.innerHTML = ICON.image + '<b>' + esc(s.getAttribute('data-title') || 'Screenshot folgt') + '</b><span>' + esc(s.getAttribute('data-hint') || '') + '</span>';
  });

  /* ---------- Seitenleiste ---------- */
  var sidebar = $('#sidebar');
  var groups = [];
  pages.forEach(function (p) {
    var g = null;
    for (var i = 0; i < groups.length; i++) { if (groups[i].name === p.group) { g = groups[i]; break; } }
    if (!g) { g = { name: p.group, items: [] }; groups.push(g); }
    g.items.push(p);
  });
  sidebar.innerHTML = groups.map(function (g) {
    return '<details class="nav-group"><summary>' + esc(g.name) + '</summary><div>' +
      g.items.map(function (p) { return '<a href="#/' + p.id + '" data-p="' + p.id + '">' + esc(p.title) + '</a>'; }).join('') + '</div></details>';
  }).join('');

  /* ---------- Vor / Zurück ---------- */
  pages.forEach(function (p, i) {
    var prev = pages[i - 1], next = pages[i + 1];
    var html = '<nav class="pager" aria-label="Weiter im Handbuch">';
    html += prev ? '<a class="prev" href="#/' + prev.id + '"><small>Zurück</small>' + esc(prev.title) + '</a>' : '<span></span>';
    html += next ? '<a class="next" href="#/' + next.id + '"><small>Weiter</small>' + esc(next.title) + '</a>' : '';
    html += '</nav>';
    p.el.insertAdjacentHTML('beforeend', html);
  });
  $('#main').insertAdjacentHTML('beforeend', '<div class="foot">EasySpawners Handbuch ' + esc($('.ver').textContent) + ' · <a href="https://github.com/thelightrixx/EasySpawners">Quellcode</a> · <a href="https://github.com/thelightrixx/EasySpawners/releases">Downloads</a> · <a href="#/ueberblick/offline">Offline lesen</a></div>');

  /* ---------- Inhaltsverzeichnis ---------- */
  var toc = $('#toc');
  var tocItems = [];
  var tocLinks = null, tocMarker = null, tocActive = null;
  function buildToc(p) {
    tocItems = [];
    var html = '';
    $$('[data-anchor]', p.el).forEach(function (el) {
      if (el.hidden) return;
      var tag = el.tagName;
      var isCard = el.classList.contains('cmd-card');
      var isDetail = tag === 'DETAILS';
      if (tag !== 'H2' && tag !== 'H3' && !isCard && !isDetail) return;
      if (tag === 'H3' && el.closest('.cmd-card')) return;
      var text = isCard ? el.getAttribute('data-cmd') : isDetail ? $('summary', el).textContent.trim() : h2Title(el);
      var a = el.getAttribute('data-anchor');
      tocItems.push({ el: el, a: a });
      html += '<a href="#/' + p.id + '/' + escAttr(a) + '" data-a="' + escAttr(a) + '" class="' + (tag === 'H2' ? '' : 'l3') + (isCard ? ' cmd' : '') + '">' + esc(text) + '</a>';
    });
    toc.innerHTML = tocItems.length > 1
      ? '<h2>Auf dieser Seite</h2><div class="toc-links">' + html + '<span class="toc-marker" aria-hidden="true"></span></div>'
      : '';
    var localToc = $('.page-toc', p.el);
    if (!localToc && tocItems.length > 1) {
      localToc = document.createElement('details');
      localToc.className = 'page-toc';
      localToc.innerHTML = '<summary>Auf dieser Seite</summary><div><nav aria-label="Abschnitte dieser Seite">' + html + '</nav></div>';
      var intro = $('.hero', p.el) || $('.lead', p.el) || $('h1', p.el);
      intro.insertAdjacentElement('afterend', localToc);
    }
    if (localToc) {
      localToc.hidden = tocItems.length < 2;
      $('nav', localToc).innerHTML = html;
    }
    tocLinks = $('.toc-links', toc);
    tocMarker = $('.toc-marker', toc);
    $$('a', toc).forEach(function (link, i) { tocItems[i].link = link; });
    tocActive = null;
    toc.scrollTop = 0;
  }
  var lockAnchor = null;
  function spy() {
    if (!tocMarker || !toc.clientHeight) return;
    var active = lockAnchor ? tocItems.find(function (item) { return item.a === lockAnchor; }) : null;
    if (!active) {
      /* Leselinie: genau die Bildschirmmitte */
      var line = window.innerHeight * 0.5;
      var doc = document.documentElement;
      var atBottom = window.scrollY > 40 && window.innerHeight + window.scrollY >= doc.scrollHeight - 8;
      if (atBottom) {
        active = tocItems[tocItems.length - 1];
      } else {
        for (var i = 0; i < tocItems.length; i++) {
          if (tocItems[i].el.getBoundingClientRect().top <= line) active = tocItems[i]; else break;
        }
      }
    }
    var activeEl = active ? active.link : null;
    var changed = activeEl !== tocActive;
    if (changed) {
      if (tocActive) tocActive.removeAttribute('aria-current');
      if (activeEl) activeEl.setAttribute('aria-current', 'location');
      tocActive = activeEl;
      tocMarker.classList.toggle('on', !!activeEl);
    }
    if (!activeEl) return;

    var offset = activeEl.offsetTop, height = activeEl.offsetHeight;
    tocMarker.style.setProperty('--marker-top', offset + 'px');
    tocMarker.style.setProperty('--marker-height', height + 'px');
    var t = tocLinks.offsetTop + offset, top = toc.scrollTop, h = toc.clientHeight;
    if (changed && (t < top + 40 || t + height > top + h - 40)) {
      toc.scrollTo({ top: Math.max(0, t - h / 3), behavior: motion.matches ? 'smooth' : 'auto' });
    }
  }
  var requestSpy = onScrollRaf(spy);
  function unlock() {
    if (lockAnchor) { lockAnchor = null; requestSpy(); }
  }
  window.addEventListener('scroll', requestSpy, { passive: true });
  window.addEventListener('resize', requestSpy);
  window.addEventListener('wheel', unlock, { passive: true });
  window.addEventListener('touchstart', unlock, { passive: true });
  window.addEventListener('keydown', function (e) {
    if (['ArrowDown', 'ArrowUp', 'PageDown', 'PageUp', 'Home', 'End', ' '].indexOf(e.key) >= 0) unlock();
  });

  /* ---------- Routing ---------- */
  var current = null;
  function closeNav() {
    document.body.classList.remove('nav-open');
    menuBtn.setAttribute('aria-expanded', 'false');
    menuBtn.setAttribute('aria-label', 'Navigation öffnen');
  }
  function showPage(p) {
    pages.forEach(function (x) {
      x.el.classList.toggle('active', x === p);
    });
    buildToc(p);
  }
  function goAnchor(p, anchor, toTop) {
    var target = anchor ? findAnchor(p.el, anchor) : null;
    lockAnchor = null;
    if (target) {
      if (p.id === 'changelog' && target.hidden) {
        $('#changelogFilter').value = '';
        $('#changelogFilter').dispatchEvent(new Event('input'));
      }
      if (target.tagName === 'DETAILS') {
        if (!target.open) target.open = true;
      }
      if (tocItems.some(function (t) { return t.a === anchor; })) {
        lockAnchor = anchor;
      }
      target.scrollIntoView({ block: 'start', behavior: motion.matches && !toTop ? 'smooth' : 'auto' });
    } else if (toTop) {
      window.scrollTo({ top: 0, behavior: 'auto' });
    }
    requestSpy();
  }
  function route() {
    var h = location.hash.replace(/^#\/?/, '');
    var parts = h.split('/');
    var id = dec(parts[0] || '') || 'ueberblick';
    var anchor = parts[1] ? dec(parts[1]) : '';
    var moved = {};
    if (moved[id + '/' + anchor]) {
      var destination = moved[id + '/' + anchor];
      history.replaceState(null, '', '#/' + destination);
      parts = destination.split('/'); id = parts[0]; anchor = parts[1];
    }
    var p = byId[id];
    if (!p) { p = byId.ueberblick; anchor = ''; }
    if (p !== current) {
      current = p;
      document.title = (p.id === 'ueberblick' ? 'EasySpawners Handbuch' : p.title + ' | EasySpawners Handbuch');
      $$('a', sidebar).forEach(function (a) {
        if (a.getAttribute('data-p') === p.id) { a.setAttribute('aria-current', 'page'); } else { a.removeAttribute('aria-current'); }
      });
      var cur = $('a[aria-current]', sidebar);
      if (cur) cur.closest('details').open = true;
      if (cur && cur.scrollIntoView) { cur.scrollIntoView({ block: 'nearest', behavior: 'auto' }); }
      showPage(p);
      $('#main').focus({ preventScroll: true });
      goAnchor(p, anchor, true);
    } else {
      goAnchor(p, anchor, !anchor);
    }
    closeNav();
  }
  window.addEventListener('hashchange', route);
  $('#brand').addEventListener('click', function () {
    var h = location.hash.replace(/^#\/?/, '');
    if (h === '' || h === 'ueberblick') { window.scrollTo({ top: 0, behavior: motion.matches ? 'smooth' : 'auto' }); requestSpy(); return; }
    location.hash = '#/ueberblick';
  });
  sidebar.addEventListener('click', function (e) {
    var a = e.target.closest('a[data-p]');
    if (!a || a.getAttribute('href') !== location.hash) return;
    e.preventDefault();
    window.scrollTo({ top: 0, behavior: motion.matches ? 'smooth' : 'auto' });
    requestSpy();
    closeNav();
  });

  /* ---------- Mobile Navigation ---------- */
  var menuBtn = $('#menuBtn');
  menuBtn.addEventListener('click', function () {
    var open = document.body.classList.toggle('nav-open');
    menuBtn.setAttribute('aria-expanded', open ? 'true' : 'false');
    menuBtn.setAttribute('aria-label', open ? 'Navigation schließen' : 'Navigation öffnen');
  });
  $('#scrim').addEventListener('click', closeNav);
  $('.skip').addEventListener('click', function (e) {
    e.preventDefault();
    $('#main').focus();
  });

  /* ---------- Farbschema ---------- */
  var themeIcon = $('#themeIcon');
  var themeBtn = $('#themeBtn');
  themeIcon.innerHTML = '<g class="theme-sun">' + ICON.sun + '</g><g class="theme-moon">' + ICON.moon + '</g>';
  function applyTheme(pref) {
    var dark = pref === 'dark' || (pref === 'system' && window.matchMedia && window.matchMedia('(prefers-color-scheme: dark)').matches);
    root.setAttribute('data-theme', dark ? 'dark' : 'light');
  }
  applyTheme(root.getAttribute('data-pref') || 'system');
  themeBtn.addEventListener('click', function () {
    var next = root.getAttribute('data-theme') === 'dark' ? 'light' : 'dark';
    try { localStorage.setItem('easyspawners-theme', next); } catch (e) { /* Speicher gesperrt */ }
    root.setAttribute('data-pref', next);
    applyTheme(next);
  });
  if (window.matchMedia) {
    window.matchMedia('(prefers-color-scheme: dark)').addEventListener('change', function () {
      if (root.getAttribute('data-pref') === 'system') applyTheme('system');
    });
  }

  /* ---------- Suche ---------- */
  function plain(el) {
    var c = el.cloneNode(true);
    $$('.code-head, .chips, .hash, .shot, svg, .crumb, .pager, .page-toc, .command-tools, #commandEmpty, #changelogEmpty, .hero-art, .hero-actions, .cmd-card > header', c).forEach(function (n) { if (n.parentNode) n.parentNode.removeChild(n); });
    return c.textContent.replace(/\s+/g, ' ').trim();
  }
  function h2Title(ch) {
    var a = ch.querySelector('.hash');
    var t = ch.textContent;
    if (a) t = t.replace(a.textContent, '');
    return t.trim();
  }
  var index = [];
  function searchText(s, keepDots) {
    var text = String(s).toLowerCase().replace(/ä/g, 'ae').replace(/ö/g, 'oe').replace(/ü/g, 'ue').replace(/ß/g, 'ss').normalize('NFD').replace(/[\u0300-\u036f]/g, '');
    return keepDots ? text : text.replace(/\./g, ' ');
  }
  function buildIndex() {
    if (index.length) return index;
    pages.forEach(function (p) {
      var intro = { kind: 'page', page: p, anchor: '', title: p.title, text: '' };
      var sec = intro;
      index.push(intro);
      Array.prototype.forEach.call(p.el.children, function (ch) {
        if (ch.classList.contains('crumb') || ch.classList.contains('pager') || ch.classList.contains('page-toc') || ch.classList.contains('command-tools') || ch.id === 'commandEmpty' || ch.id === 'changelogEmpty') return;
        if (ch.tagName === 'H2') {
          sec = { kind: 'sec', page: p, anchor: ch.getAttribute('data-anchor'), title: h2Title(ch), text: '' };
          index.push(sec);
        } else if (ch.classList.contains('cmd-card')) {
          index.push({ kind: 'cmd', page: p, anchor: ch.getAttribute('data-anchor'), title: ch.getAttribute('data-cmd') + ' ' + (ch.getAttribute('data-alias') || ''), text: (ch.getAttribute('data-perm') || '') + ' ' + plain(ch) });
        } else if (ch.tagName === 'DETAILS') {
          var sm = $('summary', ch);
          index.push({ kind: 'faq', page: p, anchor: ch.getAttribute('data-anchor'), title: sm ? sm.textContent.trim() : '', text: plain(ch) });
        } else {
          sec.text += ' ' + plain(ch);
        }
      });
    });
    index.forEach(function (e) {
      e.text = e.text.replace(/#\s/g, ' ').trim();
      e.titleL = searchText(e.title);
      e.textL = searchText(e.text);
    });
    return index;
  }

  var overlay = document.createElement('div');
  overlay.className = 'overlay';
  overlay.id = 'overlay';
  overlay.setAttribute('role', 'dialog');
  overlay.setAttribute('aria-modal', 'true');
  overlay.setAttribute('aria-hidden', 'true');
  overlay.setAttribute('aria-label', 'Suche');
  overlay.inert = true;
  overlay.innerHTML = '<div class="palette"><input id="q" type="search" placeholder="Handbuch durchsuchen" autocomplete="off" spellcheck="false" aria-label="Suchbegriff">' +
    '<div class="results" id="results" role="listbox"></div>' +
    '<div class="hint"><span><kbd>↑</kbd><kbd>↓</kbd> auswählen</span><span><kbd>Enter</kbd> öffnen</span><span><kbd>Esc</kbd> schließen</span></div></div>';
  document.body.appendChild(overlay);
  var input = $('#q'), results = $('#results'), sel = 0, lastFocus = null;

  function hl(text, toks) {
    var parts = toks.map(function (t) { return String(t).replace(/[.*+?^${}()|[\]\\]/g, '\\$&'); });
    if (!parts.length) return esc(text);
    var re = new RegExp('(' + parts.join('|') + ')', 'gi');
    var out = '', last = 0, m;
    while ((m = re.exec(text)) !== null) {
      if (!m[0]) { re.lastIndex++; continue; }
      out += esc(text.slice(last, m.index)) + '<mark>' + esc(m[0]) + '</mark>';
      last = m.index + m[0].length;
    }
    return out + esc(text.slice(last));
  }
  function render(q) {
    var idx = buildIndex();
    var toks = searchText(q).split(/\s+/).filter(Boolean);
    var html = '';
    if (!toks.length) {
      var base = current || pages[0];
      var nah = [base].concat(pages.filter(function (p) { return p.group === base.group && p !== base; })).slice(0, 8);
      nah.forEach(function (p) {
        html += '<a href="#/' + p.id + '" role="option"><small>' + esc(p === base ? 'aktuelle Seite' : base.group) + '</small>' + esc(p.title) + '</a>';
      });
    } else {
      var res = [];
      idx.forEach(function (e) {
        var score = 0, ok = true;
        toks.forEach(function (k) {
          var it = e.titleL.indexOf(k), ix = e.textL.indexOf(k);
          if (it < 0 && ix < 0) { ok = false; return; }
          if (it >= 0) score += it === 0 ? 14 : 10;
          if (ix >= 0) score += 2;
        });
        if (!ok) return;
        if (e.kind === 'page') score += 3;
        if (e.kind === 'cmd') score += 2;
        res.push({ e: e, s: score });
      });
      res.sort(function (a, b) { return b.s - a.s; });
      res = res.slice(0, 12);
      if (!res.length) {
        updateMarkup(results, '<div class="empty">Nichts gefunden für „' + esc(q) + '“. Ein anderer Suchbegriff könnte helfen.</div>', true);
        sel = -1; return;
      }
      res.forEach(function (r) {
        var e = r.e, snip = '';
        if (e.text) {
          var pos = -1;
          toks.forEach(function (k) { var i = e.textL.indexOf(k); if (i >= 0 && (pos < 0 || i < pos)) pos = i; });
          if (pos < 0) pos = 0;
          var start = Math.max(0, pos - 50);
          snip = (start > 0 ? '… ' : '') + e.text.slice(start, start + 150) + (start + 150 < e.text.length ? ' …' : '');
        }
        var href = '#/' + e.page.id + (e.anchor ? '/' + e.anchor : '');
        var top = e.kind === 'page' ? e.page.group : e.page.title;
        html += '<a href="' + href + '" role="option"><small>' + esc(top) + '</small>' + hl(e.title, toks) +
          (snip ? '<span class="sn">' + hl(snip, toks) + '</span>' : '') + '</a>';
      });
    }
    updateMarkup(results, html, true);
    sel = 0; mark();
  }
  function mark(smooth) {
    $$('a', results).forEach(function (a, i) {
      a.classList.toggle('sel', i === sel);
      a.setAttribute('aria-selected', i === sel ? 'true' : 'false');
    });
    var s = $('a.sel', results);
    if (s && s.scrollIntoView) s.scrollIntoView({ block: 'nearest', behavior: smooth && motion.matches ? 'smooth' : 'auto' });
  }
  function openSearch() {
    lastFocus = document.activeElement;
    overlay.classList.add('on');
    overlay.inert = false;
    overlay.removeAttribute('aria-hidden');
    input.value = '';
    render('');
    input.focus();
  }
  function closeSearch() {
    overlay.classList.remove('on');
    if (lastFocus && lastFocus.focus) lastFocus.focus();
    overlay.inert = true;
    overlay.setAttribute('aria-hidden', 'true');
  }
  $('#searchBtn').addEventListener('click', openSearch);
  overlay.addEventListener('mousedown', function (e) { if (e.target === overlay) closeSearch(); });
  results.addEventListener('click', function (e) { if (e.target.closest('a')) closeSearch(); });
  results.addEventListener('mouseover', function (e) {
    var a = e.target.closest('a');
    if (!a) return;
    var i = $$('a', results).indexOf(a);
    if (i >= 0 && i !== sel) { sel = i; mark(); }
  });
  input.addEventListener('input', debounce(function () { render(input.value); }, 120));
  overlay.addEventListener('keydown', function (e) {
    if (e.key !== 'Tab') return;
    var f = $$('input, a[href]', overlay).filter(function (el) { return el.offsetParent !== null; });
    if (!f.length) return;
    var first = f[0], last = f[f.length - 1];
    if (e.shiftKey && document.activeElement === first) { e.preventDefault(); last.focus(); }
    else if (!e.shiftKey && document.activeElement === last) { e.preventDefault(); first.focus(); }
  });
  input.addEventListener('keydown', function (e) {
    var n = $$('a', results).length;
    if (e.key === 'ArrowDown') { e.preventDefault(); if (n) { sel = (sel + 1) % n; mark(true); } }
    else if (e.key === 'ArrowUp') { e.preventDefault(); if (n) { sel = (sel - 1 + n) % n; mark(true); } }
    else if (e.key === 'Enter') {
      var s = $('a.sel', results);
      if (s) { e.preventDefault(); location.hash = s.getAttribute('href'); closeSearch(); }
    }
  });
  document.addEventListener('keydown', function (e) {
    var tag = (document.activeElement && document.activeElement.tagName) || '';
    if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'k') {
      e.preventDefault();
      if (overlay.classList.contains('on')) closeSearch(); else openSearch();
    } else if (e.key === '/' && !/INPUT|TEXTAREA|SELECT/.test(tag) && !overlay.classList.contains('on')) {
      e.preventDefault(); openSearch();
    } else if (e.key === 'Escape') {
      if (overlay.classList.contains('on')) closeSearch(); else closeNav();
    }
  });
  $('#kbd').textContent = /Mac|iPhone|iPad/.test(navigator.platform || '') ? '⌘ K' : 'Strg K';

  var commandRows = $$('#commandIndex tbody tr');
  (function () {
    var field = $('#commandFilter');
    var cards = {};
    $$('.cmd-card').forEach(function (card) {
      cards[card.getAttribute('data-cmd')] = card;
    });
    var entries = commandRows.map(function (row) {
      var name = $('td:first-child code', row).textContent;
      var card = cards[name];
      var detail = card ? (card.getAttribute('data-alias') || '') + ' ' + (card.getAttribute('data-perm') || '') + ' ' + plain(card) : '';
      return { row: row, text: searchText(row.textContent + ' ' + detail) };
    });
    function filterCommands() {
      var tokens = searchText(field.value).split(/\s+/).filter(Boolean);
      var count = 0;
      entries.forEach(function (entry) {
        entry.row.hidden = !tokens.every(function (token) { return entry.text.indexOf(token) >= 0; });
        if (!entry.row.hidden) count++;
      });
      $('#commandCount').textContent = count + ' von ' + entries.length + ' Befehlen';
      $('#commandEmpty').hidden = count !== 0;
    }
    field.addEventListener('input', filterCommands);
    $('#commandReset').addEventListener('click', function () {
      field.value = '';
      filterCommands();
      field.focus();
    });
    filterCommands();
  })();

  var changelogEntries = $$('[data-id="changelog"] > h2').map(function (heading) {
    var nodes = [heading];
    for (var node = heading.nextElementSibling; node && node.tagName !== 'H2' && !node.classList.contains('pager'); node = node.nextElementSibling) {
      nodes.push(node);
    }
    return { nodes: nodes, text: searchText(nodes.map(plain).join(' '), true) };
  });
  (function () {
    var field = $('#changelogFilter');
    function filterChangelog() {
      var tokens = searchText(field.value, true).split(/\s+/).filter(Boolean);
      var count = 0;
      changelogEntries.forEach(function (entry) {
        var matches = tokens.every(function (token) { return entry.text.indexOf(token) >= 0; });
        entry.nodes.forEach(function (node) { node.hidden = !matches; });
        if (matches) count++;
      });
      $('#changelogCount').textContent = count + ' von ' + changelogEntries.length + ' Versionen';
      $('#changelogEmpty').hidden = count !== 0;
      if (current && current.id === 'changelog') {
        lockAnchor = null;
        buildToc(current);
        requestSpy();
      }
    }
    field.addEventListener('input', filterChangelog);
    $('#changelogReset').addEventListener('click', function () {
      field.value = '';
      filterChangelog();
      field.focus();
    });
    filterChangelog();
  })();

  var printState = null;
  window.addEventListener('beforeprint', function () {
    if (printState) return;
    printState = {
      details: $$('.page details').map(function (el) { return { el: el, open: el.open }; }),
      rows: commandRows.concat(changelogEntries.reduce(function (nodes, entry) {
        return nodes.concat(entry.nodes);
      }, [])).map(function (el) { return { el: el, hidden: el.hidden }; })
    };
    printState.details.forEach(function (item) { item.el.open = true; });
    printState.rows.forEach(function (item) { item.el.hidden = false; });
  });
  window.addEventListener('afterprint', function () {
    if (!printState) return;
    printState.details.forEach(function (item) { item.el.open = item.open; });
    printState.rows.forEach(function (item) { item.el.hidden = item.hidden; });
    printState = null;
  });

  /* ---------- Lesefortschritt ---------- */
  (function () {
    var prog = $('#progress');
    function updateProgress() {
      var doc = document.documentElement;
      var max = doc.scrollHeight - doc.clientHeight;
      var p = max > 0 ? (window.scrollY / max) * 100 : 0;
      if (prog) prog.style.width = p + '%';
    }
    window.addEventListener('scroll', onScrollRaf(updateProgress), { passive: true });
    window.addEventListener('resize', updateProgress);
    updateProgress();
  })();

  /* ---------- EasySpawners: Ertragsrechner ---------- */
  (function () {
    const node = (tag, text, className) => {
      const element = document.createElement(tag);
      if (text) element.textContent = text;
      if (className) element.className = className;
      return element;
    };
  const calculator = $('#balanceCalculator');
  if (calculator) {
    const format = new Intl.NumberFormat('de-DE', {minimumFractionDigits: 2, maximumFractionDigits: 2});
    function calculate() {
      const rate = Number($('#hourlyRate').value), price = Number($('#itemPrice').value), count = Number($('#stackCount').value), hours = Number($('#storageHours').value);
      const out = $('#balanceResult');
      if (![rate, price, count, hours].every(value => Number.isFinite(value) && value > 0) || !Number.isInteger(count) || count > 4096 || hours > 168) {
        out.textContent = 'Bitte positive Zahlen und höchstens 4096 Spawner eintragen.'; return;
      }
      const items = rate / price;
      out.replaceChildren(node('b', format.format(rate * count) + ' Spielgeld pro aktiver Stunde'));
      out.append(node('p', format.format(items * count) + ' Items pro Stunde · ' + Math.ceil(items * hours) * count + ' Items Kapazität · ' + format.format(rate * count * hours) + ' Spielgeld bei vollem Speicher.'));
      out.append(node('p', 'Besitzer verkauft: ' + format.format(rate * count) + ' · Mitverwalter verkauft: ' + format.format(rate * count * .4) + ' für ihn, ' + format.format(rate * count * .6) + ' für den Besitzer.'));
    }
    calculator.addEventListener('input', calculate); calculate();
  }
  })();

  route();
})();
