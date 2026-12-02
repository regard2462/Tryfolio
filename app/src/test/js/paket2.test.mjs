// Finanzwissen: Randfaelle aus der Pruefung von Paket 2. Je behobenem Befund ein Test, dazu Tests, die bewusst
// unveraendert gebliebene Modellannahmen festhalten (Sparplan mit nominalem Monatszins, Erholung mit Vorzeichen).
// Aufruf: node --test app/src/test/js/paket2.test.mjs  (vom Wurzelordner des Projekts)
import test from 'node:test';
import assert from 'node:assert/strict';
import { fileURLToPath } from 'node:url';
import path from 'node:path';
import fs from 'node:fs';
import vm from 'node:vm';

const hier = path.dirname(fileURLToPath(import.meta.url));
const js = path.join(hier, '..', '..', 'main', 'assets', 'finanzwissen', 'js');

function rechner() {
  const ctx = vm.createContext({
    location: { search: '' }, console, Intl,
    localStorage: { getItem: () => null, setItem: () => {}, removeItem: () => {} },
    setTimeout: (f) => { f(); return 0; }, clearTimeout: () => {}
  });
  ctx.window = ctx;
  for (const f of ['kern.js', 'rechner.js']) vm.runInContext(fs.readFileSync(path.join(js, f), 'utf8'), ctx, { filename: f });
  return ctx.R;
}
const R = rechner();

test('Monte Carlo: kein Pfad faellt unter 0, auch bei hoher Schwankung und Entnahme', () => {
  const faelle = [
    { start: 100000, rendite: 5, vola: 45, jahre: 30, entnahme: 8000, pfade: 600, saat: 42 },
    { start: 100000, rendite: 5, vola: 120, jahre: 30, pfade: 600, saat: 42 },
    { start: 20000, jaehrlich: 6000, rendite: 7, vola: 60, jahre: 45, pfade: 600, saat: 7 }
  ];
  for (const o of faelle) {
    const m = R.monteCarlo(o);
    assert.ok(m.ende.every((v) => v >= 0), 'negativer Endwert bei ' + JSON.stringify(o));
    for (const reihe of [m.p5, m.p25, m.p50, m.p75, m.p95]) assert.ok(reihe.every((v) => v >= 0));
    assert.ok(m.schlecht >= 0 && m.median >= 0);
  }
});

test('Monte Carlo: Entnahme ohne Einzahlung hinterlaesst nach der Pleite 0 und die Quote zaehlt sie', () => {
  const m = R.monteCarlo({ start: 100000, rendite: 5, vola: 20, jahre: 30, entnahme: 20000, pfade: 400, saat: 3 });
  assert.ok(m.pleiteQuote > 90 && m.pleiteQuote <= 100, 'Quote ' + m.pleiteQuote);
  assert.equal(Math.min(...m.ende), 0);
});

test('Monte Carlo: das Verteilungsmodell bleibt, die festen Saatwerte geben dieselben Zahlen wie vorher', () => {
  const m = R.monteCarlo({ start: 20000, jaehrlich: 6000, rendite: 7, vola: 17, jahre: 25, pfade: 3000, saat: 31676 });
  assert.ok(Math.abs(m.gut - 870671.4421884692) < 1e-6, 'oberes Zehntel ' + m.gut);
  assert.ok(Math.abs(m.median - 401482.6612738357) < 1e-6, 'Median ' + m.median);
  assert.equal(m.pleiteQuote, 0);
});

test('Vorabpauschale: 0 Monate im Besitz ergeben 0, ohne Angabe gilt das volle Jahr', () => {
  const null0 = R.vorabpauschale(10000, 11000, 3.2, 0, 30, 0);
  assert.equal(null0.vorabpauschale, 0);
  assert.equal(null0.steuerpflichtig, 0);
  const ohne = R.vorabpauschale(10000, 11000, 3.2, 0, 30);
  assert.ok(Math.abs(ohne.vorabpauschale - 224) < 1e-9);
  assert.ok(Math.abs(R.vorabpauschale(10000, 11000, 3.2, 0, 30, 6).vorabpauschale - 112) < 1e-9);
  assert.ok(Math.abs(R.vorabpauschale(10000, 11000, 3.2, 0, 30, 12).vorabpauschale - 224) < 1e-9);
  assert.equal(R.vorabpauschale(10000, 11000, 3.2, 0, 30, -3).vorabpauschale, 0);
});

test('Vorabpauschale: negativer Basiszins ergibt keinen negativen Basisertrag', () => {
  const v = R.vorabpauschale(10000, 11000, -0.5, 0, 30, 12);
  assert.equal(v.basisertrag, 0);
  assert.equal(v.vorabpauschale, 0);
  assert.equal(v.steuerpflichtig, 0);
});

test('Kennzahlen: bei Buchwert 0 oder kleiner sind KBV und Eigenkapitalrendite nicht berechenbar', () => {
  const doppeltMinus = R.kennzahlen({ kurs: 20, gewinn: -2, buch: -10, umsatz: 15, dividende: 0, wachstum: 5 });
  assert.ok(Number.isNaN(doppeltMinus.roe), 'ROE ' + doppeltMinus.roe);
  assert.ok(Number.isNaN(doppeltMinus.kbv), 'KBV ' + doppeltMinus.kbv);
  const gewinnNegBuch = R.kennzahlen({ kurs: 20, gewinn: 2, buch: -10, umsatz: 15, dividende: 0, wachstum: 5 });
  assert.ok(Number.isNaN(gewinnNegBuch.roe) && Number.isNaN(gewinnNegBuch.kbv));
  assert.ok(Number.isNaN(R.kennzahlen({ kurs: 20, gewinn: 2, buch: 0, umsatz: 15 }).kbv));
  // Normalfall bleibt, ein Verlust bei positivem Buchwert hat weiter eine negative Eigenkapitalrendite
  const normal = R.kennzahlen({ kurs: 100, gewinn: 6.5, buch: 32, umsatz: 55, dividende: 2.4, wachstum: 8 });
  assert.ok(Math.abs(normal.roe - 6.5 / 32 * 100) < 1e-9 && Math.abs(normal.kbv - 100 / 32) < 1e-9);
  assert.ok(Math.abs(R.kennzahlen({ kurs: 20, gewinn: -2, buch: 10 }).roe + 20) < 1e-9);
});

