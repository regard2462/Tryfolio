// Finanzwissen: Rechen-Smoke-Test fuer alle Rechner. Die Funktionen aus rechner.js mit typischen Eingaben, dazu jeder
// Rechner aus werkzeuge.js und werkzeuge2.js in einem kleinen Ersatz-DOM: aufbauen, jeden Schieber an beide Enden,
// jede Auswahl und jeden Schalter durchgehen. Kein Ergebnis darf NaN, Infinity oder unendlich zeigen.
// Aufruf: node --test app/src/test/js/rechner.test.mjs  (vom Wurzelordner des Projekts)
import test from 'node:test';
import assert from 'node:assert/strict';
import { fileURLToPath } from 'node:url';
import path from 'node:path';
import fs from 'node:fs';
import vm from 'node:vm';

const hier = path.dirname(fileURLToPath(import.meta.url));
const js = path.join(hier, '..', '..', 'main', 'assets', 'finanzwissen', 'js');
const lies = (f) => fs.readFileSync(path.join(js, f), 'utf8');

/* ---------- Ersatz-DOM: nur, was die Rechner brauchen ---------- */
class Knoten {
  constructor(tag) {
    this.tagName = String(tag).toUpperCase();
    this.children = []; this.attrs = {}; this.style = {}; this.lauscher = {};
    this.text = ''; this.html = ''; this.className = ''; this.parentNode = null;
    this._value = ''; this.selected = false; this.hidden = false;
    const k = this;
    this.classList = {
      add: (c) => { if (!k.hat(c)) k.className = (k.className + ' ' + c).trim(); },
      remove: (c) => { k.className = k.className.split(/\s+/).filter((x) => x && x !== c).join(' '); },
      toggle: (c, an) => { const soll = an === undefined ? !k.hat(c) : !!an; if (soll) k.classList.add(c); else k.classList.remove(c); return soll; },
      contains: (c) => k.hat(c)
    };
  }
  hat(c) { return this.className.split(/\s+/).indexOf(c) >= 0; }
  appendChild(c) { if (c) { c.parentNode = this; this.children.push(c); } return c; }
  setAttribute(a, v) { this.attrs[a] = String(v); if (a === 'value') this._value = String(v); if (a === 'class') this.className = String(v); }
  getAttribute(a) { return a in this.attrs ? this.attrs[a] : null; }
  addEventListener(t, f) { (this.lauscher[t] = this.lauscher[t] || []).push(f); }
  removeEventListener() {}
  ausloesen(t) { (this.lauscher[t] || []).forEach((f) => f({ target: this, preventDefault() {}, stopPropagation() {} })); }
  set textContent(v) { this.text = String(v); this.children = []; }
  get textContent() { return this.text + this.children.map((c) => c.textContent).join(''); }
  set innerHTML(v) { this.html = String(v); this.children = []; this.text = ''; }
  get innerHTML() { return this.html; }
  get value() {
    if (this.tagName === 'SELECT') { const o = this.options[this.selectedIndex]; return o ? o.value : ''; }
    return this._value;
  }
  set value(v) {
    if (this.tagName === 'SELECT') { this.children.forEach((o) => { o.selected = String(o.value) === String(v); }); return; }
    this._value = String(v);
  }
  get options() { return this.children.filter((c) => c.tagName === 'OPTION'); }
  get selectedIndex() { const i = this.options.findIndex((o) => o.selected); return i < 0 ? 0 : i; }
  querySelector() { return null; }
  querySelectorAll() { return []; }
  alle(test) { const r = []; const lauf = (n) => { if (test(n)) r.push(n); n.children.forEach(lauf); }; lauf(this); return r; }
}
const document = {
  createElement: (t) => new Knoten(t),
  createTextNode: (s) => { const n = new Knoten('#text'); n.text = String(s); return n; },
  getElementById: () => new Knoten('div'),
  documentElement: new Knoten('html')
};

/* ---------- Seite laden ---------- */
function seite(speicher, suche) {
  const ctx = vm.createContext({
    document, location: { search: suche || '' }, console, Intl,
    localStorage: speicher || { getItem: () => null, setItem: () => {}, removeItem: () => {} },
    setTimeout: (f) => { f(); return 0; }, clearTimeout: () => {}
  });
  ctx.window = ctx;
  const viz = [], notizen = [], ergebnisse = [];
  ctx.Viz = { zeichne: (spez) => { viz.push(spez); return new Knoten('div'); } };
  ctx.Mark = { block: (s) => String(s), inline: (s) => String(s) };
  ctx.Bloecke = { bauen: () => new Knoten('div') };
  // Englisch: die Uebersetzungen vor den Rechnern laden (K.t liest sie beim Aufruf)
  if (/lang=en/.test(suche || '')) vm.runInContext(lies('texte-en.js'), ctx, { filename: 'texte-en.js' });
  for (const f of ['kern.js', 'rechner.js', 'werkzeuge.js']) vm.runInContext(lies(f), ctx, { filename: f });
  // Ergebnisfelder und Hinweise mitschreiben
  const ui = ctx.Werkzeuge.ui;
  const ergebnis = ui.ergebnis, notiz = ui.notiz;
  ui.ergebnis = function (w) { const e = ergebnis(w); const s = e.setzen; e.setzen = function (f) { ergebnisse.push(f.filter(Boolean)); return s(f); }; return e; };
  ui.notiz = function (w, t, art) { const n = notiz(w, t, art); const s = n.setzen; notizen.push(t); n.setzen = function (x) { notizen.push(x); return s(x); }; return n; };
  vm.runInContext(lies('werkzeuge2.js'), ctx, { filename: 'werkzeuge2.js' });
  return { ctx, R: ctx.R, K: ctx.K, W: ctx.Werkzeuge, viz, notizen, ergebnisse };
}

