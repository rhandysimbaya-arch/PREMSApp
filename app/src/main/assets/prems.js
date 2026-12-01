(function () {
  if (window.__prems) return;

  function txt() { return (document.body && document.body.innerText) || ''; }
  function vis(el) {
    if (!el || !el.getBoundingClientRect) return false;
    var r = el.getBoundingClientRect();
    return r.width > 0 && r.height > 0;
  }
  function norm(s) { return (s || '').replace(/\s+/g, ' ').trim().toLowerCase(); }
  function setVal(el, v) {
    var d = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value');
    if (d && d.set) d.set.call(el, v); else el.value = v;
    el.dispatchEvent(new Event('input', { bubbles: true }));
    el.dispatchEvent(new Event('change', { bubbles: true }));
  }
  function pwdField() {
    var a = document.querySelectorAll('input[type=password]');
    for (var i = 0; i < a.length; i++) if (vis(a[i])) return a[i];
    return null;
  }
  function userField() {
    var a = document.querySelectorAll('input');
    for (var i = 0; i < a.length; i++) {
      var t = (a[i].type || 'text').toLowerCase();
      if ((t === 'text' || t === 'email') && vis(a[i])) return a[i];
    }
    return null;
  }
  function errText() {
    var s = document.querySelectorAll('.v-snack__content,.v-snack__wrapper,.v-alert,[role=alert],.toast,.snackbar');
    for (var i = 0; i < s.length; i++) {
      if (vis(s[i])) {
        var t = (s[i].innerText || '').trim();
        if (t) return t.slice(0, 160);
      }
    }
    return '';
  }
  function openMenu() {
    var c = document.querySelectorAll('button, i, span, .v-icon');
    for (var k = 0; k < c.length; k++) {
      var e = c[k];
      var cls = (e.className && e.className.baseVal !== undefined ? e.className.baseVal : e.className) || '';
      var isMenu = /mdi-menu\b|hamburger|nav-icon/.test(cls) ||
        (e.children.length === 0 && (e.textContent || '').trim() === 'menu');
      if (isMenu && vis(e)) {
        (e.closest('button') || e).click();
        return true;
      }
    }
    return false;
  }
  function findItem(label) {
    var want = norm(label);
    var root = document.querySelector('.v-navigation-drawer, nav, [class*=drawer], [class*=sidebar]') || document.body;
    var all = root.querySelectorAll('*');
    for (var i = 0; i < all.length; i++) {
      var el = all[i];
      if (el.children.length > 6) continue;
      var raw = el.innerText || el.textContent || '';
      if (raw.length > label.length + 60) continue;
      var lines = raw.split('\n');
      var hit = false;
      for (var j = 0; j < lines.length; j++) if (norm(lines[j]) === want) { hit = true; break; }
      if (hit && vis(el)) return el;
    }
    return null;
  }

  window.__prems = {
    state: function () {
      var p = pwdField();
      var t = txt();
      return JSON.stringify({
        login: !!p,
        app: !p && /dashboard|certificate|notifications/i.test(t),
        err: errText()
      });
    },

    login: function (u, p) {
      var uf = userField(), pf = pwdField();
      if (!uf || !pf) return JSON.stringify({ ok: false });
      setVal(uf, u);
      setVal(pf, p);
      setTimeout(function () {
        var bs = document.querySelectorAll('button');
        for (var i = 0; i < bs.length; i++) {
          if (/^\s*login\s*$/i.test(bs[i].innerText || '')) { bs[i].click(); return; }
        }
      }, 200);
      return JSON.stringify({ ok: true });
    },

    dashboard: function () {
      var t = txt();
      var labels = ['Active', 'Reserved', 'For Sale', 'Pending', 'Surrendered', 'Retired', 'Expired'];
      var stats = {}, n = 0;
      labels.forEach(function (l) {
        var m = t.match(new RegExp(l + '\\s*:\\s*([\\d,]+)', 'i'));
        if (m) { stats[l] = m[1]; n++; }
      });
      var rm = t.match(/Compliance Year\s*(\d{4})\s*:\s*([\d,]+)/i);
      var ex = '';
      var i = t.search(/Expiring Renewable Energy Certificates?/i);
      if (i >= 0) {
        var lines = t.slice(i).split('\n').map(function (s) { return s.trim(); })
          .filter(function (s) { return s.length > 0; }).slice(1, 3);
        ex = lines.join(' | ').slice(0, 160);
      }
      var b = document.querySelector('.v-badge__badge');
      return JSON.stringify({
        found: n >= 3,
        stats: stats,
        retireYear: rm ? rm[1] : '',
        retireNum: rm ? rm[2] : '',
        expiring: ex,
        bell: b ? (b.innerText || '').trim() : ''
      });
    },

    menu: function (path) {
      var idx = 0;
      function attempt(label, tries) {
        var el = findItem(label);
        if (el) {
          el.click();
          idx++;
          setTimeout(step, 550);
        } else if (tries < 6) {
          if (tries === 0) openMenu();
          setTimeout(function () { attempt(label, tries + 1); }, 450);
        }
      }
      function step() {
        if (idx >= path.length) return;
        attempt(path[idx], 0);
      }
      step();
      return JSON.stringify({ ok: true });
    },

    table: function () {
      var t = document.querySelector('table');
      if (!t) return JSON.stringify({ ok: false });
      var heads = [].map.call(t.querySelectorAll('thead th'), function (h) { return (h.innerText || '').trim(); });
      var rows = [].map.call(t.querySelectorAll('tbody tr'), function (tr) {
        return [].map.call(tr.querySelectorAll('td'), function (td) { return (td.innerText || '').trim(); });
      }).filter(function (r) { return r.length > 1; });
      var m = txt().match(/Total:\s*([\d,]+)/i);
      return JSON.stringify({ ok: true, heads: heads, rows: rows, total: m ? m[1] : '' });
    },

    page: function (dir) {
      var re = dir > 0 ? /next|chevron-right|keyboard_arrow_right|chevron_right/i
                       : /prev|chevron-left|keyboard_arrow_left|chevron_left/i;
      var bad = /last|first|page-last|page-first/i;
      var bs = document.querySelectorAll('button');
      for (var i = 0; i < bs.length; i++) {
        var b = bs[i];
        if (!vis(b) || b.disabled) continue;
        var h = (b.getAttribute('aria-label') || '') + ' ' + b.innerHTML;
        if (re.test(h) && !bad.test(h)) { b.click(); return JSON.stringify({ r: 'ok' }); }
      }
      return JSON.stringify({ r: 'nf' });
    }
  };
})();
