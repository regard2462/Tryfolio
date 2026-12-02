/* ============================================================
   ansichten.js - die Bildschirme des Finanzwissen-Bereichs.
   Zum Lesen und Nachschlagen: Themen, Lektionen, Nachschlagewerk,
   Rechner, Suche. Kein Quiz, kein Fortschritt, keine Lernpfade.
   ============================================================ */
(function () {
  'use strict';
  var el = K.el;
  var A = {};
  window.Ansichten = A;

  var CHEVRON = '<svg viewBox="0 0 24 24"><path d="M9 6 L15 12 L9 18"/></svg>';

  function titelZeile(titel, unter) {
    var d = el('div');
    d.appendChild(el('h1', { class: 'seiten-titel', text: titel }));
    if (unter) d.appendChild(el('p', { class: 'seiten-unter', html: Mark.inline(unter) }));
    return d;
  }

  function abschnitt(text, klein) { return el('div', { class: 'abschnitt-titel' + (klein ? ' klein' : ''), text: text }); }

  /** Zeile wie in den Listen der Depot-App: Symbol links, Titel und Untertitel, rechts Text und Chevron. */
  function zeile(o) {
    var z = el('button', { class: 'zeile' });
    if (o.links) z.appendChild(o.links);
    var inn = el('div', { class: 'dehnen' });
    inn.appendChild(el('div', { class: 'z-titel', text: o.titel }));
    if (o.unter) inn.appendChild(el('div', { class: 'z-unter', text: o.unter }));
    z.appendChild(inn);
    if (o.rechts) z.appendChild(el('div', { class: 'z-rechts', text: o.rechts }));
    z.appendChild(el('div', { class: 'chev', html: CHEVRON }));
    if (o.auf) z.addEventListener('click', o.auf);
    return z;
  }

  var MONATE = K.en
    ? ['January', 'February', 'March', 'April', 'May', 'June', 'July', 'August', 'September', 'October', 'November', 'December']
    : ['Januar', 'Februar', 'März', 'April', 'Mai', 'Juni', 'Juli', 'August', 'September', 'Oktober', 'November', 'Dezember'];
  /** "2026-09" -> "September 2026"; anderes bleibt, wie es ist. */
  function standText(s) {
    var m = String(s).match(/^(\d{4})-(\d{2})$/);
    return m ? MONATE[parseInt(m[2], 10) - 1] + ' ' + m[1] : (s || MONATE[8] + ' 2026');
  }

  /** "2026-09-01" oder "2026-09" -> "09/2026" */
  function standKurz(s) {
    var m = String(s).match(/^(\d{4})-(\d{2})/);
    return m ? m[2] + '/' + m[1] : String(s);
  }

  /** Stufe eines Themas oder einer Lektion: Der Datenwert bleibt deutsch ("Grundlagen", "Aufbau", "Profi"), angezeigt wird er uebersetzt. */
  function stufeText(stufe) { return K.t(stufe); }

  function punkt(text, klein) { return el('div', { class: 'punkt' + (klein ? ' klein' : ''), text: String(text) }); }

  /* Titel und Texte sind die deutschen Schluessel; die Anzeige geht ueber K.t. */
  var NACHSCHLAGEN = [
    { id: 'glossar', titel: 'Glossar', text: 'Fachbegriffe von A bis Z' },
    { id: 'formeln', titel: 'Formelsammlung', text: 'Formeln nach Themen, mit Beispielen' },
    { id: 'chronik', titel: 'Chronik der Krisen', text: 'Blasen und Crashs seit 1637' },
    { id: 'zahlenwerk', titel: 'Zahlenwerk', text: 'Renditen, Inflation und Zinsen als Datenreihen' },
    { id: 'merksaetze', titel: 'Merksätze', text: 'Kurze Regeln aus den Lektionen' },
    { id: 'fehler', titel: 'Fehlerkatalog', text: 'Häufige Anlagefehler und was besser ist' }
  ];

  /* ============================================================
     START: Themen, Nachschlagen, Rechner
     ============================================================ */
  A.start = function () {
    var d = el('div');
    var module = (window.KURS && KURS.module) || [];
    var lektionen = 0;
    module.forEach(function (m) { lektionen += (m.lektionen || []).length; });

    d.appendChild(titelZeile(K.t('Finanzwissen'), K.t('{0} Themen mit {1} Lektionen, dazu Nachschlagewerk und Rechner.', module.length, lektionen)));

    // Fremde Region: Lektionen beschreiben Deutschland und sind so gekennzeichnet; mit angepasster Fassung (USA) nur die meisten
    if (K.fremdeRegion()) d.appendChild(el('p', { class: 'still', style: 'margin:0 0 6px', text: K.regional() ? K.t('Die meisten Lektionen beschreiben Deutschland und sind mit „Deutschland“ gekennzeichnet.') : K.t('Alle Lektionen beschreiben Deutschland und sind mit „Deutschland“ gekennzeichnet.') }));
    d.appendChild(abschnitt(K.t('Themen')));
    module.forEach(function (m) {
      d.appendChild(zeile({
        links: punkt(m.nr),
        titel: m.titel,
        unter: K.t('{0} Lektionen', (m.lektionen || []).length) + (m.stufe ? ' · ' + stufeText(m.stufe) : ''),
        auf: function () { App.gehe('modul', { id: m.id }); }
      }));
    });

    var reg = K.regional();
    if (reg && reg.lektionen) {
      var n = Object.keys(reg.lektionen).length;
      d.appendChild(abschnitt(K.t('Deine Region')));
      d.appendChild(zeile({
        titel: K.t('Für die USA angepasst'),
        unter: K.t('{0} Lektionen, in denen deutsche Regeln in den USA nicht gelten', n),
        auf: function () { App.gehe('regional'); }
      }));
    }

    d.appendChild(abschnitt(K.t('Nachschlagen')));
    NACHSCHLAGEN.forEach(function (x) {
      d.appendChild(zeile({ titel: K.t(x.titel), unter: K.t(x.text), auf: function () { App.gehe(x.id); } }));
    });

    d.appendChild(abschnitt(K.t('Rechner')));
    var anzahl = (window.Werkzeuge && Werkzeuge.reihenfolge || []).length;
    d.appendChild(zeile({
      titel: K.t('Alle Rechner'),
      unter: K.t('{0} Rechner, vom Sparplan bis zur Optionsbewertung', anzahl),
      auf: function () { App.gehe('werkzeuge'); }
    }));

    d.appendChild(abschnitt(K.t('Weiterlernen')));
    d.appendChild(zeile({
      titel: K.t('Kanäle und Podcasts'),
      unter: K.t('Freies Finanzwissen auf YouTube und in Podcasts'),
      auf: function () { App.gehe('kanaele'); }
    }));

    d.appendChild(el('div', { class: 'fusszeile', text: K.t('Inhalte Stand {0} · Bildung, keine Anlageberatung.', standText((window.KURS && KURS.stand) || '')) }));
    return d;
  };

  /* ============================================================
     REGION: welche Lektionen fuer die Region des Nutzers angepasst sind und was daran anders ist
     ============================================================ */
  A.regional = function () {
    var d = el('div');
    var reg = K.regional();
    d.appendChild(titelZeile(K.t('Für die USA angepasst'), K.t('Die Depot-App steht auf den USA. Für diese Lektionen gibt es eine Fassung für die USA, mit Hinweis oben und auf Wunsch der deutschen Fassung. Alle übrigen Lektionen beschreiben weiter Deutschland und sind mit „Deutschland“ gekennzeichnet.')));
    if (!reg || !reg.lektionen) { d.appendChild(el('div', { class: 'leer', text: K.t('Nicht verfügbar.') })); return d; }
    (KURS.module || []).forEach(function (m) {
      var ls = (m.lektionen || []).filter(function (l) { return l.angepasst; });
      if (!ls.length) return;
      d.appendChild(abschnitt(m.titel, true));
      ls.forEach(function (l) {
        var a = K.angepasst(l.id) || {};
        d.appendChild(zeile({ titel: l.titel, unter: a.hinweis || '', auf: function () { App.gehe('lektion', { id: l.id }); } }));
      });
    });
    if (reg.stand) d.appendChild(el('div', { class: 'fusszeile', text: K.t('Inhalte Stand {0} · Bildung, keine Anlageberatung.', standText(reg.stand)) }));
    return d;
  };

  /* ============================================================
     KANAELE: feste, gepruefte Liste mit Links (seit 3.0). Die Seite laedt selbst nichts von YouTube;
     erst ein Tipp oeffnet YouTube oder die Webseite (in der App im Browser bzw. in der YouTube-App).
     ============================================================ */
  A.kanaele = function () {
    var d = el('div');
    d.appendChild(titelZeile(K.t('Kanäle und Podcasts'), K.t('Freies Finanzwissen auf YouTube und in Podcasts')));
    d.appendChild(el('p', { class: 'still', style: 'margin:0 0 14px', text: K.t('Ausgewählt nach Fachlichkeit, freiem Zugang und offen gelegten Interessen; die App erhält dafür keine Vergütung. Ein Tipp öffnet YouTube oder die Webseite, vorher lädt die App nichts von dort. Externe Inhalte, keine Anlageberatung; Videos können Werbung und Affiliate-Links enthalten.') }));
    var liste = el('div', { class: 'leer', text: K.t('wird geladen …') });
    d.appendChild(liste);
    K.hole('data/kanaele.json').then(function (j) {
      liste.remove();
      if (!j || !j.kanaele) { d.appendChild(el('div', { class: 'leer', text: K.t('Nicht verfügbar.') })); return; }
      var reihenfolge = (K.en || K.region === 'us') ? ['en', 'de'] : ['de', 'en'];
      reihenfolge.forEach(function (sp) {
        var teil = j.kanaele.filter(function (k) { return k.sprache === sp; });
        if (!teil.length) return;
        d.appendChild(abschnitt(K.t(sp === 'de' ? 'Deutschsprachig' : 'Englischsprachig')));
        teil.forEach(function (k) {
          var c = el('div', { class: 'karte' });
          c.appendChild(el('div', { class: 'karte-titel', text: k.name }));
          c.appendChild(el('p', { style: 'margin:6px 0 0;font-size:15px;line-height:1.5', text: K.en ? k.text_en : k.text_de }));
          var h = K.en ? k.hinweis_en : k.hinweis_de;
          if (h) c.appendChild(el('p', { class: 'still', style: 'margin:6px 0 0', text: K.t('Hinweis: {0}', h) }));
          var knoepfe = el('div', { style: 'display:flex;gap:8px;flex-wrap:wrap;margin-top:12px' });
          [[k.youtube, 'YouTube'], [k.web, 'Webseite']].forEach(function (x) {
            if (!x[0]) return;
            var a = el('a', { class: 'knopf klein', text: K.t(x[1]) });
            a.setAttribute('href', x[0]);
            a.setAttribute('target', '_blank');
            a.setAttribute('rel', 'noopener noreferrer');
            knoepfe.appendChild(a);
          });
          c.appendChild(knoepfe);
          d.appendChild(c);
        });
      });
      d.appendChild(el('div', { class: 'fusszeile', text: K.t('Auswahl Stand {0}', standText(j.stand)) }));
    });
    return d;
  };

  /* ============================================================
     THEMA (Modul) mit Lektionsliste
     ============================================================ */
  A.modul = function (par) {
    var m = App.modul(par.id);
    var d = el('div');
    if (!m) { d.appendChild(el('div', { class: 'leer', text: K.t('Thema nicht gefunden.') })); return d; }
    d.appendChild(el('div', { class: 'still', style: 'margin-top:4px', text: K.t('Thema {0}', m.nr) + (m.stufe ? ' · ' + stufeText(m.stufe) : '') }));
    d.appendChild(titelZeile(m.titel, m.unter));
    if (m.beschreibung) d.appendChild(el('div', { class: 'inhalt', style: 'font-size:16px;color:var(--text-leise)', html: Mark.block(m.beschreibung) }));

    d.appendChild(abschnitt(K.t('Lektionen')));
    (m.lektionen || []).forEach(function (l, i) {
      d.appendChild(zeile({
        links: punkt(i + 1, true),
        titel: l.titel,
        unter: K.t('{0} Min.', l.minuten || 8) + (l.stufe ? ' · ' + stufeText(l.stufe) : '') + (l.angepasst ? ' · ' + K.t('für die USA angepasst') : '') + (K.beschreibtDeutschland(l) ? ' · ' + K.t('Deutschland') : ''),
        auf: function () { App.gehe('lektion', { id: l.id }); }
      }));
    });

    if (m.buecher && m.buecher.length) {
      d.appendChild(abschnitt(K.t('Dazu lesen'), true));
      var bk = el('div', { class: 'karte', style: 'padding:4px 16px' });
      m.buecher.forEach(function (x) {
        var z = el('div', { class: 'buch-zeile' });
        z.appendChild(el('div', { class: 'buch-rueck' }));
        var inn = el('div');
        inn.appendChild(el('b', { style: 'font-size:15px', text: x.titel }));
        inn.appendChild(el('div', { class: 'still', text: x.autor + (x.warum ? ' · ' + x.warum : '') }));
        z.appendChild(inn);
        bk.appendChild(z);
      });
      d.appendChild(bk);
    }
    return d;
  };

  /* ============================================================
     LEKTION: Text, Kaesten, Diagramme, das Wichtigste, Quellen, weiter
     ============================================================ */
  /* Beispielzeile mit dem heutigen Wert einer echten Aktie unter Lektionen, die eine Kennzahl erklaeren. Die App liefert
     die Werte unter data/beispiele.json; ohne Werte (kein Netz) entsteht keine Zeile. */
  var HEUTE = {
    'm07-l02': ['pe'], 'm10-l03': ['pe'], 'm06-l05': ['pe', 'div'], 'm06-l08': ['div'], 'm10-l04': ['div'],
    'm01-l05': ['vol'], 'm08-l04': ['beta'], 'm08-l05': ['beta', 'vol'], 'm06-l03': ['marge']
  };
  function heuteZeilen(d, id) {
    var welche = HEUTE[id];
    if (!welche || typeof fetch !== 'function') return;
    var box = el('div', { class: 'heute-werte' });
    d.appendChild(box);
    fetch('data/beispiele.json?v=' + Date.now(), { cache: 'no-store' }).then(function (r) { return r.ok ? r.json() : null; }).then(function (w) {
      if (!w) return;
      function zahl(v, n) { return Number(v).toLocaleString(K.en ? 'en-US' : 'de-DE', { minimumFractionDigits: n, maximumFractionDigits: n }); }
      var form = {
        pe: [K.t('KGV'), function (v) { return zahl(v, 1); }],
        div: [K.t('Dividendenrendite'), function (v) { return zahl(v, 2) + ' %'; }],
        vol: [K.t('Schwankung (1 Jahr)'), function (v) { return zahl(v, 1) + ' %'; }],
        beta: [K.t('Beta'), function (v) { return zahl(v, 2); }],
        marge: [K.t('Nettomarge'), function (v) { return zahl(v, 1) + ' %'; }]
      };
      welche.forEach(function (k) {
        var e = w[k];
        if (!e || typeof e.wert !== 'number' || !e.name) return;
        box.appendChild(el('p', { class: 'heute-wert', text: K.t('{0} heute: {1} {2}', e.name, form[k][0], form[k][1](e.wert)) }));
      });
    }).catch(function () {});
  }

  A.lektion = function (par) {
    var d = el('div');
    var stelle = App.lektionStelle(par.id);
    d.appendChild(el('div', { class: 'leer', text: K.t('Lektion wird geladen …') }));
    K.hole(K.lektionPfad(par.id)).then(function (L) {
      d.innerHTML = '';
      if (!L) {
        d.appendChild(el('div', { class: 'leer', text: K.t('Diese Lektion ist in dieser Ausgabe nicht enthalten.') }));
        return;
      }
      K.wzSetzen(false);   // Lektionen bleiben in Euro, auch wenn zwischendurch ein Rechner offen war
      // Zuletzt geoeffnete Lektion merken: Das Widget zeigt von dort aus die naechsten (kein Abhaken, kein Fortschritt)
      if (K.st.zuletzt !== par.id) { K.st.zuletzt = par.id; K.sichern(); K.meldeFortschritt(); }
      var kopf = el('div', { class: 'lekt-kopf' });
      if (stelle) kopf.appendChild(el('div', { class: 'brotkrumen', text: stelle.m.titel + ' · ' + K.t('Lektion {0} von {1}', stelle.i + 1, (stelle.m.lektionen || []).length) }));
      kopf.appendChild(el('h1', { text: L.titel }));
      if (L.kurz) kopf.appendChild(el('p', { class: 'seiten-unter', style: 'margin-bottom:0', html: Mark.inline(L.kurz) }));
      var meta = el('div', { class: 'lekt-meta' });
      if (L.minuten) meta.appendChild(el('span', { class: 'marke', text: K.t('{0} Min. Lesezeit', L.minuten) }));
      // Die Farbe richtet sich nach dem deutschen Datenwert, der Text nach der Sprache
      if (L.stufe) meta.appendChild(el('span', { class: 'marke ' + (L.stufe === 'Grundlagen' ? 'gruen' : L.stufe === 'Profi' ? 'rot' : 'blau'), text: stufeText(L.stufe) }));
      // Schlagworte ohne Doppelte und ohne die Stufe (z. B. "Grundlagen" steht schon als farbige Marke da)
      var gezeigt = {};
      if (L.stufe) gezeigt[stufeText(L.stufe).toLowerCase()] = true;
      (L.marken || []).forEach(function (t) {
        var k = String(t).toLowerCase();
        if (gezeigt[k]) return;
        gezeigt[k] = true;
        meta.appendChild(el('span', { class: 'marke', text: t }));
      });
      kopf.appendChild(meta);
      d.appendChild(kopf);

      // Rechtsstand: ab dem 1. Januar des Folgejahres der Hinweis, dass Gesetze und Jahreswerte sich geaendert haben koennen
      if (L.rechtsstand && R.rechtsstandAlt(L.rechtsstand)) {
        var rk = el('div', { class: 'kasten warn' });
        rk.appendChild(el('div', { class: 'kasten-titel', text: K.t('Rechtsstand {0}', standKurz(L.rechtsstand)) }));
        rk.appendChild(el('p', { text: K.t('Gesetze, Steuersätze und Beträge können sich seitdem geändert haben. Aktuelle Werte bitte bei der zuständigen Stelle prüfen.') }));
        d.appendChild(rk);
      }

      // Angepasste Fassung fuer die Region: offen sagen, was anders ist, und die deutsche Fassung anbieten
      var ang = K.angepasst(par.id);
      if (ang) {
        var orig = K.original(par.id);
        var hk = el('div', { class: 'kasten info' });
        hk.appendChild(el('div', { class: 'kasten-titel', text: orig ? K.t('Deutsche Fassung') : K.t('Für die USA angepasst') }));
        hk.appendChild(el('p', { html: Mark.inline(orig ? K.t('Für die USA gibt es eine angepasste Fassung dieser Lektion.') : (ang.hinweis || K.t('Diese Lektion beschreibt die Regeln in den USA statt der deutschen.'))) }));
        var kn = el('button', { class: 'knopf klein', text: orig ? K.t('Fassung für die USA lesen') : K.t('Deutsche Fassung lesen') });
        kn.addEventListener('click', function () { K.originalSetzen(par.id, !orig); App.gehe('lektion', { id: par.id }, true); });
        hk.appendChild(kn);
        d.appendChild(hk);
      }

      // Keine angepasste Fassung: offen sagen, dass Steuern, Recht und Einrichtungen die deutschen sind
      if (stelle && K.beschreibtDeutschland(stelle.l)) {
        var dk = el('div', { class: 'kasten info' });
        dk.appendChild(el('div', { class: 'kasten-titel', text: K.t('Beschreibt Deutschland') }));
        dk.appendChild(el('p', { text: K.t('Steuer- und Rechtsangaben in dieser Lektion gelten für Deutschland, Beträge sind meist in Euro. Für dein Land gibt es keine angepasste Fassung.') }));
        d.appendChild(dk);
      }
      // Hinweis der Region auf eine andere Lektion (Lektion ohne eigene Fassung, aber mit Widerspruch zu einer angepassten)
      var kh = K.kopfhinweis(par.id);
      if (kh) {
        var hb = el('div', { class: 'kasten warn' });
        hb.appendChild(el('div', { class: 'kasten-titel', text: K.t('Für die USA') }));
        hb.appendChild(el('p', { html: Mark.inline(kh.text) }));
        var ziel = App.lektionStelle(kh.verweis);
        if (ziel) {
          var zk = el('button', { class: 'knopf klein', text: ziel.l.titel });
          zk.addEventListener('click', function () { App.gehe('lektion', { id: kh.verweis }); });
          hb.appendChild(zk);
        }
        d.appendChild(hb);
      }

      var inhalt = Bloecke.bauen(L.bloecke);
      // Inhaltsübersicht: ab drei Zwischenüberschriften eine Liste mit Sprung zu jeder (lange Lektionen lassen sich so überfliegen)
      var zwischen = [].slice.call(inhalt.querySelectorAll('h2'));
      if (zwischen.length >= 3) {
        var ik = el('div', { class: 'kasten inhaltsuebersicht' });
        ik.appendChild(el('div', { class: 'kasten-titel', text: K.t('Inhalt') }));
        zwischen.forEach(function (h) {
          var sp = el('button', { class: 'inhalt-sprung', text: h.textContent });
          sp.addEventListener('click', function () { h.scrollIntoView({ behavior: 'smooth', block: 'start' }); });
          ik.appendChild(sp);
        });
        d.appendChild(ik);
      }
      d.appendChild(inhalt);
      heuteZeilen(d, par.id);

      if (L.mitnehmen && L.mitnehmen.length) {
        var mn = el('div', { class: 'kasten merk' });
        mn.appendChild(el('div', { class: 'kasten-titel', text: K.t('Das Wichtigste') }));
        var ul = el('ul');
        L.mitnehmen.forEach(function (x) { ul.appendChild(el('li', { html: Mark.inline(x) })); });
        mn.appendChild(ul);
        d.appendChild(mn);
      }

      if (L.begriffe && L.begriffe.length) {
        var bg = el('div', { class: 'karte' });
        bg.appendChild(el('div', { class: 'kasten-titel', style: 'font-weight:700;font-size:12.5px;letter-spacing:.05em;text-transform:uppercase;color:var(--text-leise);margin-bottom:4px', text: K.t('Begriffe') }));
        L.begriffe.forEach(function (x) {
          var z = el('div', { class: 'glossar-eintrag' });
          z.appendChild(el('b', { text: x.begriff }));
          z.appendChild(el('p', { html: Mark.inline(x.text) }));
          bg.appendChild(z);
        });
        d.appendChild(bg);
      }

      if (L.quellen && L.quellen.length) {
        var q = el('details', { class: 'karte' });
        var s = el('summary', { text: K.t('Quellen') });
        q.appendChild(s);
        var ul2 = el('ul', { style: 'margin:10px 0 0;padding-left:18px;color:var(--text-leise);font-size:13.5px;line-height:1.6' });
        L.quellen.forEach(function (x) { ul2.appendChild(el('li', null, K.quelleKnoten(x))); });
        q.appendChild(ul2);
        d.appendChild(q);
      }

      // Weiter zur naechsten Lektion - ohne Abhaken, nur ein Weg weiter
      if (stelle && stelle.naechste) {
        d.appendChild(abschnitt(K.t('Weiter'), true));
        d.appendChild(zeile({
          titel: stelle.naechste.titel,
          unter: stelle.naechstesModul ? stelle.naechstesModul.titel : K.t('{0} Min.', stelle.naechste.minuten || 8),
          auf: function () { App.weiter(stelle.naechste.id); }
        }));
      }
      App.scrollHoch();
    });
    return d;
  };

  /* ============================================================
     RECHNER
     ============================================================ */
  A.werkzeuge = function () {
    var d = el('div');
    d.appendChild(titelZeile(K.t('Rechner'), K.t('Alle Ergebnisse werden auf dem Gerät berechnet.')));
    var nachKat = {}, reihenfolge = [], andere = [];
    Werkzeuge.reihenfolge.forEach(function (id) {
      var t = Werkzeuge.liste[id];
      // Rechner fuer die Regeln eines Landes stehen nur dort vorn; fuer jedes andere Land unter "Andere Länder"
      if (!Werkzeuge.sichtbarFuer(t, K.region)) { andere.push(t); return; }
      // Kategorie, Titel und Untertitel uebersetzt die Rechnerdatei selbst
      var kat = t.kategorie || K.t('Weiteres');
      if (!nachKat[kat]) { nachKat[kat] = []; reihenfolge.push(kat); }
      nachKat[kat].push(t);
    });
    reihenfolge.forEach(function (kat) {
      d.appendChild(abschnitt(kat, true));
      nachKat[kat].forEach(function (t) {
        d.appendChild(zeile({ titel: t.titel, unter: t.unter, auf: function () { App.gehe('werkzeug', { id: t.id }); } }));
      });
    });
    if (andere.length) {
      d.appendChild(abschnitt(K.t('Andere Länder'), true));
      andere.forEach(function (t) {
        d.appendChild(zeile({ titel: t.titel, unter: t.unter, rechts: K.t('Deutschland'), auf: function () { App.gehe('werkzeug', { id: t.id }); } }));
      });
    }
    return d;
  };

  A.werkzeug = function (par) {
    var t = Werkzeuge.liste[par.id];
    var d = el('div');
    if (!t) { d.appendChild(el('div', { class: 'leer', text: K.t('Rechner nicht gefunden.') })); return d; }
    d.appendChild(titelZeile(t.titel, t.unter));
    if (t.land && K.fremdeRegion()) d.appendChild(el('p', { class: 'still', style: 'margin:0 0 8px', text: K.t('Deutschland: rechnet nach deutschem Recht und in Euro.') }));
    var w = el('div', { class: 'werk' });
    d.appendChild(w);
    // Die Bedienelemente holen gemerkte Eingaben selbst (Werkzeuge.aktiv, o.name) und merken jede Aenderung
    Werkzeuge.aktiv = t.id;
    // Rechner ohne deutsches Recht zeigen das Zeichen der Anzeigewaehrung, die deutschen bleiben in Euro
    var folgt = Werkzeuge.folgtAnzeigewaehrung(t);
    K.wzSetzen(folgt);
    // Auch spaeter, wenn eine Eingabe die Ergebnisse neu rechnet (die Ansicht bleibt beim Zurueckgehen erhalten)
    ['input', 'change', 'click'].forEach(function (ereignis) { w.addEventListener(ereignis, function () { K.wzSetzen(folgt); }, true); });
    try { t.bauen(w, {}); }
    catch (e) { console.warn(e); w.appendChild(el('div', { class: 'still', text: K.t('Der Rechner konnte nicht aufgebaut werden.') })); }
    finally { Werkzeuge.aktiv = null; }
    var hinweis = typeof t.hinweis === 'function' ? t.hinweis() : t.hinweis;
    if (hinweis) {
      var h = el('div', { class: 'kasten info' });
      h.appendChild(el('div', { class: 'kasten-titel', text: K.t('Einordnung') }));
      h.appendChild(el('div', { html: Mark.block(hinweis) }));
      d.appendChild(h);
    }
    var zurueck = el('button', { class: 'knopf klein', type: 'button', text: K.t('Eingaben zurücksetzen') });
    zurueck.style.marginTop = '14px';
    zurueck.addEventListener('click', function () { Werkzeuge.vergessen(t.id); App.gehe('werkzeug', { id: t.id }, true); });
    d.appendChild(zurueck);
    return d;
  };

  /* ============================================================
     NACHSCHLAGEN
     ============================================================ */
  A.glossar = function () {
    var d = el('div');
    var alle = window.GLOSSAR || [];
    // Das englische Glossar steht in der Reihenfolge der deutschen Stichwoerter: fuer die Liste von A bis Z neu sortieren
    if (K.en) {
      var vergleich;
      try { vergleich = new Intl.Collator('en', { sensitivity: 'base', ignorePunctuation: true }).compare; }
      catch (e) { vergleich = function (a, b) { return a.localeCompare(b); }; }
      alle = alle.slice().sort(function (a, b) { return vergleich(String(a.begriff), String(b.begriff)); });
    }
    d.appendChild(titelZeile(K.t('Glossar'), K.t('{0} Begriffe', alle.length)));
    var such = el('input', { class: 'suchfeld', type: 'search', placeholder: K.t('Begriff suchen …') });
    d.appendChild(such);
    // Buchstabenleiste: jeder Begriff ist ueber seinen Anfangsbuchstaben erreichbar
    function anfang(x) {
      var c = String(x.begriff).trim().charAt(0).toUpperCase();
      c = c.replace(/[ÄÀÁÂ]/, 'A').replace(/[ÖÒÓÔ]/, 'O').replace(/[ÜÙÚÛ]/, 'U').replace(/É|È/, 'E');
      return /[A-Z]/.test(c) ? c : '#';
    }
    var buchstaben = [];
    alle.forEach(function (x) { var c = anfang(x); if (buchstaben.indexOf(c) < 0) buchstaben.push(c); });
    buchstaben.sort(function (a, b) { return a === '#' ? -1 : b === '#' ? 1 : a < b ? -1 : 1; });
    var gewaehlt = '';
    var leiste = el('div', { class: 'abc' });
    var tasten = {};
    function taste(c, text) {
      var t = el('button', { class: 'abc-taste', text: text });
      t.addEventListener('click', function () { gewaehlt = (gewaehlt === c ? '' : c); markieren(); zeigen(); });
      tasten[c] = t;
      leiste.appendChild(t);
    }
    buchstaben.forEach(function (c) { taste(c, c); });
    function markieren() { for (var c in tasten) tasten[c].className = 'abc-taste' + (c === gewaehlt ? ' an' : ''); }
    d.appendChild(leiste);
    var box = el('div');
    d.appendChild(box);
    var SCHRITT = 150;
    var treffer = [], gezeigt = 0, letzter = '';
    function namenVon(x) { return [String(x.begriff)].concat(x.alias || []).map(function (n) { return n.toLowerCase(); }); }
    // Rang eines Treffers: genauer Begriff vor Wortanfang vor Teilwort vor Beschreibungstext
    function rang(x, q) {
      var ns = namenVon(x), r = 0;
      ns.forEach(function (n, k) {
        var wortanfang = n.split(/[ \-\/(]+/).some(function (w) { return w.indexOf(q) === 0; });
        var p = n === q ? 100 : n.indexOf(q) === 0 ? 60 : wortanfang ? 40 : n.indexOf(q) >= 0 ? 25 : 0;
        if (k === 0 && p > 0) p += 5;   // Treffer im Begriff selbst vor Treffern in einer Kurzform
        if (p > r) r = p;
      });
      if (!r && (x.text || '').toLowerCase().indexOf(q) >= 0) r = 1;
      return r;
    }
    function kopfBuchstabe(c) { return el('div', { class: 'abschnitt-titel klein', text: c }); }
    function zeile(x) {
      var z = el('div', { class: 'glossar-eintrag' });
      z.appendChild(el('b', { text: x.begriff }));
      if (x.land === 'de' && K.fremdeRegion()) z.appendChild(el('span', { class: 'marke', style: 'margin:0 0 5px;display:inline-block', text: K.t('Deutschland') }));
      else if (x.land === 'us') z.appendChild(el('span', { class: 'marke', style: 'margin:0 0 5px;display:inline-block', text: K.t('USA') }));
      z.appendChild(el('p', { html: Mark.inline(x.text) }));
      if (x.siehe) {
        // Jeder Begriff mit eigenem Eintrag ist antippbar und oeffnet ihn
        var sa = el('div', { class: 'siehe-auch' });
        sa.appendChild(el('span', { class: 'still', text: K.t('Siehe auch: ').trim() }));
        [].concat(x.siehe).forEach(function (n) {
          if (App.begriffFinden(n)) {
            var sk = el('button', { class: 'marke', text: n });
            sk.addEventListener('click', function () { App.begriffZeigen(n); });
            sa.appendChild(sk);
          } else sa.appendChild(el('span', { class: 'marke', text: n }));
        });
        z.appendChild(sa);
      }
      return z;
    }
    function mehr() {
      var bis = Math.min(treffer.length, gezeigt + SCHRITT);
      var alt = box.querySelector('.mehr-knopf');
      if (alt) alt.remove();
      for (var i = gezeigt; i < bis; i++) {
        var x = treffer[i];
        if (!such.value.trim() && !gewaehlt && anfang(x) !== letzter) { letzter = anfang(x); box.appendChild(kopfBuchstabe(letzter)); }
        box.appendChild(zeile(x));
      }
      gezeigt = bis;
      if (gezeigt < treffer.length) {
        var k = el('button', { class: 'knopf breit mehr-knopf', style: 'margin:14px 0', text: K.t('{0} weitere anzeigen', treffer.length - gezeigt) });
        k.addEventListener('click', mehr);
        box.appendChild(k);
      }
    }
    // Bearbeitungsabstand (Einfuegen, Loeschen, Ersetzen, Vertauschen zweier Nachbarn) zwischen Suchwort und einem Wort
    function abstand(a, b, grenze) {
      if (Math.abs(a.length - b.length) > grenze) return grenze + 1;
      var v = [], w = [], i, j;
      for (j = 0; j <= b.length; j++) w[j] = j;
      for (i = 1; i <= a.length; i++) {
        var u = v; v = w; w = [i];
        for (j = 1; j <= b.length; j++) {
          var k = Math.min(v[j] + 1, w[j - 1] + 1, v[j - 1] + (a.charAt(i - 1) === b.charAt(j - 1) ? 0 : 1));
          if (i > 1 && j > 1 && a.charAt(i - 1) === b.charAt(j - 2) && a.charAt(i - 2) === b.charAt(j - 1)) k = Math.min(k, (u && u[j - 2] !== undefined ? u[j - 2] : 99) + 1);
          w[j] = k;
        }
      }
      return w[b.length];
    }
    // Kleinster Abstand des Suchworts zu einem Namen des Eintrags oder zu einem Wort darin; -1, wenn zu weit
    function abstandZu(x, q) {
      var grenze = q.length >= 7 ? 2 : 1, best = grenze + 1;
      namenVon(x).forEach(function (n) {
        [n].concat(n.split(/[ \-\/(),]+/)).forEach(function (w) {
          if (!w) return;
          var d1 = abstand(q, w, grenze);
          var d2 = w.length > q.length ? abstand(q, w.slice(0, q.length), grenze) : grenze + 1;
          best = Math.min(best, d1, d2 + 0.5);
        });
      });
      return best <= grenze ? best : -1;
    }
    function zeigen() {
      var q = such.value.trim().toLowerCase();
      box.innerHTML = '';
      gezeigt = 0; letzter = '';
      var g = alle.filter(function (x) { return !gewaehlt || anfang(x) === gewaehlt; });
      var aehnlich = false;
      if (q) {
        var gesamt = g;
        g = gesamt.map(function (x) { return { x: x, r: rang(x, q) }; }).filter(function (r) { return r.r > 0; })
          .sort(function (a, b) { return b.r - a.r; }).map(function (r) { return r.x; });
        // Ohne Treffer: Begriffe mit ein bis zwei Tippfehlern (vertauschte, fehlende, falsche Buchstaben)
        if (!g.length && q.length >= 4) {
          g = gesamt.map(function (x) { return { x: x, r: abstandZu(x, q) }; }).filter(function (r) { return r.r >= 0; })
            .sort(function (a, b) { return a.r - b.r; }).slice(0, 12).map(function (r) { return r.x; });
          aehnlich = g.length > 0;
        }
      }
      treffer = g;
      if (aehnlich) box.appendChild(el('div', { class: 'still', style: 'margin:6px 0', text: K.t('Ähnliche Begriffe') }));
      if (!g.length) { box.appendChild(el('div', { class: 'leer', text: K.t('Kein Eintrag gefunden.') })); return; }
      mehr();
    }
    such.addEventListener('input', zeigen);
    zeigen();
    return d;
  };

  A.formeln = function () {
    var d = el('div');
    d.appendChild(titelZeile(K.t('Formelsammlung'), K.t('Nach Themen sortiert, jede Formel mit einer kurzen Erklärung.')));
    var nach = {}, reihenfolge = [];
    (window.FORMELN || []).forEach(function (f) {
      if (!nach[f.kategorie]) { nach[f.kategorie] = []; reihenfolge.push(f.kategorie); }
      nach[f.kategorie].push(f);
    });
    reihenfolge.forEach(function (kat) {
      d.appendChild(abschnitt(kat, true));
      nach[kat].forEach(function (f) {
        var k = el('div', { class: 'formel' });
        k.appendChild(el('div', { class: 'f-name', text: f.name }));
        if (f.land === 'de' && K.fremdeRegion()) k.appendChild(el('span', { class: 'marke', style: 'margin:2px 0 6px;display:inline-block', text: K.t('Deutschland') }));
        k.appendChild(el('div', { class: 'f-haupt', text: f.formel }));
        if (f.erklaerung) k.appendChild(el('div', { class: 'f-erk', html: Mark.inline(f.erklaerung) }));
        if (f.variablen) k.appendChild(el('div', { class: 'f-var', html: f.variablen.map(function (v) { return '<b>' + K.htmlEsc(v[0]) + '</b> ' + K.htmlEsc(v[1]); }).join(' &nbsp;·&nbsp; ') }));
        d.appendChild(k);
      });
    });
    return d;
  };

  A.chronik = function () {
    var d = el('div');
    d.appendChild(titelZeile(K.t('Chronik der Krisen'), K.t('Krisen und Blasen seit 1637. Antippen zeigt die ausführliche Fassung.')));
    var ev = (window.CHRONIK || []);
    var dd = ev.filter(function (x) { return typeof x.rueckgang === 'number'; });
    if (dd.length) {
      d.appendChild(Viz.zeichne({
        art: 'balken', titel: K.t('Maximaler Rückgang der großen Krisen'),
        kategorien: dd.map(function (x) { return String(x.jahr); }),
        serien: [{ name: K.t('Rückgang'), werte: dd.map(function (x) { return -Math.abs(x.rueckgang); }) }],
        yEinheit: ' %', diverging: true, hoehe: 200, langeLabels: true,
        unter: K.t('Rückgang vom Höchststand bis zum Tiefpunkt, je Krise im jeweils betroffenen Markt. Die Balken folgen der Zeit, stehen aber in gleichem Abstand.')
      }));
    }
    ev.forEach(function (x) {
      d.appendChild(zeile({
        links: el('div', { style: 'width:52px;flex:none;font-size:15px;font-weight:700;font-variant-numeric:tabular-nums', text: String(x.jahr) }),
        titel: x.titel,
        unter: x.text || '',
        rechts: typeof x.rueckgang === 'number' ? '−' + K.pro(Math.abs(x.rueckgang), 0) : null,
        auf: function () {
          var b = el('div');
          b.appendChild(el('div', { class: 'still', text: String(x.jahr) }));
          b.appendChild(el('h2', { style: 'font-size:22px;margin:2px 0 10px', text: x.titel }));
          b.appendChild(el('div', { class: 'inhalt', style: 'font-size:16px', html: Mark.block(x.lang || x.text || '') }));
          if (x.lehre) {
            var kk = el('div', { class: 'kasten merk' });
            kk.appendChild(el('div', { class: 'kasten-titel', text: K.t('Die Lehre') }));
            kk.appendChild(el('div', { html: Mark.inline(x.lehre) }));
            b.appendChild(kk);
          }
          // Verweis in die passende Lektion
          var st = x.lektion ? App.lektionStelle(x.lektion) : null;
          if (st) {
            var lk = el('button', { class: 'inhalt-sprung', style: 'margin-top:12px', text: K.t('Lektion: {0}', st.l.titel) });
            lk.addEventListener('click', function () { K.blattZu(); App.gehe('lektion', { id: x.lektion }); });
            b.appendChild(lk);
          }
          var zu = el('button', { class: 'knopf haupt breit', text: K.t('Schließen') });
          zu.addEventListener('click', K.blattZu);
          b.appendChild(zu);
          K.blatt(b);
        }
      }));
    });
    return d;
  };

  A.zahlenwerk = function () {
    var d = el('div');
    d.appendChild(titelZeile(K.t('Zahlenwerk'), K.t('Die Datenreihen aus den Lektionen. Antippen oder waagerecht wischen zeigt die Werte.')));
    if (K.fremdeRegion()) d.appendChild(el('p', { class: 'still', style: 'margin:0 0 10px', text: K.t('Reihen mit der Marke „Deutschland“ zeigen deutsche oder europäische Daten.') }));
    (window.REIHEN || []).forEach(function (r) {
      var spez = {};
      for (var k in (r.viz || {})) spez[k] = r.viz[k];
      spez.titel = r.titel;
      spez.unter = r.unter;
      if (r.land === 'de' && K.fremdeRegion()) d.appendChild(el('span', { class: 'marke', style: 'margin:0 0 6px;display:inline-block', text: K.t('Deutschland') }));
      d.appendChild(Viz.zeichne(spez));
      if (r.quelle) d.appendChild(el('div', { class: 'still', style: 'margin:-10px 0 20px;text-align:right', text: K.t('Quelle: {0}', r.quelle) }));
    });
    return d;
  };

  A.merksaetze = function () {
    var d = el('div');
    d.appendChild(titelZeile(K.t('Merksätze'), K.t('Die wichtigsten Regeln aus den Lektionen.')));
    if (K.fremdeRegion()) d.appendChild(el('p', { class: 'still', style: 'margin:0 0 10px', text: K.t('Karten mit der Marke „Deutschland“ nennen deutsche Steuern, Märkte oder Zahlen.') }));
    (window.MERKSAETZE || []).forEach(function (m) {
      var k = el('div', { class: 'karte' });
      k.appendChild(el('div', { style: 'font-size:18px;font-weight:600;line-height:1.45', html: Mark.inline(m.satz) }));
      if (m.land === 'de' && K.fremdeRegion()) k.appendChild(el('span', { class: 'marke', style: 'margin-top:8px;display:inline-block', text: K.t('Deutschland') }));
      // Begründung und Quelle hinter dem Merksatz, damit die Karte kurz bleibt
      if (m.warum || m.von) {
        var mehr = el('details', { class: 'karte-mehr' });
        mehr.appendChild(el('summary', { text: K.t('Begründung') }));
        if (m.warum) mehr.appendChild(el('div', { class: 'still', style: 'margin-top:8px;font-size:14px', html: Mark.inline(m.warum) }));
        if (m.von) mehr.appendChild(el('div', { class: 'still', style: 'margin-top:6px', text: K.t('– {0}', m.von) }));
        k.appendChild(mehr);
      }
      d.appendChild(k);
    });
    return d;
  };

  A.fehler = function () {
    var d = el('div');
    d.appendChild(titelZeile(K.t('Fehlerkatalog'), K.t('Häufige Fehler bei Geldanlage und Finanzplanung, jeweils mit dem besseren Vorgehen.')));
    // Fremde Region: Einträge mit deutschen Zahlen, Steuern und Einrichtungen tragen die Marke „Deutschland“
    if (K.fremdeRegion()) d.appendChild(el('p', { class: 'still', style: 'margin:0 0 10px', text: K.t('Einträge mit der Marke „Deutschland“ nennen deutsche Steuern, Zinsen und Einrichtungen, Beträge meist in Euro.') }));
    (window.FEHLER || []).forEach(function (f) {
      var k = el('div', { class: 'karte' });
      k.appendChild(el('div', { class: 'karte-titel', text: f.titel }));
      if (f.land === 'de' && K.fremdeRegion()) k.appendChild(el('span', { class: 'marke', style: 'margin-top:6px;display:inline-block', text: K.t('Deutschland') }));
      k.appendChild(el('div', { class: 'inhalt', style: 'font-size:15.5px;margin-top:6px', html: Mark.block(f.text) }));
      if (f.besser) {
        var b = el('div', { class: 'kasten tipp', style: 'margin-top:10px;margin-bottom:0;background:var(--flaeche2)' });
        b.appendChild(el('div', { class: 'kasten-titel', text: K.t('Besser') }));
        b.appendChild(el('div', { html: Mark.inline(f.besser) }));
        k.appendChild(b);
      }
      d.appendChild(k);
    });
    return d;
  };

  /* ============================================================
     SUCHE
     ============================================================ */
  A.suche = function () {
    var d = el('div');
    d.appendChild(titelZeile(K.t('Suche'), ''));
    var inp = el('input', { class: 'suchfeld', type: 'search', placeholder: K.t('Begriff, Thema, Rechner …'), autofocus: 'autofocus' });
    d.appendChild(inp);
    var box = el('div');
    d.appendChild(box);
    // Anriss fuer die Trefferliste: an einer Wortgrenze enden; k zeigt an, dass er gekuerzt ist (dann folgt die Blende)
    function anriss(s, n) {
      s = String(s || '');
      if (s.length <= n) return { t: s, k: false };
      var t = s.slice(0, n), i = t.lastIndexOf(' ');
      return { t: (i > n * 0.6 ? t.slice(0, i) : t).replace(/[\s,;:·(]+$/, ''), k: true };
    }
    function suchen() {
      var q = inp.value.trim().toLowerCase();
      box.innerHTML = '';
      if (q.length < 2) { box.appendChild(el('div', { class: 'leer', text: K.t('Mindestens zwei Zeichen.') })); return; }
      var treffer = [];
      // Glossarbegriffe (auch ihre anderen Schreibweisen), die zur Eingabe passen; ihre Positionen helfen, Lektionen zu finden
      var gTreffer = {};
      (window.GLOSSAR || []).forEach(function (gl, gi) {
        var ns = [String(gl.begriff)].concat(gl.alias || []);
        var genau = ns.some(function (n) { return n.toLowerCase() === q; });
        if (genau || ns.some(function (n) { return n.toLowerCase().indexOf(q) >= 0; })) {
          treffer.push({ x: { t: gl.begriff, s: gl.text, art: 'glossar' }, pkt: genau ? 20 : 8 });
          gTreffer[gi] = true;
        }
      });
      (window.SUCHINDEX || []).forEach(function (x) {
        var pkt = 0;
        if (x.t.toLowerCase().indexOf(q) >= 0) pkt += 10;
        if ((x.s || '').toLowerCase().indexOf(q) >= 0) pkt += 4;
        if ((x.w || '').toLowerCase().indexOf(q) >= 0) pkt += 1;
        // Feld g: Glossarbegriffe im vollen Lektionstext, nicht nur im Anfang (w)
        if (x.g && x.g.some(function (gi) { return gTreffer[gi]; })) pkt += 3;
        if (pkt) treffer.push({ x: x, pkt: pkt });
      });
      Werkzeuge.finde(q).forEach(function (r) {
        treffer.push({ x: { t: r.t, s: r.s, art: 'werkzeug', id: r.id }, pkt: r.pkt });
      });
      treffer.sort(function (a, b) { return b.pkt - a.pkt; });
      if (!treffer.length) { box.appendChild(el('div', { class: 'leer', text: K.t('Nichts gefunden.') })); return; }
      treffer.slice(0, 40).forEach(function (t) {
        var z = el('button', { class: 'treffer' });
        z.appendChild(el('b', { text: t.x.t }));
        // Vorne die Art des Treffers: Glossar, ein einzelner Rechner oder das Thema der Lektion
        var kurz = anriss(t.x.s, 110);
        var auszug = el('span', { class: 'auszug', text: t.x.art === 'glossar' ? K.t('Glossar · {0}', kurz.t) : t.x.art === 'werkzeug' ? K.t('Rechner · {0}', kurz.t) : (t.x.m || '') + ' · ' + kurz.t });
        if (kurz.k) auszug.appendChild(el('i', { class: 'blende', 'aria-hidden': 'true' }));
        z.appendChild(auszug);
        z.addEventListener('click', function () {
          if (t.x.art === 'werkzeug') App.gehe('werkzeug', { id: t.x.id });
          else if (t.x.art === 'glossar') App.begriffZeigen(t.x.t);
          else App.gehe('lektion', { id: t.x.id });
        });
        box.appendChild(z);
      });
    }
    inp.addEventListener('input', suchen);
    setTimeout(function () { try { inp.focus(); } catch (e) {} }, 60);
    return d;
  };
})();