function bauen(s, id) {
  const w = new Knoten('div');
  s.W.aktiv = id;
  try { s.W.liste[id].bauen(w, {}); } finally { s.W.aktiv = null; }
  return w;
}

const KAPUTT = /NaN|Infinity|∞/;
// Alle Zahlen in einer Diagrammbeschreibung endlich?
function zahlenEndlich(x, weg) {
  if (typeof x === 'number') { if (!isFinite(x)) return weg; return null; }
  if (Array.isArray(x)) { for (let i = 0; i < x.length; i++) { const r = zahlenEndlich(x[i], weg + '[' + i + ']'); if (r) return r; } return null; }
  if (x && typeof x === 'object') { for (const k of Object.keys(x)) { const r = zahlenEndlich(x[k], weg + '.' + k); if (r) return r; } }
  return null;
}
function pruefen(s, id, wo, strengDefault) {
  const felder = s.ergebnisse[s.ergebnisse.length - 1] || [];
  for (const f of felder) {
    assert.ok(!KAPUTT.test(String(f.wert)), id + ' ' + wo + ': ' + f.label + ' = ' + f.wert);
    if (strengDefault) assert.notEqual(String(f.wert), '–', id + ' ' + wo + ': ' + f.label);
  }
  for (const n of s.notizen) assert.ok(!KAPUTT.test(String(n)), id + ' ' + wo + ': Hinweis ' + n);
  for (const v of s.viz) {
    const r = zahlenEndlich(v, 'viz');
    assert.equal(r, null, id + ' ' + wo + ': ' + r + ' in ' + (v.titel || v.art));
  }
  s.viz.length = 0;
}

/* ---------- 1. Funktionen aus rechner.js ---------- */
test('rechner.js: typische Eingaben ergeben endliche Zahlen', () => {
  const s = seite();
  const R = s.R;
  const endlich = (x, name) => assert.ok(typeof x === 'number' && isFinite(x), name + ' = ' + x);
  endlich(R.endwert(1000, 5, 10), 'endwert');
  endlich(R.barwert(1000, 5, 10), 'barwert');
  endlich(R.sparplan(1000, 100, 6, 20), 'sparplan');
  endlich(R.sparplan(0, 100, 0, 20, true), 'sparplan ohne Zins');
  endlich(R.sparplanVerlauf(1000, 250, 7, 30, 2).endwert, 'sparplanVerlauf');
  endlich(R.rateFuerZiel(500000, 0, 6, 25), 'rateFuerZiel');
  endlich(R.rateFuerZiel(100000, 0, 0, 10), 'rateFuerZiel ohne Zins');
  endlich(R.regel72(6), 'regel72');
  endlich(R.cagr(100, 200, 10), 'cagr');
  endlich(R.realzins(5, 2), 'realzins');
  endlich(R.npv([-1000, 300, 400, 500], 5), 'npv');
  endlich(R.irr([-1000, 300, 400, 500]), 'irr');
  const t = R.tilgungsplan(350000, 3.6, 2, 30, 0);
  endlich(t.rate, 'tilgungsplan'); endlich(t.zinsSumme, 'tilgungsplan Zinsen');
  endlich(R.laufzeitMitSonder(350000, 3.6, 2, 5000), 'laufzeitMitSonder');
  endlich(R.laufzeitJahre(350000, 3.6, 2), 'laufzeitJahre');
  endlich(R.anleiheKurs(100, 2.5, 3, 10, 1), 'anleiheKurs');
  endlich(R.anleiheRendite(95, 100, 2.5, 10, 1), 'anleiheRendite');
  endlich(R.duration(100, 2.5, 3, 10, 1).modified, 'duration');
  const o = R.blackScholes(100, 100, 0.25, 25, 2.5, 0, 'call');
  ['preis', 'delta', 'gamma', 'vega', 'theta', 'rho'].forEach((k) => endlich(o[k], 'blackScholes ' + k));
  endlich(R.blackScholes(100, 110, 0.5, 30, 2, 1, 'put').preis, 'blackScholes put');
  endlich(R.kapSteuer(10000, { teilfreistellung: 30, pauschbetrag: 1000, kirche: 9 }).gesamt, 'kapSteuer');
  endlich(R.vorabpauschale(50000, 54000, 3.2, 0, 30).vorabpauschale, 'vorabpauschale');
  endlich(R.einkommensteuer(45000), 'einkommensteuer');
  endlich(R.soli(30000, false), 'soli');
  endlich(R.grenzsteuersatz(45000), 'grenzsteuersatz');
  endlich(R.portfolioRendite([0.7, 0.3], [7, 2.5]), 'portfolioRendite');
  endlich(R.portfolioVola([0.7, 0.3], [17, 4], [[1, 0.1], [0.1, 1]]), 'portfolioVola');
  endlich(R.sharpe(6, 12, 2), 'sharpe');
  endlich(R.maxDrawdown([100, 120, 80, 130]), 'maxDrawdown');
  endlich(R.erholung(-50), 'erholung');
  const m = R.monteCarlo({ start: 20000, jaehrlich: 6000, rendite: 7, vola: 17, jahre: 25, pfade: 200, saat: 99 });
  endlich(m.median, 'monteCarlo'); endlich(m.pleiteQuote, 'monteCarlo pleite');
  endlich(R.entnahmeTest(800000, 4, [7, -10, 12], 2, 30).endwert, 'entnahmeTest');
  endlich(R.kgv(100, 6.5), 'kgv');
  endlich(R.dividendenrendite(2.4, 100), 'dividendenrendite');
  const d = R.dcf({ fcf: 1000, wachstum1: 6, wachstumEwig: 2, wacc: 8.5, jahre: 10, nettoschulden: 2000, aktien: 250 });
  assert.equal(d.gueltig, true);
  endlich(d.jeAktie, 'dcf');
  endlich(R.wacc(60, 9, 4, 30), 'wacc');
  endlich(R.capm(2.5, 1.1, 5), 'capm');
  endlich(R.positionsgroesse(50000, 1, 100, 92).stueck, 'positionsgroesse');
  endlich(R.erwartungswert(45, 2, 1), 'erwartungswert');
  endlich(R.kelly(45, 2), 'kelly');
  endlich(R.kaufkraft(1000, 2, 10), 'kaufkraft');
  const k = R.kennzahlen({ kurs: 100, gewinn: 6.5, buch: 32, umsatz: 55, dividende: 2.4, wachstum: 8 });
  ['kgv', 'kbv', 'kuv', 'divRendite', 'payout', 'peg', 'roe', 'gewinnRendite'].forEach((x) => endlich(k[x], 'kennzahlen ' + x));
  const sch = R.schuldenTilgen([{ name: 'a', betrag: 2000, zins: 11.5, mindest: 50 }], 500);
  endlich(sch.zins, 'schuldenTilgen');
});