test('Anleiherendite: ausserhalb von -50 bis 200 Prozent oder ohne Kurs und Laufzeit kommt NaN statt der Grenze', () => {
  assert.ok(Math.abs(R.anleiheRendite(100, 100, 4, 5, 1) - 4) < 1e-6);
  assert.ok(Math.abs(R.anleiheRendite(R.anleiheKurs(100, 3, 6.25, 7, 2), 100, 3, 7, 2) - 6.25) < 1e-6);
  for (const kurs of [-10, 0, 1, 1e6]) assert.ok(Number.isNaN(R.anleiheRendite(kurs, 100, 4, 5, 1)), 'Kurs ' + kurs);
  assert.ok(Number.isNaN(R.anleiheRendite(100, 100, 4, 0, 1)));
  assert.ok(Number.isNaN(R.anleiheRendite(100, 0, 4, 5, 1)));
});

test('Erholung: Vorzeichenkonvention bleibt (Verlust negativ), ab -100 Prozent ist keine Erholung moeglich', () => {
  assert.ok(Math.abs(R.erholung(-50) - 100) < 1e-9);
  assert.ok(Math.abs(R.erholung(-20) - 25) < 1e-9);
  assert.equal(R.erholung(-100), Infinity);
  assert.equal(R.erholung(-120), Infinity);
  assert.equal(R.erholung(0), 0);
  // Ein positiver Wert ist ein Gewinn: wer 50 % gewonnen hat, braucht -33,3 % zurueck zum Start
  assert.ok(Math.abs(R.erholung(50) + 100 / 3) < 1e-9);
});

test('Kelly: ohne Gewinnchance kein Einsatz, sonst die bekannte Formel', () => {
  assert.equal(R.kelly(55, 0), 0);
  assert.equal(R.kelly(55, -2), 0);
  assert.equal(R.kelly(100, 0), 0);
  assert.ok(Math.abs(R.kelly(55, 1) - 10) < 1e-9);
  assert.ok(Math.abs(R.kelly(40, 2) - 10) < 1e-9);
  assert.equal(R.kelly(30, 1), 0);
});

test('Sparplan: effektiver Jahreszins, Monatszins (1 + p)^(1/12) - 1 (Lektion m01-l02: Anna 276.700, Ben 157.100 Euro)', () => {
  // Rendite pro Jahr ist ein effektiver Jahreszins: zwoelf Monate ergeben genau diesen Jahreszins
  const ben = R.sparplan(0, 200, 6, 27);
  assert.ok(Math.abs(ben - 157054.19) < 0.01, 'Ben ' + ben);
  const annaZwischen = R.sparplan(0, 200, 6, 15);
  const anna = annaZwischen * Math.pow(1.06, 27);
  assert.ok(Math.abs(anna - 276718) < 50, 'Anna ' + anna);
  assert.ok(Math.abs(R.sparplan(10000, 0, 7, 1) - R.endwert(10000, 7, 1)) < 1e-6);
  assert.ok(Math.abs(R.sparplanVerlauf(10000, 0, 7, 30).endwert - R.sparplan(10000, 0, 7, 30)) < 1e-6);
  const rate = R.rateFuerZiel(100000, 10000, 7, 20);
  assert.ok(Math.abs(R.sparplan(10000, rate, 7, 20) - 100000) < 1e-4);
});

test('Sparplan mit Rate 0 gleich Endwert', () => {
  assert.ok(Math.abs(R.sparplan(10000, 0, 7, 30) - R.endwert(10000, 7, 30)) < 1e-6);
  assert.ok(Math.abs(R.sparplan(10000, 0, 7, 30) - 76122.55) < 0.01);
  assert.ok(Math.abs(R.sparplanVerlauf(10000, 0, 7, 30).endwert - 76122.55) < 0.01);
  assert.ok(Math.abs(R.sparplan(2500, 0, 3.5, 12, true) - R.endwert(2500, 3.5, 12)) < 1e-6);
  assert.ok(Math.abs(R.monatszins(7) - (Math.pow(1.07, 1 / 12) - 1)) < 1e-15);
  assert.ok(Math.abs(Math.pow(1 + R.monatszins(7), 12) - 1.07) < 1e-12);
});

test('Black-Scholes: ungueltige Eingaben liefern keine erfundene endliche Zahl', () => {
  assert.ok(Number.isNaN(R.blackScholes(100, -5, 1, 20, 3, 0, 'put').preis));
  assert.ok(Number.isNaN(R.blackScholes(-1, 100, 1, 20, 3, 0, 'call').preis));
  // Bei Schwankung 0 gilt der Grenzwert S - X * e^(-rt)
  assert.ok(Math.abs(R.blackScholes(100, 100, 1, 0, 3, 0, 'call').preis - 100 * (1 - Math.exp(-0.03))) < 1e-6);
});
