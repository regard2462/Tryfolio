/* ============================================================
   kern.js - state, storage, formatting, small helpers
   ============================================================ */
(function () {
  'use strict';

  var K = {};
  window.K = K;

  /* ---------- Language ----------
     The portfolio app passes the language as a URL parameter. English loads its own data files
     (data/en/...) and takes the UI texts from window.TEXTE_EN (js/texte-en.js).
     The key is in each case the German text; {0}, {1} ... are placeholders for values. */
  K.lang = /(^|[?&])lang=en(&|$)/.test(String(location.search || '').replace(/^\?/, '')) ? 'en' : 'de';
  K.en = K.lang === 'en';
  // Language of the page for hyphenation (hyphens:auto hyphenates by the rules of this language)
  if (typeof document !== 'undefined') document.documentElement.lang = K.lang;
  K.fehlend = {};   // englische Texte, die beim Aufruf fehlten (nur zum Pruefen)

  K.t = function (s) {
    var r = s;
    if (K.en) {
      var tab = window.TEXTE_EN || {};
      if (Object.prototype.hasOwnProperty.call(tab, s)) r = tab[s];
      else K.fehlend[s] = (K.fehlend[s] || 0) + 1;
    }
    // Labels with a euro sign ("Einstiegskurs (€)") name the display currency's symbol in calculators that use it
    if (K.wz && K.wz !== '€' && String(r).indexOf('€') >= 0) r = String(r).split('€').join(K.wz);
    if (arguments.length < 2) return r;
    var a = arguments;
    return String(r).replace(/\{(\d+)\}/g, function (m, i) {
      var v = a[parseInt(i, 10) + 1];
      return v === undefined ? m : String(v);
    });
  };

  /* ---------- Currency ----------
     The portfolio app passes the display currency (waehrung=CHF) and the country's home currency (heim=CHF).
     Calculators not tied to German law show the symbol of the display currency (K.wz); lessons and the
     German calculators stay in euros. Only the symbol is swapped, nothing is converted. */
  function urlWert(name) {
    var m = String(location.search || '').match(new RegExp('(^|[?&])' + name + '=([A-Za-z]{3})(&|$)'));
    return m ? m[2].toUpperCase() : '';
  }
  var ZEICHEN = { EUR: '€', USD: '$', GBP: '£', JPY: '¥', INR: '₹', KRW: '₩' };
  var NAMEN_DE = { EUR: 'Euro', USD: 'Dollar', CHF: 'Franken', GBP: 'Pfund', JPY: 'Yen' };
  var NAMEN_EN = { EUR: 'euro', USD: 'dollar', CHF: 'Swiss franc', GBP: 'pound', JPY: 'yen' };
  K.waehrung = urlWert('waehrung') || 'EUR';
  K.heimat = urlWert('heim') || K.waehrung;
  K.zeichenVon = function (code) { return ZEICHEN[code] || code; };
  /** Name for "{0}-Anleger" ({0} investor): euro, dollar, franc ..., otherwise the currency code. */
  K.waehrungsName = function (code) { return (K.en ? NAMEN_EN : NAMEN_DE)[code] || code; };
  K.wzNutzer = K.zeichenVon(K.waehrung);
  /** Symbol that calculators and K.eur are currently using: '€' except in calculators that follow the display currency. */
  K.wz = '€';
  K.wzSetzen = function (folgtAnzeige) { K.wz = folgtAnzeige ? K.wzNutzer : '€'; };

  /** Path of a data file in the chosen language: "kurs.json" -> "data/kurs.json" or "data/en/kurs.json". */
  K.daten = function (datei) { return 'data/' + (K.en ? 'en/' : '') + datei; };

  /* ---------- Region ----------
     The portfolio app passes the user's country (region=us). Where German rules do not apply there (taxes,
     retirement provision, loans), there are adapted lessons under data/<region>/lektionen or
     data/en/<region>/lektionen; data/regional.json says which they are and what is adapted. Every adapted
     lesson says so at the top and shows the German version on request (remembered per lesson). */
  K.region = (String(location.search || '').match(/(^|[?&])region=([a-z]{2})(&|$)/) || [])[2] || '';

  /** Entry from data/regional.json for the app's region, otherwise null. */
  K.regional = function () {
    var r = window.REGIONAL;
    return (K.region && r && r[K.region]) || null;
  };

  /** Details of the adapted version of a lesson in the language ({titel, hinweis}), otherwise null. */
  K.angepasst = function (id) {
    var r = K.regional();
    var e = r && r.lektionen && r.lektionen[id];
    return e ? (e[K.lang] || e.de || null) : null;
  };

  /** Is the app set to a country other than Germany? Then lessons and reference say where they describe Germany. */
  K.fremdeRegion = function () { return !!K.region && K.region !== 'de'; };

  /** Does the lesson (entry from kurs.json, field land) describe Germany without there being an adapted
      version for the region? Adapted lessons already carry their own box (version for the region or German version). */
  K.beschreibtDeutschland = function (l) {
    return !!l && l.land === 'de' && K.fremdeRegion() && !K.angepasst(l.id);
  };

  /** The region's note at the head of a lesson without its own version ({text, verweis}), otherwise null (data/regional.json, kopfhinweise). */
  K.kopfhinweis = function (id) {
    var r = K.regional();
    var e = r && r.kopfhinweise && r.kopfhinweise[id];
    var t = e && (e[K.lang] || e.de);
    return t && !K.angepasst(id) ? { text: t.text, verweis: e.verweis } : null;
  };

  /** Read the German version instead of the adapted one (remembered per lesson). */
  K.original = function (id) { return !!(K.st.original && K.st.original[id]); };
  K.originalSetzen = function (id, an) {
    if (!K.st.original) K.st.original = {};
    if (an) K.st.original[id] = true; else delete K.st.original[id];
    K.sichern();
  };

  /** Path of the lesson: the region's adapted version, if there is one and it has not been deselected. */
  K.lektionPfad = function (id) {
    return K.daten((K.angepasst(id) && !K.original(id) ? K.region + '/' : '') + 'lektionen/' + id + '.json');
  };

  /** Replace titles of topics and lessons in the course index with the adapted ones (once after loading). */
  K.regionAnwenden = function () {
    var r = K.regional();
    if (!r || !window.KURS) return;
    (KURS.module || []).forEach(function (m) {
      var mm = r.module && r.module[m.id];
      var t = mm && (mm[K.lang] || mm.de);
      if (t) ['titel', 'unter', 'beschreibung'].forEach(function (k) { if (t[k]) { m[k + 'Original'] = m[k]; m[k] = t[k]; } });
      (m.lektionen || []).forEach(function (l) {
        var a = K.angepasst(l.id);
        if (a && a.titel) { l.titelOriginal = l.titel; l.titel = a.titel; }
        if (a) l.angepasst = true;
      });
    });
  };

  /* ---------- Storage ---------- */
  var SCHLUESSEL = 'finanzwissen.v1';
  var leer = {
    fertig: {},        // lektionId -> Zeitstempel
    fragen: {},        // lektionId -> {richtig:n, gesamt:n}
    notizen: {},       // lektionId -> Text
    lesezeichen: {},   // lektionId -> true
    zuletzt: null,     // lektionId
    verlauf: [],       // [{id, t}]
    streak: { tage: 0, letzterTag: null, beste: 0 },
    minuten: 0,
    theme: 'dunkel',
    schrift: 0,        // -1,0,1,2
    werkzeugStand: {}, // werkzeugId -> eingaben
    pruefungen: [],    // {t, richtig, gesamt, bereich}
    gesehen: {}        // einmalige Hinweise
  };

  function laden() {
    try {
      var roh = localStorage.getItem(SCHLUESSEL);
      if (!roh) return JSON.parse(JSON.stringify(leer));
      var d = JSON.parse(roh);
      for (var k in leer) if (!(k in d)) d[k] = JSON.parse(JSON.stringify(leer[k]));
      return d;
    } catch (e) {
      return JSON.parse(JSON.stringify(leer));
    }
  }

  K.st = laden();

  // Report progress to the app (widget „Finanzwissen“); without the app it does nothing
  K.meldeFortschritt = function () {
    try { if (window.Tryfolio && Tryfolio.fortschritt) Tryfolio.fortschritt(K.st.zuletzt || '', Object.keys(K.st.fertig || {}).join(',')); } catch (e) {}
  };
  K.meldeFortschritt();

  var speicherTimer = null;
  K.sichern = function () {
    clearTimeout(speicherTimer);
    speicherTimer = setTimeout(function () {
      try { localStorage.setItem(SCHLUESSEL, JSON.stringify(K.st)); } catch (e) {}
    }, 120);
  };

  K.zuruecksetzen = function () {
    K.st = JSON.parse(JSON.stringify(leer));
    try { localStorage.removeItem(SCHLUESSEL); } catch (e) {}
    K.meldeFortschritt();
  };

  /* ---------- Date / streak ---------- */
  K.heuteStr = function () {
    var d = new Date();
    return d.getFullYear() + '-' + ('0' + (d.getMonth() + 1)).slice(-2) + '-' + ('0' + d.getDate()).slice(-2);
  };

  K.streakPflegen = function () {
    var h = K.heuteStr(), s = K.st.streak;
    if (s.letzterTag === h) return;
    var g = new Date(); g.setDate(g.getDate() - 1);
    var gestern = g.getFullYear() + '-' + ('0' + (g.getMonth() + 1)).slice(-2) + '-' + ('0' + g.getDate()).slice(-2);
    s.tage = (s.letzterTag === gestern) ? s.tage + 1 : 1;
    s.letzterTag = h;
    if (s.tage > (s.beste || 0)) s.beste = s.tage;
    K.sichern();
  };

  /* ---------- Formatting ---------- */
  // German "1.234,56", English (British) "1,234.56"
  var nf = function (min, max) {
    try { return new Intl.NumberFormat(K.en ? 'en-GB' : 'de-DE', { minimumFractionDigits: min, maximumFractionDigits: max }); }
    catch (e) { return { format: function (x) { return String(Math.round(x * 100) / 100); } }; }
  };
  var f0 = nf(0, 0), f1 = nf(1, 1), f2 = nf(2, 2);

  K.z = function (x, n) {
    if (x === null || x === undefined || isNaN(x)) return '–';
    if (n === 0) return f0.format(x);
    if (n === 1) return f1.format(x);
    if (n === 2) return f2.format(x);
    return nf(n, n).format(x);
  };

  /** Amount with currency symbol: German "1.234 €", English "€1,234" (minus before the symbol). A symbol of
      several letters (code such as CHF) gets a space in English: "CHF 1,234". */
  function mitWaehrung(x, n, zeichen, nach) {
    if (!K.en) return K.z(x, n) + ' ' + zeichen + (nach ? ' ' + nach : '');
    return (x < 0 ? '-' : '') + zeichen + (zeichen.length > 1 ? ' ' : '') + K.z(Math.abs(x), n) + (nach || '');
  }

  K.eur = function (x, n) {
    if (x === null || x === undefined || isNaN(x)) return '–';
    var abs = Math.abs(x);
    if (n === undefined) n = abs >= 1000 ? 0 : 2;
    return mitWaehrung(x, n, K.wz || '€');
  };

  K.eurKurz = function (x) {
    var a = Math.abs(x), wz = K.wz || '€';
    if (K.en) {
      if (a >= 1e9) return mitWaehrung(x / 1e9, 2, wz, 'bn');
      if (a >= 1e6) return mitWaehrung(x / 1e6, 2, wz, 'm');
      if (a >= 1e4) return mitWaehrung(Math.round(x / 1000), 0, wz, 'k');
      return K.eur(x, 0);
    }
    if (a >= 1e9) return K.z(x / 1e9, 2) + ' Mrd. ' + wz;
    if (a >= 1e6) return K.z(x / 1e6, 2) + ' Mio. ' + wz;
    if (a >= 1e4) return K.z(Math.round(x / 1000), 0) + ' Tsd. ' + wz;
    return K.eur(x, 0);
  };

  K.pro = function (x, n) {
    if (x === null || x === undefined || isNaN(x)) return '–';
    return K.z(x, n === undefined ? 1 : n) + (K.en ? '%' : ' %');
  };

  /**
   * Number (already formatted) with unit. German appends the unit unchanged (the euro sign of the unit becomes
   * the display currency's symbol in calculators that use it). English translates the unit via TEXTE_EN, puts
   * currency symbols before the number (" €" -> "€1,234", " €m" -> "€1.2m") and writes percent without a space ("5.5%").
   */
  K.mitEinheit = function (zahlText, einheit) {
    einheit = einheit || '';
    var wz = K.wz || '€';
    if (!K.en || !einheit) return zahlText + (wz !== '€' ? einheit.split('€').join(wz) : einheit);
    var tab = window.TEXTE_EN || {};
    var e = Object.prototype.hasOwnProperty.call(tab, einheit) ? tab[einheit] : einheit;
    if (wz !== '€') e = String(e).split('€').join(wz);
    var roh = String(e).trim();
    var m = roh.indexOf(wz) === 0 ? [roh, wz, roh.slice(wz.length)] : roh.match(/^([€$£])(.*)$/);
    if (m) {
      var neg = /^[-−]/.test(zahlText);
      return (neg ? '-' : '') + m[1] + (m[1].length > 1 ? ' ' : '') + String(zahlText).replace(/^[-−]/, '') + m[2];
    }
    if (roh === '%') return zahlText + '%';
    return zahlText + e;
  };

  K.vorz = function (x, n) {
    return (x > 0 ? '+' : '') + K.z(x, n === undefined ? 1 : n);
  };

  /* ---------- DOM ---------- */
  K.el = function (tag, attr, kinder) {
    var e = document.createElement(tag);
    if (attr) for (var a in attr) {
      if (a === 'class') e.className = attr[a];
      else if (a === 'html') e.innerHTML = attr[a];
      else if (a === 'text') e.textContent = attr[a];
      else if (a === 'auf') e.addEventListener('click', attr[a]);
      else if (a.slice(0, 2) === 'on') e.addEventListener(a.slice(2), attr[a]);
      else if (attr[a] !== null && attr[a] !== undefined && attr[a] !== false) e.setAttribute(a, attr[a]);
    }
    if (kinder) {
      if (!Array.isArray(kinder)) kinder = [kinder];
      kinder.forEach(function (k) {
        if (k === null || k === undefined || k === false) return;
        e.appendChild(typeof k === 'string' ? document.createTextNode(k) : k);
      });
    }
    return e;
  };

  /* ---------- Sources ---------- */
  // Window of the portfolio app on the computer (parameter fenster=1)
  K.fenster = /(^|[?&])fenster=1(&|$)/.test(String(location.search || '').replace(/^\?/, ''));

  /**
   * Splits a source reference into pieces: {text} for plain text, {text, url} for addresses.
   * Recognised are full links (http/https) and addresses without a scheme (e.g. bls.gov, en.wikipedia.org/wiki/X).
   * An address without a scheme only counts after the start of the text, whitespace, "(" or "/" and without a letter/digit after it.
   * A period and colon at the end do not belong to the address. Works without DOM.
   */
  K.quellenStuecke = function (s) {
    s = String(s === undefined || s === null ? '' : s);
    var re = /(https?:\/\/[^\s,;)\]>"]+)|(^|[\s(\/])((?:www\.)?(?:[a-z0-9-]+\.)+(?:de|com|org|gov|eu|edu|net|int|ch|uk|at)(?:\/[^\s,;)\]]*)?)(?![a-z0-9])/gi;
    var out = [], last = 0, m;
    while ((m = re.exec(s)) !== null) {
      var start = m.index, adr, voll = false;
      if (m[1]) { adr = m[1]; voll = true; }
      else { adr = m[3]; start = m.index + m[2].length; }
      var k = adr.replace(/[.:]+$/, '');
      if (!k) continue;
      if (start > last) out.push({ text: s.slice(last, start) });
      if (voll) {
        var host = k.replace(/^https?:\/\//i, '').split(/[\/?#:]/)[0].replace(/^www\./i, '');
        out.push({ text: host || k, url: k, voll: true });
      } else {
        out.push({ text: k, url: 'https://' + k, voll: false });
      }
      last = start + k.length;
    }
    if (last < s.length) out.push({ text: s.slice(last) });
    return out;
  };

  // Source reference without full links as the title for the source view
  K.quellenTitel = function (s) {
    var t = '';
    K.quellenStuecke(s).forEach(function (p) {
      if (!p.voll) t += p.text;
    });
    return t.replace(/\(\s*\)/g, '').replace(/[\s,;:]+$/, '').trim();
  };

  /**
   * Android shows the source via Tryfolio.quelle in the app, the window on the computer reports it
   * via the console; in the browser and on iOS it stays an ordinary link (returns false).
   */
  K.quelleOeffnen = function (url, titel) {
    if (!/^https?:\/\//i.test(String(url || ''))) return false;
    if (window.Tryfolio && typeof window.Tryfolio.quelle === 'function') {
      try { window.Tryfolio.quelle(url, titel || ''); } catch (e) { }
      return true;
    }
    if (K.fenster) {
      console.log('TRYFOLIO_QUELLE:' + JSON.stringify({ u: url, t: titel || '' }));
      return true;
    }
    return false;
  };

  // Node for a source reference: text and tappable links; with exactly one address everything is a link
  K.quelleKnoten = function (s) {
    s = String(s === undefined || s === null ? '' : s);
    var teile = K.quellenStuecke(s);
    var adressen = teile.filter(function (p) { return !!p.url; });
    var titel = K.quellenTitel(s);
    if (!adressen.length) return [document.createTextNode(s)];
    if (adressen.length === 1) {
      var a = K.el('a', {
        class: 'quelle', href: adressen[0].url, target: '_blank',
        rel: 'noopener noreferrer', 'data-titel': titel, style: 'color:inherit;display:block'
      });
      teile.forEach(function (p) {
        if (p.url) a.appendChild(K.el('span', { style: 'color:var(--blau)', text: p.text }));
        else a.appendChild(document.createTextNode(p.text));
      });
      return [a];
    }
    return teile.map(function (p) {
      if (!p.url) return document.createTextNode(p.text);
      return K.el('a', {
        class: 'quelle', href: p.url, target: '_blank',
        rel: 'noopener noreferrer', 'data-titel': titel, text: p.text
      });
    });
  };

  K.htmlEsc = function (s) {
    return String(s === undefined || s === null ? '' : s)
      .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');
  };

  K.hinweis = function (text, ms) {
    var n = document.getElementById('hinweis');
    n.textContent = text;
    n.hidden = false;
    clearTimeout(n._t);
    n._t = setTimeout(function () { n.hidden = true; }, ms || 2200);
  };

  /* ---------- Sheet (overlay) ---------- */
  K.blattOffen = false;
  K.blatt = function (knoten) {
    var b = document.getElementById('blatt'), i = document.getElementById('blattInhalt');
    i.innerHTML = '';
    if (typeof knoten === 'string') i.innerHTML = knoten; else i.appendChild(knoten);
    b.hidden = false;
    K.blattOffen = true;
    i.scrollTop = 0;
  };
  K.blattZu = function () {
    document.getElementById('blatt').hidden = true;
    K.blattOffen = false;
  };

  /* ---------- Maths ---------- */
  K.summe = function (a) { return a.reduce(function (s, x) { return s + x; }, 0); };
  K.mittel = function (a) { return a.length ? K.summe(a) / a.length : 0; };
  K.stdabw = function (a) {
    if (a.length < 2) return 0;
    var m = K.mittel(a);
    return Math.sqrt(a.reduce(function (s, x) { return s + (x - m) * (x - m); }, 0) / (a.length - 1));
  };
  K.median = function (a) {
    if (!a.length) return 0;
    var b = a.slice().sort(function (x, y) { return x - y; });
    var m = Math.floor(b.length / 2);
    return b.length % 2 ? b[m] : (b[m - 1] + b[m]) / 2;
  };
  K.grenz = function (x, a, b) { return Math.max(a, Math.min(b, x)); };

  /* deterministic randomness, so that simulations stay reproducible */
  K.wuerfel = function (saat) {
    var s = saat >>> 0 || 1;
    return function () {
      s ^= s << 13; s >>>= 0;
      s ^= s >> 17;
      s ^= s << 5; s >>>= 0;
      return s / 4294967296;
    };
  };
  K.normal = function (rnd) {
    var u = 0, v = 0;
    while (u === 0) u = rnd();
    while (v === 0) v = rnd();
    return Math.sqrt(-2 * Math.log(u)) * Math.cos(2 * Math.PI * v);
  };

  /* ---------- Loading data ----------
     The version is appended to the URL: this way the WebView cache can work
     aggressively, yet never delivers old content after an app update. */
  K.AUSGABE = '3.6.1';
  var puffer = {};
  K.hole = function (pfad) {
    if (puffer[pfad]) return puffer[pfad];
    var url = pfad + (pfad.indexOf('?') >= 0 ? '&' : '?') + 'v=' + K.AUSGABE;
    puffer[pfad] = fetch(url, { cache: 'force-cache' }).then(function (r) {
      if (!r.ok) throw new Error(pfad + ' ' + r.status);
      return r.json();
    }).catch(function (e) {
      console.warn('Konnte nicht laden:', pfad, e);
      return null;
    });
    return puffer[pfad];
  };

  /* ---------- Progress ---------- */
  K.lektionFertig = function (id) { return !!K.st.fertig[id]; };

  K.modulFortschritt = function (modul) {
    var ids = (modul.lektionen || []).map(function (l) { return l.id; });
    var f = ids.filter(function (i) { return K.lektionFertig(i); }).length;
    return { fertig: f, gesamt: ids.length, quote: ids.length ? f / ids.length : 0 };
  };

  K.gesamtFortschritt = function () {
    var g = 0, f = 0;
    (window.KURS && window.KURS.module || []).forEach(function (m) {
      var p = K.modulFortschritt(m); g += p.gesamt; f += p.fertig;
    });
    return { fertig: f, gesamt: g, quote: g ? f / g : 0 };
  };

  K.abhaken = function (id, minuten) {
    if (!K.st.fertig[id]) K.st.fertig[id] = Date.now();
    K.st.zuletzt = id;
    K.st.minuten += (minuten || 0);
    K.st.verlauf.unshift({ id: id, t: Date.now() });
    if (K.st.verlauf.length > 60) K.st.verlauf.length = 60;
    K.streakPflegen();
    K.sichern();
    K.meldeFortschritt();
  };
})();