/* ---------- 2. Die drei Rechenfehler ---------- */
test('F1 Schuldenabbau: Rate, die nicht tilgt, wird erkannt', () => {
  const s = seite();
  const schulden = [{ name: 'Dispo', betrag: 2000, zins: 11.5, mindest: 50 }, { name: 'Auto', betrag: 9000, zins: 6.9, mindest: 180 }, { name: 'Karte', betrag: 800, zins: 18, mindest: 25 }];
  const zuWenig = s.R.schuldenTilgen(schulden, 50, (a, b) => b.zins - a.zins);
  assert.equal(zuWenig.offen, true);
  assert.equal(zuWenig.zinsGedeckt, false);
  assert.equal(zuWenig.monate, 600);
  const reicht = s.R.schuldenTilgen(schulden, 500, (a, b) => b.zins - a.zins);
  assert.equal(reicht.offen, false);
  assert.ok(reicht.monate < 60);
  // Im Rechner: keine "600 Mon.", sondern der klare Hinweis
  const w = bauen(s, 'schulden');
  const schieber = w.alle((n) => n.tagName === 'INPUT' && n.attrs.type === 'range')[0];
  schieber.value = '50'; schieber.ausloesen('input');
  const felder = s.ergebnisse[s.ergebnisse.length - 1];
  assert.ok(!felder.some((f) => /600/.test(String(f.wert))), JSON.stringify(felder));
  assert.equal(felder[0].wert, 'über 50 J.');
  assert.ok(/decken nicht einmal die Zinsen/.test(s.notizen[s.notizen.length - 1]));
});

test('F2 Kennzahlen: bei Verlust kein gruenes KGV', () => {
  const s = seite();
  const k = s.R.kennzahlen({ kurs: 100, gewinn: -2, buch: 32, umsatz: 55, dividende: 0, wachstum: 8 });
  assert.equal(k.verlust, true);
  assert.ok(Number.isNaN(k.kgv));
  assert.ok(Number.isNaN(k.peg));
  const w = bauen(s, 'kennzahlen');
  const gewinn = w.alle((n) => n.tagName === 'INPUT' && n.attrs.inputmode === 'decimal')[1];
  gewinn.value = '-2'; gewinn.ausloesen('input');
  const felder = s.ergebnisse[s.ergebnisse.length - 2];
  assert.equal(felder[0].wert, 'Verlust');
  assert.equal(felder[0].label, 'KGV nicht aussagekräftig');
  assert.ok(!felder[0].farbe);
  gewinn.value = '0'; gewinn.ausloesen('input');
  assert.equal(s.ergebnisse[s.ergebnisse.length - 2][0].wert, 'Verlust');
});

test('F3 DCF: Wachstum ueber den Kapitalkosten wird erklaert', () => {
  const s = seite();
  assert.equal(s.R.dcf({ fcf: 1000, wachstum1: 6, wachstumEwig: 4, wacc: 3.5, jahre: 10, aktien: 250 }).gueltig, false);
  const w = bauen(s, 'dcf');
  const sch = w.alle((n) => n.tagName === 'INPUT' && n.attrs.type === 'range');
  sch[2].value = '4'; sch[2].ausloesen('input');
  sch[3].value = '3'; sch[3].ausloesen('input');
  const felder = s.ergebnisse[s.ergebnisse.length - 1];
  assert.ok(felder.every((f) => f.wert === '–'));
  assert.ok(/nicht unter den Kapitalkosten/.test(s.notizen[s.notizen.length - 1]));
  // Knapp darueber: wieder ein Wert, das Balkendiagramm laesst ungueltige Kapitalkosten weg
  sch[3].value = '5'; sch[3].ausloesen('input');
  assert.ok(s.ergebnisse[s.ergebnisse.length - 1].every((f) => f.wert !== '–' && !KAPUTT.test(f.wert)));
});

