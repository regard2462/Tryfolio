/* ============================================================
   app.js - navigation of the financial knowledge area in Tryfolio.
   A stack of views, no tabs and no back arrow in the header.
   Appearance and language come from the portfolio app (URL parameters,
   later via window.setzeTheme). The phone's back gesture goes back one
   level via window.appBack; at the beginning of the stack the
   portfolio app closes the area.
   Forward, the new level slides from the right over the previous one.
   Swiping from left to right goes back one level: the page follows the
   finger to the right, the previous one lies below it and comes along
   slightly offset from the left. On the start page a swipe down closes
   the area; the portfolio app handles that, for which the page reports
   its state via Tryfolio.zustand().
   ============================================================ */
(function () {
  'use strict';
  var el = K.el;
  var App = {};
  window.App = App;

  var stapel = [];               // [{ansicht, par, scroll, knoten}]
  var buehne;

  /* ---------- Parameters of the portfolio app ---------- */
  function parameter() {
    var p = {};
    String(location.search || '').replace(/^\?/, '').split('&').forEach(function (t) {
      if (!t) return;
      var i = t.indexOf('=');
      p[decodeURIComponent(i < 0 ? t : t.slice(0, i))] = decodeURIComponent(i < 0 ? '' : t.slice(i + 1));
    });
    return p;
  }
  var par0 = parameter();
  // On Windows and Linux the portfolio app opens the area in the browser (umgebung=browser)
  var imBrowser = par0.umgebung === 'browser';
  App.lang = K.lang;

  // Appearance of the portfolio app: light, sepia or (otherwise) dark
  function themaName(t) { return t === 'hell' ? 'hell' : t === 'sepia' ? 'sepia' : 'dunkel'; }

  window.setzeTheme = function (t) {
    fertigSofort();
    document.documentElement.setAttribute('data-theme', themaName(t));
    if (window.Viz) Viz.farbenNeu();
    // Cached deeper levels still carry the old colours: rebuild when going back
    stapel.forEach(function (s) { delete s.knoten; });
    if (buehne) zeichnen(true);
  };

  /* ---------- State for the portfolio app ---------- */
  var gemeldet = '';
  function melden() {
    var tiefe = stapel.length, oben = (window.scrollY || 0) <= 0, blatt = !!K.blattOffen;
    var z = tiefe + '|' + oben + '|' + blatt;
    if (z === gemeldet) return;
    gemeldet = z;
    try { if (window.Tryfolio && Tryfolio.zustand) Tryfolio.zustand(tiefe, oben, blatt); } catch (e) {}
  }
  App.melden = melden;
  window.addEventListener('scroll', melden, { passive: true });

  /* ---------- Navigation ---------- */
  var wartet = null;             // Wechsel, der ohne Animationen kurz auf die sichtbare Hervorhebung wartet

  App.gehe = function (ansicht, par, ersetzen) {
    par = par || {};
    if (wartet) { clearTimeout(wartet); wartet = null; }
    fertigSofort();
    if (K.blattOffen) K.blattZu();
    var alt = buehne.firstChild;
    // If animations are switched off, the tapped row stays light for a moment
    if (bewegungAus() && alt && alt.querySelector && alt.querySelector('.gedrueckt')) {
      wartet = setTimeout(function () { wartet = null; wechseln(ansicht, par, ersetzen, false); }, 120);
      return;
    }
    wechseln(ansicht, par, ersetzen, !bewegungAus());
  };

  function wechseln(ansicht, par, ersetzen, gleitend) {
    var aktuell = stapel[stapel.length - 1];
    var altKnoten = buehne.firstChild, altScroll = window.scrollY;
    if (aktuell) aktuell.scroll = altScroll;
    if (ersetzen && stapel.length) stapel.pop();
    stapel.push({ ansicht: ansicht, par: par });
    if (imBrowser && !ersetzen) { try { history.pushState({ tiefe: stapel.length }, ''); } catch (e) {} }
    if (!altKnoten || !gleitend) { zeichnen(); return; }
    // The previous level stays as the underlay (with the tapped row), the new one slides
    // over it from the right
    unterlage = unterlageMit(altKnoten, altScroll);
    zeichnen();
    gleiten(window.innerWidth, 0, unterlageWeg);
  }

  /**
   * On to the next lesson: a new level, back leads to the lesson before, also across the topic boundary.
   */
  App.weiter = function (id) {
    App.gehe('lektion', { id: id });
  };

  /** true if something was closed or one level was gone back. The page slides out to the right. */
  App.zurueck = function () {
    if (K.blattOffen) { K.blattZu(); melden(); return true; }
    if (wartet) { clearTimeout(wartet); wartet = null; return true; }  // der angetippte Wechsel faellt aus
    if (stapel.length < 2) return false;
    if (auslauf || (wisch && wisch.art === 'zurueck')) return true;   // eine Wischgeste laeuft oder laeuft aus
    fertigSofort();
    if (bewegungAus()) { stapel.pop(); zeichnen(); return true; }
    unterlage = unterlageAufbauen();
    gleiten(0, window.innerWidth, zurueckAbschliessen);
    return true;
  };
  window.appBack = App.zurueck;

  /* ---------- In the browser: the browser's back (also the mouse button) and Escape go back one level ---------- */
  if (imBrowser) {
    window.addEventListener('popstate', function () { App.zurueck(); });
    document.addEventListener('keydown', function (ev) {
      if (ev.key === 'Escape' && App.zurueck()) ev.preventDefault();
    });
  }

  App.neuZeichnen = function () { zeichnen(true); };
  App.scrollHoch = function () { window.scrollTo(0, 0); };

  /** Builds the view of a stack entry (without attaching it). */
  function bauen(s) {
    var fn = Ansichten[s.ansicht];
    try {
      return fn ? fn(s.par) : el('div', { class: 'leer', text: K.t('Diese Seite gibt es nicht.') });
    } catch (e) {
      console.error(e);
      return el('div', { class: 'leer', text: K.t('Beim Aufbau ist etwas schiefgegangen.') });
    }
  }

  function zeichnen(behalteScroll) {
    var s = stapel[stapel.length - 1];
    if (!s) { stapel = [{ ansicht: 'start', par: {} }]; s = stapel[0]; }
    var y = window.scrollY;
    // The views of deeper levels are preserved (inputs, expanded boxes, scroll position)
    var alt = buehne.firstChild;
    if (alt) buehne.removeChild(alt);
    // Euros, unless a calculator follows the display currency (the werkzeug view sets this itself when building)
    var werk = s.ansicht === 'werkzeug' && window.Werkzeuge && Werkzeuge.liste[s.par && s.par.id];
    K.wzSetzen(!!werk && Werkzeuge.folgtAnzeigewaehrung(werk));
    if (behalteScroll || !s.knoten) s.knoten = bauen(s);
    buehne.appendChild(s.knoten);
    if (behalteScroll) window.scrollTo(0, y);
    else if (s.scroll !== undefined) { var sc = s.scroll; window.scrollTo(0, sc); setTimeout(function () { window.scrollTo(0, sc); melden(); }, 0); delete s.scroll; }
    else window.scrollTo(0, 0);
    melden();
  }

  /* ---------- Helpers for views ---------- */
  App.modul = function (id) {
    return (window.KURS && KURS.module || []).filter(function (m) { return m.id === id; })[0];
  };

  App.lektionStelle = function (id) {
    var mm = window.KURS && KURS.module || [];
    for (var i = 0; i < mm.length; i++) {
      var ls = mm[i].lektionen || [];
      for (var j = 0; j < ls.length; j++) {
        if (ls[j].id === id) {
          var naechste = ls[j + 1] || (mm[i + 1] && mm[i + 1].lektionen && mm[i + 1].lektionen[0]) || null;
          var naechstesModul = ls[j + 1] ? null : (mm[i + 1] || null);
          return { m: mm[i], l: ls[j], i: j, naechste: naechste, naechstesModul: naechstesModul };
        }
      }
    }
    return null;
  };

  /** Glossary entry for a reference: exact, as part of a word, then via word stems (inflected forms). */
  App.begriffFinden = function (begriff) {
    var such = String(begriff).toLowerCase().trim();
    var gl = window.GLOSSAR || [];
    var endungen = K.en ? /(ies|es|s|ed|ing)$/ : /(en|em|er|es|e|n|s)$/;
    function staemme(s) {
      return s.toLowerCase().replace(/[^a-z0-9äöüß ]/g, ' ').trim().split(/\s+/).map(function (w) {
        return w.replace(endungen, '');
      });
    }
    function stamm(s) { return staemme(s)[0] || ''; }
    var g = gl.filter(function (x) { return x.begriff.toLowerCase() === such; })[0];
    // Other common spellings and short forms of an entry (field alias)
    if (!g) g = gl.filter(function (x) { return (x.alias || []).some(function (a) { return String(a).toLowerCase() === such; }); })[0];
    if (!g) g = gl.filter(function (x) {
      var b = x.begriff.toLowerCase();
      return b.indexOf(such) >= 0 || such.indexOf(b) >= 0;
    })[0];
    // Inflected forms („narrativen Fehlschluss“, narrative fallacy): all word stems must match
    if (!g) {
      var alle = staemme(such).join(' ');
      if (alle.length >= 5) g = gl.filter(function (x) { return staemme(x.begriff).join(' ') === alle; })[0];
    }
    if (!g) {
      var st = stamm(such);
      if (st.length >= 5) g = gl.filter(function (x) { return stamm(x.begriff).indexOf(st) === 0 || st.indexOf(stamm(x.begriff)) === 0; })[0];
    }
    return g || null;
  };

  App.begriffZeigen = function (begriff) {
    var g = App.begriffFinden(begriff);
    if (!g) { K.hinweis(K.t('Kein Glossareintrag zu „{0}“.', begriff)); return; }
    var gl0 = window.GLOSSAR || [];
    var b = el('div');
    b.appendChild(el('h2', { style: 'font-size:22px;margin-bottom:8px', text: g.begriff }));
    if (g.land === 'de' && K.fremdeRegion()) b.appendChild(el('span', { class: 'marke', style: 'margin:0 0 8px;display:inline-block', text: K.t('Deutschland') }));
    else if (g.land === 'us') b.appendChild(el('span', { class: 'marke', style: 'margin:0 0 8px;display:inline-block', text: K.t('USA') }));
    b.appendChild(el('div', { class: 'inhalt', style: 'font-size:16px', html: Mark.block(g.text) }));
    // See also: every term with its own entry is tappable and opens it in this window
    if (g.siehe) {
      var sa = el('div', { class: 'siehe-auch' });
      sa.appendChild(el('span', { class: 'still', text: K.t('Siehe auch: ').trim() }));
      [].concat(g.siehe).forEach(function (n) {
        if (App.begriffFinden(n)) {
          var sk = el('button', { class: 'marke', text: n });
          sk.addEventListener('click', function () { App.begriffZeigen(n); });
          sa.appendChild(sk);
        } else sa.appendChild(el('span', { class: 'marke', text: n }));
      });
      b.appendChild(sa);
    }
    // Further lessons in which the term occurs (without the one currently open): the explanation there in context
    var gesucht = g.begriff.toLowerCase();
    var gi = gl0.indexOf(g);
    var offen = stapel.length ? stapel[stapel.length - 1] : null;
    var offeneId = offen && offen.ansicht === 'lektion' && offen.par ? offen.par.id : '';
    var weitere = (window.SUCHINDEX || []).map(function (x) {
      var n = ((x.w || '').toLowerCase().split(gesucht).length - 1) + (x.t.toLowerCase().indexOf(gesucht) >= 0 ? 3 : 0);
      // Field g: glossary terms that occur anywhere in the full lesson text
      if (gi >= 0 && x.g && x.g.indexOf(gi) >= 0) n += 1;
      return { x: x, n: n };
    }).filter(function (r) { return r.n > 0 && r.x.id !== offeneId; }).sort(function (a, c) { return c.n - a.n; }).slice(0, 4);
    if (weitere.length) {
      var wl = el('div', { class: 'weitere-lektionen' });
      wl.appendChild(el('div', { class: 'still', text: K.t('Weitere Lektionen zu diesem Begriff') }));
      weitere.forEach(function (r) {
        var wk = el('button', { class: 'inhalt-sprung', text: r.x.t });
        wk.addEventListener('click', function () { K.blattZu(); melden(); App.gehe('lektion', { id: r.x.id }); });
        wl.appendChild(wk);
      });
      b.appendChild(wl);
    }
    var zu = el('button', { class: 'knopf haupt breit', style: 'margin-top:16px', text: K.t('Schließen') });
    zu.addEventListener('click', function () { K.blattZu(); melden(); });
    b.appendChild(zu);
    K.blatt(b);
    melden();
  };

  /* ---------- Swiping from left to right: back one level ---------- */
  var wisch = null;          // laufende Geste
  var unterlage = null;      // die vorherige Ebene, unter der aktuellen
  var auslauf = null;        // laufende Animation nach dem Loslassen
  var VERSATZ = 0.3;         // wie weit die vorherige Ebene links versetzt beginnt (Anteil der Breite)

  /** Elements that need horizontal movements themselves: charts (reading values), sliders, wide tables. */
  function eigeneWaagerechte(ziel) {
    if (!ziel || !ziel.closest) return false;
    // Only what does something horizontally itself: charts with value display while dragging, sliders, wide tables
    if (ziel.closest('svg.zieht, input[type="range"]')) return true;
    var t = ziel.closest('.tab-huelle');
    return !!(t && t.scrollWidth > t.clientWidth + 2 && !t.classList.contains('stapel'));
  }

  /** Places [knoten] (a level, scrolled by [scroll]) as a fixed underlay below the stage. */
  function unterlageMit(knoten, scroll) {
    var u = el('div', { class: 'unterlage' });
    var innen = el('div', { class: 'unterlage-buehne' });
    innen.style.transform = 'translateY(' + (-(scroll || 0)) + 'px)';
    innen.appendChild(knoten);
    u.appendChild(innen);
    u.appendChild(el('div', { class: 'unterlage-schatten' }));
    document.body.appendChild(u);
    // The current level now lies above the underlay and casts a shadow on it
    document.body.classList.add('wischt');
    return u;
  }

  /** The previous level as an underlay, for the way back. */
  function unterlageAufbauen() {
    var vorher = stapel[stapel.length - 2];
    if (!vorher) return null;
    if (!vorher.knoten) vorher.knoten = bauen(vorher);
    return unterlageMit(vorher.knoten, vorher.scroll);
  }

  function unterlageWeg() {
    buehne.style.transform = '';
    if (unterlage && unterlage.parentNode) unterlage.parentNode.removeChild(unterlage);
    unterlage = null;
    document.body.classList.remove('wischt');
    // No highlight stays stuck on the level being left
    var alt = stapel[stapel.length - 2];
    if (alt && alt.knoten) [].forEach.call(alt.knoten.querySelectorAll('.gedrueckt'), function (x) { x.classList.remove('gedrueckt'); });
    melden();
  }

  /** End of the way back: the previous level moves from the underlay back onto the stage. */
  function zurueckAbschliessen() {
    buehne.style.transform = '';
    var vorher = stapel[stapel.length - 2];
    var y = vorher ? (vorher.scroll || 0) : 0;
    if (vorher) delete vorher.scroll;
    stapel.pop();
    var alt = buehne.firstChild;
    if (alt) buehne.removeChild(alt);
    if (vorher && vorher.knoten) buehne.appendChild(vorher.knoten);
    window.scrollTo(0, y);
    if (unterlage && unterlage.parentNode) unterlage.parentNode.removeChild(unterlage);
    unterlage = null;
    document.body.classList.remove('wischt');
    melden();
  }

  /* ---------- Transitions without a finger (tap, back button) ---------- */
  var DAUER = 320;                          // ms, wie die Blaetter der Depot-App
  var KURVE = 'cubic-bezier(.2,0,0,1)';     // schnell los, sanft zur Ruhe
  var uebergang = null;                     // laufender Uebergang: { ende }

  function bewegungAus() {
    return !!(window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)').matches);
  }

  /** The stage slides from [von] to [nach] (0 = in its place, width = all the way right), then [fertig]. */
  function gleiten(von, nach, fertig) {
    versetzen(von);
    void buehne.offsetWidth;                // Ausgangslage festschreiben, sonst gibt es keinen Uebergang
    var t = 'transform ' + DAUER + 'ms ' + KURVE;
    buehne.style.transition = t;
    if (unterlage) {
      unterlage.style.transition = t;
      unterlage.lastChild.style.transition = 'opacity ' + DAUER + 'ms ' + KURVE;
    }
    versetzen(nach);
    var zeit = setTimeout(ende, DAUER + 40);
    function ende() {
      if (!uebergang || uebergang.ende !== ende) return;
      clearTimeout(zeit);
      uebergang = null;
      buehne.style.transition = '';
      if (unterlage) { unterlage.style.transition = ''; unterlage.lastChild.style.transition = ''; }
      fertig();
    }
    uebergang = { ende: ende };
  }

  /** Bring a running transition to its target immediately (new navigation, theme change). */
  function fertigSofort() { if (uebergang) uebergang.ende(); }

  /** Current level by dx to the right; the underlay follows proportionally from the left and gets lighter. */
  function versetzen(dx) {
    var w = window.innerWidth;
    buehne.style.transform = dx > 0 ? 'translate3d(' + dx + 'px,0,0)' : '';
    if (unterlage) {
      var f = Math.max(0, Math.min(1, dx / w));
      unterlage.style.transform = 'translate3d(' + (-(1 - f) * w * VERSATZ) + 'px,0,0)';
      unterlage.lastChild.style.opacity = String(0.4 * (1 - f));
    }
  }

  /**
   * Soft run-out after release: starts with the finger velocity v0 (px/ms) and decelerates
   * without overshoot (critically damped spring) until the page is at its target.
   */
  function auslaufen(von, nach, v0, fertig) {
    var w = window.innerWidth, om = 20;          // Eigenkreisfrequenz in 1/s
    var A = von - nach, B = v0 * 1000 + om * A, t0 = 0;
    function schritt(jetzt) {
      if (!t0) t0 = jetzt;
      var t = (jetzt - t0) / 1000;
      var x = (A + B * t) * Math.exp(-om * t);
      if (t > 0.04 && Math.abs(x) < 0.6) { auslauf = null; versetzen(nach); fertig(); return; }
      versetzen(Math.max(0, Math.min(w, nach + x)));
      auslauf = requestAnimationFrame(schritt);
    }
    auslauf = requestAnimationFrame(schritt);
  }

  function wischEnde(zurueck, v0) {
    var w = window.innerWidth;
    auslaufen(wisch0, zurueck ? w : 0, v0 || 0, function () {
      if (zurueck) { zurueckAbschliessen(); return; }
      buehne.style.transform = '';
      if (unterlage && unterlage.parentNode) unterlage.parentNode.removeChild(unterlage);
      unterlage = null;
      document.body.classList.remove('wischt');
      melden();
    });
  }
  var wisch0 = 0;            // Stand der Seite beim Loslassen

  function wischAn() {
    document.addEventListener('touchstart', function (ev) {
      wisch = null;
      if (ev.touches.length !== 1 || K.blattOffen || stapel.length < 2 || unterlage || auslauf || uebergang) return;
      if (eigeneWaagerechte(ev.target)) return;
      var p = ev.touches[0];
      wisch = { x0: p.clientX, y0: p.clientY, art: 'offen', dx: 0, vx: 0, tl: performance.now(), xl: p.clientX };
    }, { passive: true });

    document.addEventListener('touchmove', function (ev) {
      if (!wisch || ev.touches.length !== 1) return;
      var p = ev.touches[0];
      var dx = p.clientX - wisch.x0, dy = p.clientY - wisch.y0;
      if (wisch.art === 'offen') {
        if (Math.abs(dy) > 8 && Math.abs(dy) >= Math.abs(dx)) { wisch = null; return; }
        // From right to left does nothing
        if (dx < -8) { wisch = null; return; }
        if (dx > 8 && dx > Math.abs(dy) * 1.2) {
          if (!ev.cancelable) { wisch = null; return; }
          wisch.art = 'zurueck';
          wisch.x0 = p.clientX - 1;      // ab hier folgt die Seite dem Finger ohne Sprung
          unterlage = unterlageAufbauen();
          if (!unterlage) { wisch = null; return; }
          dx = 1;
        } else return;
      }
      ev.preventDefault();
      var jetzt = performance.now();
      if (jetzt > wisch.tl) {
        // smoothed velocity in px/ms
        var v = (p.clientX - wisch.xl) / (jetzt - wisch.tl);
        wisch.vx = wisch.vx * 0.4 + v * 0.6;
        wisch.tl = jetzt; wisch.xl = p.clientX;
      }
      wisch.dx = Math.max(0, dx);
      versetzen(wisch.dx);
    }, { passive: false });

    function loslassen() {
      if (!wisch || wisch.art !== 'zurueck') { wisch = null; return; }
      var w = window.innerWidth;
      // If the last movement was long ago, the velocity no longer counts
      var v = performance.now() - wisch.tl > 80 ? 0 : wisch.vx;
      var zurueck = wisch.dx > w * 0.25 || (v > 0.35 && wisch.dx > 24);
      wisch0 = wisch.dx;
      wisch = null;
      wischEnde(zurueck, zurueck ? Math.max(v, 0) : Math.min(v, 0));
    }
    document.addEventListener('touchend', loslassen, { passive: true });
    document.addEventListener('touchcancel', function () {
      if (wisch && wisch.art === 'zurueck') { wisch0 = wisch.dx; wisch = null; wischEnde(false, 0); } else wisch = null;
    }, { passive: true });
  }

  /* ---------- Feedback on tap ---------- */
  // Tappable things light up, as in the portfolio app: immediately after a short hold, on a quick tap
  // for a moment after release. Scrolling or swiping takes the highlight back.
  var TIPPBAR = 'button, a, summary, [role="button"], .zeile, .treffer, .karte.klick, .marke.klick';
  function tippAn() {
    var ziel = null, an = false, x0 = 0, y0 = 0, seit = 0, verzug = null;
    function zeigen() { if (ziel) { ziel.classList.add('gedrueckt'); an = true; seit = performance.now(); } }
    // If after the tap the row lies on the underlay (the new level is just sliding over it),
    // it stays highlighted until the transition is finished (unterlageWeg then takes it back)
    function aus(z, nach) { setTimeout(function () { if (z.closest && z.closest('.unterlage')) return; z.classList.remove('gedrueckt'); }, nach); }
    document.addEventListener('touchstart', function (ev) {
      clearTimeout(verzug);
      if (ziel && an) ziel.classList.remove('gedrueckt');
      ziel = null; an = false;
      if (ev.touches.length !== 1) return;
      var t = ev.target.closest && ev.target.closest(TIPPBAR);
      if (!t || t.disabled || t.getAttribute('aria-disabled') === 'true') return;
      ziel = t;
      x0 = ev.touches[0].clientX; y0 = ev.touches[0].clientY;
      verzug = setTimeout(zeigen, 70);
    }, { passive: true });
    document.addEventListener('touchmove', function (ev) {
      if (!ziel) return;
      var p = ev.touches[0];
      if (Math.abs(p.clientX - x0) > 10 || Math.abs(p.clientY - y0) > 10) {
        clearTimeout(verzug);
        if (an) ziel.classList.remove('gedrueckt');
        ziel = null; an = false;
      }
    }, { passive: true });
    document.addEventListener('touchend', function () {
      if (!ziel) return;
      clearTimeout(verzug);
      var z = ziel;
      if (!an) { zeigen(); aus(z, 140); }
      else aus(z, Math.max(0, 110 - (performance.now() - seit)));
      ziel = null; an = false;
    }, { passive: true });
    document.addEventListener('touchcancel', function () {
      clearTimeout(verzug);
      if (ziel && an) ziel.classList.remove('gedrueckt');
      ziel = null; an = false;
    }, { passive: true });
  }

  /* ---------- Swipe the sheet away downward ---------- */
  function blattWischAn() {
    var b = document.getElementById('blatt'), inhalt = document.getElementById('blattInhalt');
    var g = null;
    b.addEventListener('touchstart', function (ev) {
      g = null;
      if (ev.touches.length !== 1 || inhalt.scrollTop > 0) return;
      g = { y0: ev.touches[0].clientY, x0: ev.touches[0].clientX, dy: 0, art: 'offen', tl: Date.now(), yl: ev.touches[0].clientY, vy: 0 };
    }, { passive: true });
    b.addEventListener('touchmove', function (ev) {
      if (!g) return;
      var p = ev.touches[0], dy = p.clientY - g.y0, dx = p.clientX - g.x0;
      if (g.art === 'offen') {
        if (Math.abs(dx) > 8 && Math.abs(dx) > Math.abs(dy)) { g = null; return; }
        if (dy < -8) { g = null; return; }
        if (dy > 8 && inhalt.scrollTop <= 0 && ev.cancelable) g.art = 'zu'; else return;
      }
      ev.preventDefault();
      var jetzt = Date.now();
      if (jetzt > g.tl) { g.vy = (p.clientY - g.yl) / (jetzt - g.tl); g.tl = jetzt; g.yl = p.clientY; }
      g.dy = Math.max(0, dy);
      inhalt.style.animation = 'none';
      inhalt.style.transition = 'none';
      inhalt.style.transform = 'translateY(' + g.dy + 'px)';
    }, { passive: false });
    function los() {
      if (!g || g.art !== 'zu') { g = null; return; }
      var zu = g.dy > inhalt.offsetHeight * 0.25 || (g.vy > 0.5 && g.dy > 24);
      g = null;
      inhalt.style.transition = 'transform .2s ease-out';
      inhalt.style.transform = zu ? 'translateY(100%)' : '';
      setTimeout(function () {
        inhalt.style.transition = ''; inhalt.style.transform = ''; inhalt.style.animation = '';
        if (zu) { K.blattZu(); melden(); }
      }, 210);
    }
    b.addEventListener('touchend', los, { passive: true });
    b.addEventListener('touchcancel', los, { passive: true });
  }

  /* ---------- Start ---------- */
  function daten(datei, ziel) {
    return K.hole(K.daten(datei)).then(function (d) { if (d) window[ziel] = d; return d; });
  }

  function los() {
    buehne = document.getElementById('buehne');

    document.documentElement.setAttribute('data-theme', themaName(par0.theme));
    document.documentElement.setAttribute('lang', K.lang);
    document.getElementById('suchKnopf').setAttribute('aria-label', K.t('Suchen'));
    var laedt = buehne.querySelector('.leer');
    if (laedt) laedt.textContent = K.t('wird geladen …');

    document.getElementById('suchKnopf').addEventListener('click', function () { App.gehe('suche'); });
    document.getElementById('blatt').addEventListener('click', function (ev) {
      if (ev.target.id === 'blatt') { K.blattZu(); melden(); }
    });
    document.body.addEventListener('click', function (ev) {
      var a = ev.target.closest && ev.target.closest('a.gl');
      if (a) { ev.preventDefault(); App.begriffZeigen(a.getAttribute('data-begriff')); }
      // Source links: app or window shows the source, otherwise it stays a normal link
      var q = ev.target.closest && ev.target.closest('a.quelle');
      if (q && K.quelleOeffnen(q.getAttribute('href'), q.getAttribute('data-titel') || '')) ev.preventDefault();
    });
    wischAn();
    blattWischAn();
    tippAn();

    var laden = [
      daten('kurs.json', 'KURS'),
      daten('glossar.json', 'GLOSSAR'),
      daten('formeln.json', 'FORMELN'),
      daten('chronik.json', 'CHRONIK'),
      daten('reihen.json', 'REIHEN'),
      daten('merksaetze.json', 'MERKSAETZE'),
      daten('fehler.json', 'FEHLER'),
      daten('suchindex.json', 'SUCHINDEX'),
      // Tax values per year from the app (calculators only render afterwards, so that tariff, allowance and base interest rate are correct)
      R.laden(),
      // Adapted lessons per region (one file for both languages)
      K.region ? K.hole('data/regional.json').then(function (d) { if (d) window.REGIONAL = d; return d; }) : Promise.resolve(null)
    ];

    Promise.all(laden).then(function () {
      if (!window.KURS) window.KURS = { module: [] };
      K.regionAnwenden();
      stapel = [{ ansicht: 'start', par: {} }];
      zeichnen();
    }).catch(function (e) {
      console.error(e);
      buehne.innerHTML = '';
      buehne.appendChild(el('div', { class: 'leer', text: K.t('Die Inhalte konnten nicht geladen werden.') }));
    });
  }

  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', los);
  else los();
})();