/* ---------- 3. Eingaben bleiben erhalten ---------- */
test('Eingaben der Rechner werden gemerkt und beim naechsten Aufbau gesetzt', () => {
  const ablage = {};
  const speicher = { getItem: (k) => (k in ablage ? ablage[k] : null), setItem: (k, v) => { ablage[k] = String(v); }, removeItem: (k) => { delete ablage[k]; } };
  const s = seite(speicher);
  let w = bauen(s, 'zinseszins');
  let sch = w.alle((n) => n.tagName === 'INPUT' && n.attrs.type === 'range');
  sch[1].value = '1000'; sch[1].ausloesen('input');
  assert.equal(s.K.st.werkzeugStand.zinseszins.rate, 1000);
  assert.ok(JSON.parse(ablage['finanzwissen.v1']).werkzeugStand.zinseszins.rate === 1000);
  w = bauen(s, 'zinseszins');
  sch = w.alle((n) => n.tagName === 'INPUT' && n.attrs.type === 'range');
  assert.equal(sch[1].value, '1000');
  // Neuer Start der Seite liest den Stand aus dem Speicher
  const s2 = seite(speicher);
  const w2 = bauen(s2, 'zinseszins');
  assert.equal(w2.alle((n) => n.tagName === 'INPUT' && n.attrs.type === 'range')[1].value, '1000');
  // Schalter und Auswahl
  const a = bauen(s2, 'abgeltungsteuer');
  const knopf = a.alle((n) => n.tagName === 'BUTTON' && n.textContent === 'zusammen 2.000 €')[0];
  assert.ok(knopf, 'Knopf zusammen 2.000 €');
  knopf.ausloesen('click');
  const auswahl = a.alle((n) => n.tagName === 'SELECT')[0];
  auswahl.value = '60'; auswahl.ausloesen('change');
  assert.equal(s2.K.st.werkzeugStand.abgeltungsteuer.pausch, 2000);
  assert.equal(s2.K.st.werkzeugStand.abgeltungsteuer.art, 60);
  const a2 = bauen(s2, 'abgeltungsteuer');
  assert.ok(a2.alle((n) => n.tagName === 'BUTTON' && n.textContent === 'zusammen 2.000 €')[0].hat('an'));
  assert.equal(a2.alle((n) => n.tagName === 'SELECT')[0].value, '60');
  // Unpassende gemerkte Werte gelten nicht (Bereich, Auswahl), die Voreinstellung bleibt
  s2.K.st.werkzeugStand.zinseszins.rate = 999999;
  s2.K.st.werkzeugStand.abgeltungsteuer.pausch = 1234;
  assert.equal(bauen(s2, 'zinseszins').alle((n) => n.tagName === 'INPUT' && n.attrs.type === 'range')[1].value, '250');
  assert.ok(bauen(s2, 'abgeltungsteuer').alle((n) => n.tagName === 'BUTTON' && n.textContent === 'einzeln 1.000 €')[0].hat('an'));
  // Vergessen
  s2.W.vergessen('zinseszins');
  assert.equal(s2.W.gemerkt('zinseszins'), false);
  // Ohne Speicher (Schreibfehler) laeuft alles weiter
  const s3 = seite({ getItem: () => { throw new Error('gesperrt'); }, setItem: () => { throw new Error('voll'); }, removeItem: () => {} });
  const w3 = bauen(s3, 'sparziel');
  const x = w3.alle((n) => n.tagName === 'INPUT' && n.attrs.type === 'range')[0];
  x.value = '100000'; x.ausloesen('input');
});

/* ---------- 4. Jeder Rechner im Ersatz-DOM ---------- */
test('alle 26 Rechner sind angemeldet', () => {
  const s = seite();
  assert.equal(s.W.reihenfolge.length, 26);
  assert.equal(new Set(s.W.reihenfolge).size, 26);
});

const ids = seite().W.reihenfolge;
for (const id of ids) {
  test('Rechner ' + id + ': Aufbau und alle Eingaben ohne NaN oder Infinity', () => {
    const s = seite();
    const w = bauen(s, id);
    assert.ok(s.ergebnisse.length > 0 || s.viz.length > 0, id + ' rechnet beim Aufbau nicht');
    pruefen(s, id, 'Voreinstellung', true);
    const hinweis = s.W.liste[id].hinweis;
    if (hinweis) assert.ok(!KAPUTT.test(typeof hinweis === 'function' ? hinweis() : hinweis));
    for (const inp of w.alle((n) => n.tagName === 'INPUT' && n.attrs.type === 'range')) {
      const vorher = inp.value;
      for (const v of [inp.attrs.min, inp.attrs.max, vorher]) {
        inp.value = v; inp.ausloesen('input');
        pruefen(s, id, 'Schieber auf ' + v, false);
      }
    }
    for (const inp of w.alle((n) => n.tagName === 'INPUT' && n.attrs.type === 'number')) {
      const vorher = inp.value;
      for (const v of ['0', '-5', '1000000', vorher]) {
        inp.value = v; inp.ausloesen('input');
        pruefen(s, id, 'Zahl ' + v, false);
      }
    }
    for (const sel of w.alle((n) => n.tagName === 'SELECT')) {
      for (const o of sel.options) { sel.value = o.value; sel.ausloesen('change'); pruefen(s, id, 'Auswahl ' + o.value, false); }
    }
    for (const b of w.alle((n) => n.tagName === 'BUTTON')) { b.ausloesen('click'); pruefen(s, id, 'Schalter ' + b.textContent, false); }
  });
}

test('Pauschbetrag der Knoepfe kommt aus der Jahrestabelle', () => {
  const s = seite();
  s.R.heute = () => new Date('2027-06-01T12:00:00Z');
  s.R.steuerwerteEinmischen({ jahre: { 2027: { pauschbetrag: 1100, pauschbetragPaar: 2200 } } });
  const a = bauen(s, 'abgeltungsteuer');
  const texte = a.alle((n) => n.tagName === 'BUTTON').map((b) => b.textContent);
  assert.ok(texte.includes('einzeln 1.100 €') && texte.includes('zusammen 2.200 €'), texte.join(' | '));
  const v = bauen(s, 'vorabpauschale');
  assert.ok(v.alle((n) => n.tagName === 'BUTTON').some((b) => b.textContent === '2.200 €'));
  // Hinweis zum Tarif mit dem Jahr des Tarifs (2027 ohne eigenen: 2026)
  assert.match(s.W.liste.netto.hinweis(), /Grundtarif 2026/);
});

test('Rechner nach Land: deutsche Steuer-, Renten- und Immobilienrechner nur bei Deutschland, sonst unter Andere Laender', () => {
  const s = seite();
  for (const id of ['abgeltungsteuer', 'vorabpauschale', 'netto', 'rente', 'kredit', 'mietrendite', 'kaufenMieten']) {
    const t = s.W.liste[id];
    assert.equal(t.land, 'de', id);
    assert.ok(s.W.sichtbarFuer(t, 'de'), id + ' bei Deutschland');
    assert.ok(!s.W.sichtbarFuer(t, 'us'), id + ' bei den USA');
    assert.ok(s.W.sichtbarFuer(t, ''), id + ' ohne Land der App');
  }
  // Rechner ohne Landesbezug bleiben fuer jedes Land in der Hauptliste
  const frei = Object.values(s.W.liste).filter((t) => !t.land);
  assert.ok(frei.length >= 15);
  assert.ok(frei.every((t) => s.W.sichtbarFuer(t, 'us') && s.W.sichtbarFuer(t, 'de')));
});

test('Rechnerliste: kein Eintrag beginnt mit Berechnet', () => {
  const s = seite();
  for (const t of Object.values(s.W.liste)) assert.ok(!/^Berechnet\b/.test(t.unter), t.id + ': ' + t.unter);
});

/* ---------- Fassung 0.81: Runde 5 Finanzwissen ---------- */
const regler = (w) => w.alle((n) => n.tagName === 'INPUT' && n.attrs.type === 'range');
const feuer = (n, art, e) => (n.lauscher[art] || []).forEach((f) => f(e || {}));
const finger = (x, y) => ({ touches: [{ clientX: x, clientY: y }] });

test('081 Positionsgroesse: Verlust am Stop aus der gerundeten Stueckzahl', () => {
  const s = seite();
  const p = s.R.positionsgroesse(50000, 1, 100, 92);
  assert.equal(p.stueck, 62);
  assert.equal(p.verlust, 496);          // 62 x 8, nicht das Budget von 500
  assert.equal(p.risikoEuro, 500);
  assert.equal(s.R.positionsgroesse(50000, 1, 100, 100).verlust, 0);
  bauen(s, 'position');
  const felder = s.ergebnisse[s.ergebnisse.length - 1];
  const f = felder.find((x) => x.label === 'Verlust am Stop');
  assert.equal(f.wert, '496 €');
});

test('081 Grenzsteuersatz mit einer Nachkommastelle exakt', () => {
  const s = seite();
  const R = s.R;
  assert.equal(R.grenzsteuersatz(45000).toFixed(1), '33.4');
  assert.equal(R.grenzsteuersatz(66000).toFixed(1), '40.7');
  assert.equal(R.grenzsteuersatz(10000), 0);
  assert.equal(R.grenzsteuersatz(100000).toFixed(1), '42.0');
  assert.equal(R.grenzsteuersatz(300000).toFixed(1), '45.0');
  // Steigung der Steuerkurve ueber einen groesseren Abschnitt stimmt mit dem Satz ueberein (Zonenmitten)
  for (const x of [14000, 30000, 45000, 60000, 66000, 150000]) {
    const steigung = (R.einkommensteuer(x + 1000) - R.einkommensteuer(x - 1000)) / 2000 * 100;
    assert.ok(Math.abs(steigung - R.grenzsteuersatz(x)) < 0.6, x + ': ' + steigung + ' gegen ' + R.grenzsteuersatz(x));
  }
  // Im Rechner: 33,4 % statt 34,0 %
  const w = bauen(s, 'netto');
  const felder = s.ergebnisse[s.ergebnisse.length - 1];
  assert.equal(felder.find((x) => x.label === 'Grenzsteuersatz').wert, '33,4 %');
  const zve = regler(w)[0];
  zve.value = '66000'; zve.ausloesen('input');
  assert.equal(s.ergebnisse[s.ergebnisse.length - 1].find((x) => x.label === 'Grenzsteuersatz').wert, '40,7 %');
});

test('081 Regler: Scrollen ueber dem Regler stellt den Wert zurueck, Tippen und waagerechtes Ziehen bleiben', () => {
  const s = seite();
  const w = bauen(s, 'entnahme');
  const alle = regler(w);
  assert.ok(alle.length >= 5);
  // Jeder Regler der App entsteht ueber ui.schieber und traegt den Schutz
  for (const inp of alle) assert.ok((inp.lauscher.touchstart || []).length === 1 && (inp.lauscher.touchcancel || []).length === 1);
  const inp = alle[0];
  const vorher = inp.value;
  const rechnungen = s.ergebnisse.length;
  // Senkrechter Zug: der Wert springt unter dem Finger, dann holt der Schutz den alten zurueck
  feuer(inp, 'touchstart', finger(100, 300));
  inp.value = String(parseFloat(vorher) - 5); inp.ausloesen('input');
  feuer(inp, 'touchmove', finger(102, 330));
  assert.equal(inp.value, vorher);
  assert.ok(s.ergebnisse.length > rechnungen, 'Ergebnis wird neu gerechnet');
  assert.equal(s.K.st.werkzeugStand.entnahme[inp.attrs.name || Object.keys(s.K.st.werkzeugStand.entnahme)[0]] !== undefined, true);
  feuer(inp, 'touchend');
  // Abbruch durch das System (Seite rollt): auch zurueck
  feuer(inp, 'touchstart', finger(100, 300));
  inp.value = String(parseFloat(vorher) + 5); inp.ausloesen('input');
  feuer(inp, 'touchcancel');
  assert.equal(inp.value, vorher);
  // Tippen ohne Bewegung
  feuer(inp, 'touchstart', finger(100, 300));
  inp.value = String(parseFloat(vorher) + 5); inp.ausloesen('input');
  feuer(inp, 'touchend');
  assert.equal(inp.value, String(parseFloat(vorher) + 5));
  // Waagerechtes Ziehen
  const jetzt = inp.value;
  feuer(inp, 'touchstart', finger(100, 300));
  inp.value = String(parseFloat(jetzt) + 3); inp.ausloesen('input');
  feuer(inp, 'touchmove', finger(140, 304));
  feuer(inp, 'touchmove', finger(160, 330));   // spaeter senkrecht: die Art steht schon fest
  feuer(inp, 'touchend');
  assert.equal(inp.value, String(parseFloat(jetzt) + 3));
});

test('081 Waehrung: Rechner ohne deutsches Recht folgen der Anzeigewaehrung, deutsche bleiben in Euro', () => {
  const s = seite(null, '?region=ch&waehrung=CHF&heim=CHF');
  assert.equal(s.K.waehrung, 'CHF');
  assert.equal(s.K.wz, '€');   // ausserhalb eines Rechners bleibt alles in Euro
  s.K.wzSetzen(s.W.folgtAnzeigewaehrung(s.W.liste.position));
  assert.equal(s.K.eur(1234, 0), '1.234 CHF');
  bauen(s, 'position');
  const felder = s.ergebnisse[s.ergebnisse.length - 1];
  assert.equal(felder.find((x) => x.label === 'Verlust am Stop').wert, '496 CHF');
  const labels = bauen(s, 'position').alle((n) => n.tagName === 'LABEL').map((n) => n.textContent);
  assert.ok(labels.some((t) => /Einstiegskurs \(CHF\)/.test(t)), labels.join('|'));
  s.K.wzSetzen(false);
  assert.equal(s.K.eur(1234, 0), '1.234 €');
  assert.ok(!s.W.folgtAnzeigewaehrung(s.W.liste.abgeltungsteuer));
  assert.ok(!s.W.folgtAnzeigewaehrung(s.W.liste.kredit));
  // Zeichen statt Code, wo es eines gibt
  const us = seite(null, '?region=us&waehrung=USD');
  us.K.wzSetzen(true);
  assert.equal(us.K.eur(1234, 0), '1.234 $');
  assert.equal(us.K.eurKurz(2.5e6), '2,50 Mio. $');
  // Englisch: Zeichen vor die Zahl, Code mit Leerzeichen
  const en = seite(null, '?lang=en&waehrung=CHF');
  en.K.wzSetzen(true);
  assert.equal(en.K.eur(1234, 0), 'CHF 1,234');
  assert.equal(en.K.mitEinheit('1.2', ' Mio. €'), 'CHF 1.2m');
  const en2 = seite(null, '?lang=en&waehrung=USD');
  en2.K.wzSetzen(true);
  assert.equal(en2.K.eur(-50, 0), '-$50');
  // Ohne Angabe: Euro
  const e0 = seite();
  e0.K.wzSetzen(true);
  assert.equal(e0.K.eur(1234, 0), '1.234 €');
});

test('081 Waehrungseffekt nennt die Heimatwaehrung statt Euro-Anleger', () => {
  const de = seite(null, '?region=us&waehrung=USD&heim=USD');
  assert.match(de.W.liste.waehrung.unter, /Dollar-Anleger/);
  assert.doesNotMatch(de.W.liste.waehrung.unter, /Euro/);
  bauen(de, 'waehrung');
  assert.equal(de.ergebnisse[de.ergebnisse.length - 1][2].label, 'in Dollar');
  assert.match(de.W.liste.waehrung.hinweis(), /„in Dollar währungsgesicherter“/);
  const ch = seite(null, '?region=ch&waehrung=EUR&heim=CHF');
  assert.match(ch.W.liste.waehrung.unter, /Franken-Anleger/);
  const eu = seite();
  assert.match(eu.W.liste.waehrung.unter, /Euro-Anleger/);
  const en = seite(null, '?lang=en&region=us&waehrung=USD&heim=USD');
  assert.match(en.W.liste.waehrung.unter, /dollar investor/);
});

test('081 Deutsche Rechner (Darlehen, Immobilie, Steuern) stehen bei fremder Region unter Andere Laender', () => {
  const s = seite();
  for (const id of ['abgeltungsteuer', 'vorabpauschale', 'netto', 'rente', 'kredit', 'mietrendite', 'kaufenMieten']) {
    assert.equal(s.W.liste[id].land, 'de', id);
    assert.ok(!s.W.sichtbarFuer(s.W.liste[id], 'us'), id);
    assert.ok(s.W.sichtbarFuer(s.W.liste[id], 'de'), id);
  }
});

test('081 Suche findet Rechner ueber Titel, Stichworte und Unterzeile', () => {
  const s = seite();
  const ids = (q) => s.W.finde(q).map((x) => x.id);
  assert.ok(ids('Black').includes('option'));
  assert.ok(ids('black scholes').includes('option'));
  assert.ok(ids('Black-Scholes').includes('option'));
  assert.ok(ids('Greeks').includes('option'));
  assert.ok(ids('Delta').includes('option'));
  assert.ok(ids('kelly').includes('kelly'));
  assert.ok(ids('stop loss').includes('position'));
  assert.ok(ids('Hypothek').includes('kredit'));
  assert.ok(ids('Grenzsteuersatz').includes('netto'));
  assert.ok(ids('KGV').includes('kennzahlen'));
  assert.ok(ids('Wechselkurs').includes('waehrung'));
  // Titel vor Stichwort vor Unterzeile
  assert.equal(s.W.finde('Rebalancing')[0].id, 'rebalancing');
  assert.equal(s.W.finde('a').length, 0);
  assert.equal(s.W.finde('zzzzqq').length, 0);
  // Jeder Rechner hat Stichworte
  for (const t of Object.values(s.W.liste)) assert.ok(t.stichworte && t.stichworte.length > 10, t.id);
  const en = seite(null, '?lang=en');
  const eids = (q) => en.W.finde(q).map((x) => x.id);
  assert.ok(eids('mortgage').includes('kredit'));
  assert.ok(eids('black scholes').includes('option'));
  assert.ok(eids('expected value').includes('kelly'));
});

test('081 Englisch: kein Rechner und keine neue Meldung ohne Uebersetzung', () => {
  const s = seite(null, '?lang=en&region=us&waehrung=CHF&heim=EUR');
  for (const id of s.W.reihenfolge) { s.K.wzSetzen(s.W.folgtAnzeigewaehrung(s.W.liste[id])); bauen(s, id); }
  const fehlend = Object.keys(s.K.fehlend);
  assert.equal(fehlend.length, 0, fehlend.join(' | '));
  for (const k of ['Deutschland', 'Beschreibt Deutschland', 'Für die USA', 'Deutschland: rechnet nach deutschem Recht und in Euro.']) {
    assert.ok(Object.prototype.hasOwnProperty.call(s.ctx.TEXTE_EN, k), k);
  }
});

/* ---------- 081 Restrunde 2 ---------- */
test('081R2 Zahlenfelder lesen Dezimalkomma (deutsch) und Dezimalpunkt (englisch)', () => {
  const de = seite().W.zahlLesen;
  assert.equal(de('6,5'), 6.5);
  assert.equal(de('6.5'), 6.5);
  assert.equal(de('1.000'), 1000);
  assert.equal(de('1.234,56'), 1234.56);
  assert.equal(de('-2'), -2);
  assert.equal(de('−2,5'), -2.5);
  assert.ok(Number.isNaN(de('')));
  assert.ok(Number.isNaN(de('abc')));
  assert.ok(Number.isNaN(de('1,2,3')));
  const en = seite(null, '?lang=en').W.zahlLesen;
  assert.equal(en('1,234.5'), 1234.5);
  assert.equal(en('6.5'), 6.5);
});

test('081R2 Portfolio-Simulation: oberes Zehntel liegt beim Wert der Rechnung mit sehr vielen Pfaden (rund 870 Tsd.)', () => {
  const R = seite().R;
  // Dieselben Eingaben wie im Rechner (20 Tsd., 6 Tsd. je Jahr, 7 %, 17 %, 25 Jahre). Mit 200.000 Pfaden: Median 407, unteres Zehntel 198, oberes 870 Tsd.
  const m = R.monteCarlo({ start: 20000, jaehrlich: 6000, rendite: 7, vola: 17, jahre: 25, pfade: 3000, saat: 31676 });
  assert.ok(m.gut > 840000 && m.gut < 900000, 'oberes Zehntel ' + m.gut);
  assert.ok(m.median > 395000 && m.median < 420000, 'Median ' + m.median);
  assert.ok(m.schlecht > 185000 && m.schlecht < 210000, 'unteres Zehntel ' + m.schlecht);
});

test('081R2 Regler: 1 Jahr in der Einzahl, auch deutsch', () => {
  const s = seite();
  const w = bauen(s, 'zinseszins');
  const dauer = w.alle((n) => n.tagName === 'INPUT' && n.attrs.type === 'range' && n.attrs.max === '50' && n.attrs.min === '1')[0];
  assert.ok(dauer, 'Regler Anlagedauer');
  dauer.value = '1'; dauer.ausloesen('input');
  const texte = w.alle((n) => n.tagName === 'B').map((n) => n.textContent);
  assert.ok(texte.some((t) => /(^|\s)1 Jahr$/.test(t)), texte.join('|'));
  assert.ok(!texte.some((t) => /1 Jahre/.test(t)), texte.join('|'));
});

test('081R2 Kelly: bei negativem Erwartungswert steht der Hinweis, sonst nicht', () => {
  const s = seite();
  const w = bauen(s, 'kelly');
  const hinweis = () => w.alle((n) => n.className && n.className.indexOf('kasten warn') >= 0)[0];
  assert.equal(hinweis().style.display, 'none');
  const quote = w.alle((n) => n.tagName === 'INPUT' && n.attrs.type === 'range')[0];
  quote.value = '20'; quote.ausloesen('input');
  assert.equal(hinweis().style.display, '');
  assert.ok(/negativ/.test(hinweis().textContent + hinweis().children.map((c) => c.html).join('')));
});

test('081R2 Entnahmeplan: schlechtes Zehntel statt schlechte Faelle, ein aufgebrauchtes Depot steht als Wort', () => {
  const s = seite();
  bauen(s, 'entnahme');
  const f = s.ergebnisse[s.ergebnisse.length - 1];
  assert.equal(f[3].label, 'schlechtes Zehntel');
  assert.ok(!/schlechte Fälle/.test(JSON.stringify(f)));
  assert.ok(f[3].wert === 'aufgebraucht' || /\d/.test(f[3].wert), f[3].wert);
});

test('081R2 Optionspreis: Break-even bei Verfall und der Hinweis zu US-Optionen', () => {
  const s = seite();
  bauen(s, 'option');
  const f = s.ergebnisse[s.ergebnisse.length - 2];
  assert.ok(f.some((x) => x.label === 'Break-even bei Verfall' && !KAPUTT.test(x.wert)), JSON.stringify(f));
  assert.ok(s.notizen.some((t) => /100 Aktien/.test(t)));
});

test('081R2 Diagramme mit Linien tragen Achsentitel', () => {
  const s = seite();
  for (const id of ['sparziel', 'inflation', 'position', 'netto', 'anleihe', 'option', 'korrelation', 'kelly', 'kaufenMieten', 'rebalancing']) {
    bauen(s, id);
    const linien = s.viz.filter((v) => v.art === 'linie');
    assert.ok(linien.length > 0, id);
    for (const v of linien) assert.ok(v.xLabel && v.yLabel, id + ': Achsentitel fehlen');
    s.viz.length = 0;
  }
});

test('Paket 3 Monte Carlo: kein Depot wird negativ, auch bei hoher Schwankung', () => {
  const R = seite().R;
  // 35 % Schwankung ohne Rendite: ein Jahr mit Rendite unter -100 % kommt in 3.000 Pfaden ueber 45 Jahre vor.
  // Ein Jahr verliert hoechstens alles; ohne diese Grenze drehte sich das Vorzeichen des Depots.
  const m = R.monteCarlo({ start: 20000, jaehrlich: 0, rendite: 0, vola: 35, jahre: 45, pfade: 3000, saat: 7 });
  for (const w of m.ende) assert.ok(w >= 0, 'Endwert ' + w);
  assert.ok(m.p5.every((w) => w >= 0), 'p5 negativ');
  // Die Verteilung bleibt sonst unveraendert: gleiches Saatkorn, gleiche Median-Groessenordnung wie vorher
  const n = R.monteCarlo({ start: 20000, jaehrlich: 6000, rendite: 7, vola: 17, jahre: 25, pfade: 500, saat: 99 });
  assert.ok(n.median > 100000 && n.median < 1000000, 'Median ' + n.median);
});

test('Paket 3 Vorabpauschale: null Monate im Besitz ergeben keine Vorabpauschale', () => {
  const R = seite().R;
  const voll = R.vorabpauschale(50000, 54000, 3.2, 0, 30);
  const keine = R.vorabpauschale(50000, 54000, 3.2, 0, 30, 0);
  const halb = R.vorabpauschale(50000, 54000, 3.2, 0, 30, 6);
  assert.ok(voll.vorabpauschale > 0);
  assert.equal(keine.vorabpauschale, 0);
  assert.ok(Math.abs(halb.vorabpauschale - voll.vorabpauschale / 2) < 1e-9);
  // zwoelf und mehr Monate: volles Jahr, ohne Angabe ebenso
  assert.equal(R.vorabpauschale(50000, 54000, 3.2, 0, 30, 12).vorabpauschale, voll.vorabpauschale);
});

test('P2 Kennzahlen-Rechner: bei negativem Buchwert stehen KBV und Eigenkapitalrendite als Strich, nie als Zahl oder NaN', () => {
  const s = seite();
  const w = bauen(s, 'kennzahlen');
  const felder = w.alle((n) => n.tagName === 'INPUT' && n.attrs.inputmode === 'decimal');
  const buch = felder[2], gewinn = felder[1];
  buch.value = '-10'; buch.ausloesen('input');
  gewinn.value = '-2'; gewinn.ausloesen('input');
  const f1 = s.ergebnisse[s.ergebnisse.length - 2], f2 = s.ergebnisse[s.ergebnisse.length - 1];
  const kbv = f1.find((x) => x.label === 'KBV'), roe = f2.find((x) => x.label === 'Eigenkapitalrendite');
  assert.equal(kbv.wert, '–');
  assert.equal(roe.wert, '–');
  assert.ok(!roe.farbe);
  for (const x of f1.concat(f2)) assert.ok(!KAPUTT.test(String(x.wert)), x.label + ' = ' + x.wert);
  // Mit positivem Buchwert wieder eine Zahl
  buch.value = '32'; buch.ausloesen('input');
  assert.ok(/\d/.test(s.ergebnisse[s.ergebnisse.length - 1].find((x) => x.label === 'Eigenkapitalrendite').wert));
});
