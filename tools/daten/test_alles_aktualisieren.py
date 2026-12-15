# -*- coding: utf-8 -*-
"""Tests fuer tools/daten/alles_aktualisieren.py (python -I tools/daten/test_alles_aktualisieren.py).

Alles laeuft in einem Wegwerf-Ordner mit nachgebildeten Erzeugern; es gibt keinen Netzabruf, und das echte manifest.py
wird nicht angefasst (der Nachlauf zeigt auf ein Skript, das nur seine Aufrufe notiert).
"""
import contextlib
import io
import json
import os
import shutil
import subprocess
import sys
import tempfile
import unittest

HIER = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HIER)
import alles_aktualisieren as aa  # noqa: E402

FAKE = '''# -*- coding: utf-8 -*-
import json, os, sys
modus, ziel = sys.argv[1], sys.argv[2]
anzahl = int(sys.argv[3]) if len(sys.argv) > 3 else 10
stand = sys.argv[4] if len(sys.argv) > 4 else "2026-11-18"
os.makedirs(os.path.dirname(ziel) or ".", exist_ok=True)
with open("erzeuger_aufrufe.txt", "a", encoding="utf-8") as f:
    f.write(ziel + " " + modus + " kennung=" + ("ja" if os.environ.get("SEC_KENNUNG") else "nein") + "\\n")
if modus == "ok":
    with open(ziel, "w", encoding="utf-8") as f:
        json.dump({"stand": stand, "liste": list(range(anzahl))}, f)
    sys.stderr.write("Abrufe bei der Quelle: 7\\n")
elif modus == "leer":
    open(ziel, "w").close()
elif modus == "kaputt":
    with open(ziel, "w") as f:
        f.write("{nicht json")
elif modus == "gesperrt":
    sys.stderr.write("ABBRUCH: HTTP 429 bei x (Abrufe bisher 3)\\n")
    sys.exit(3)
elif modus == "fehler":
    sys.stderr.write("Etwas ging schief\\n")
    sys.exit(1)
'''

MANIFEST = '''import sys
with open("manifest_aufrufe.txt", "a", encoding="utf-8") as f:
    f.write(" ".join(sys.argv[1:]) + "\\n")
'''


def les(p):
    with open(p, "rb") as f:
        return f.read()


def stufe(kennung, dateien, modus="ok", anzahl=10, rang=10, turnus=7, hosts=("beispiel.test",), netz=True, **zusatz):
    s = {"kennung": kennung, "titel": kennung, "dateien": list(dateien),
         "befehl": ["{python}", "tools/fake.py", modus, "app/src/main/assets/" + dateien[0], str(anzahl), "{stand}"],
         "turnus_tage": turnus, "quelle": "Beispiel", "hosts": list(hosts), "kennung_noetig": False, "netz": netz, "handpflege": False, "rang": rang}
    s.update(zusatz)
    return s


class Basis(unittest.TestCase):
    def setUp(self):
        self.w = tempfile.mkdtemp(prefix="aa-test-")
        self.addCleanup(shutil.rmtree, self.w, True)
        os.makedirs(os.path.join(self.w, "tools", "daten"))
        os.makedirs(os.path.join(self.w, "app", "src", "main", "assets"))
        os.makedirs(os.path.join(self.w, "daten"))
        with open(os.path.join(self.w, "tools", "fake.py"), "w", encoding="utf-8") as f:
            f.write(FAKE)
        with open(os.path.join(self.w, "tools", "fake_manifest.py"), "w", encoding="utf-8") as f:
            f.write(MANIFEST)
        self.zw = os.path.join(self.w, "zwischen")
        os.environ.pop("SEC_KENNUNG", None)

    def datei(self, name, stand, anzahl):
        p = os.path.join(self.w, "app", "src", "main", "assets", *name.split("/"))
        os.makedirs(os.path.dirname(p), exist_ok=True)
        with open(p, "w", encoding="utf-8") as f:
            json.dump({"stand": stand, "liste": list(range(anzahl))}, f)
        return p

    def manifest(self, dateien_stand):
        with open(os.path.join(self.w, "daten", "manifest.json"), "w", encoding="utf-8") as f:
            json.dump({"version": 1, "dateien": {n: {"stand": s} for n, s in dateien_stand.items()}}, f)

    def erzeuger(self, stufen, ausserhalb=()):
        p = os.path.join(self.w, "erzeuger.json")
        with open(p, "w", encoding="utf-8") as f:
            json.dump({"version": 1, "stufen": stufen, "ausserhalb_des_buendels": list(ausserhalb),
                       "nachlauf": [["{python}", "tools/fake_manifest.py", "bauen"]]}, f)
        return p

    def starte(self, stufen, *args, ausserhalb=()):
        p = self.erzeuger(stufen, ausserhalb)
        puffer = io.StringIO()
        with contextlib.redirect_stdout(puffer):
            code = aa.main(["--wurzel", self.w, "--erzeuger", p, "--zwischen", self.zw, "--heute", "2026-11-18"] + list(args))
        return code, puffer.getvalue()

    def aufrufe(self, name):
        p = os.path.join(self.w, name)
        if not os.path.exists(p):
            return []
        with open(p, encoding="utf-8") as f:
            return f.read().splitlines()

    def baum(self):
        aus = {}
        for d, _, fs in os.walk(self.w):
            for f in fs:
                p = os.path.join(d, f)
                if f != "erzeuger.json":
                    aus[os.path.relpath(p, self.w)] = les(p)
        return aus


class Trocken(Basis):
    def test_zeigt_faelliges_und_schreibt_nichts(self):
        self.datei("a.json", "2026-10-01", 10)  # 48 Tage alt, Turnus 7: faellig
        self.datei("b.json", "2026-11-17", 10)  # 1 Tag alt, Turnus 7: nicht faellig
        self.datei("c.json", "2026-01-01", 10)  # Handpflege
        self.manifest({"a.json": "2026-10-01", "b.json": "2026-11-17", "c.json": "2026-01-01"})
        vorher = self.baum()
        code, text = self.starte(
            [stufe("a", ["a.json"]), stufe("b", ["b.json"]), stufe("c", ["c.json"], handpflege=True, befehl=None, turnus=180)], "--trocken")
        self.assertEqual(code, 0)
        self.assertIn("Faellig (1):", text)
        self.assertRegex(text, r"a\s+Stand 2026-10-01, 48 Tage alt")
        self.assertRegex(text, r"b\s+Stand 2026-11-17")
        self.assertRegex(text, r"c\s+Handpflege")
        # nichts geschrieben: weder Dateien noch Zwischenspeicher noch Aufrufe der Erzeuger
        self.assertEqual(vorher, self.baum())
        self.assertFalse(os.path.exists(self.zw))
        self.assertEqual(self.aufrufe("erzeuger_aufrufe.txt"), [])

    def test_trocken_mit_signieren_oder_commit_ist_verboten(self):
        with self.assertRaises(SystemExit):
            self.starte([stufe("a", ["a.json"])], "--trocken", "--commit")

    def test_sec_stufe_ohne_kennung_wird_gemeldet(self):
        self.datei("s.json", "2026-01-01", 10)
        code, text = self.starte([stufe("s", ["s.json"], kennung_noetig=True)], "--trocken")
        self.assertIn("SEC_KENNUNG fehlt", text)


class Lauf(Basis):
    def test_erneuert_und_baut_manifest_ohne_signatur(self):
        self.datei("a.json", "2026-10-01", 10)
        self.manifest({"a.json": "2026-10-01"})
        code, text = self.starte([stufe("a", ["a.json"], anzahl=12)])
        self.assertEqual(code, 0)
        self.assertIn("Erneuert (1):", text)
        with open(os.path.join(self.w, "app", "src", "main", "assets", "a.json"), encoding="utf-8") as f:
            neu = json.load(f)
        self.assertEqual(neu["stand"], "2026-11-18")
        self.assertEqual(len(neu["liste"]), 12)
        self.assertEqual(self.aufrufe("manifest_aufrufe.txt"), ["bauen"])
        # Abrufzaehler der Stufe
        self.assertIn("beispiel.test: 7", text)

    def test_signieren_ist_ein_eigener_schalter(self):
        self.datei("a.json", "2026-10-01", 10)
        self.starte([stufe("a", ["a.json"])], "--signieren")
        self.assertEqual(self.aufrufe("manifest_aufrufe.txt"), ["bauen --signieren"])

    def test_nicht_faellige_stufe_laeuft_nicht_ausser_mit_alle_oder_nur(self):
        self.datei("a.json", "2026-11-17", 10)
        self.manifest({"a.json": "2026-11-17"})
        code, text = self.starte([stufe("a", ["a.json"])])
        self.assertEqual(self.aufrufe("erzeuger_aufrufe.txt"), [])
        self.assertIn("Nicht faellig (1): a", text)
        self.starte([stufe("a", ["a.json"])], "--alle")
        self.assertEqual(len(self.aufrufe("erzeuger_aufrufe.txt")), 1)
        self.starte([stufe("a", ["a.json"])], "--nur", "a")
        self.assertEqual(len(self.aufrufe("erzeuger_aufrufe.txt")), 2)

    def test_ohne_schaltet_stufe_ab(self):
        self.datei("a.json", "2026-01-01", 10)
        self.datei("b.json", "2026-01-01", 10)
        code, text = self.starte([stufe("a", ["a.json"]), stufe("b", ["b.json"])], "--ohne", "a")
        self.assertEqual(len(self.aufrufe("erzeuger_aufrufe.txt")), 1)
        self.assertIn("mit --ohne abgeschaltet", text)

    def test_unbekannte_stufe_in_nur_bricht_ab(self):
        with self.assertRaises(SystemExit):
            self.starte([stufe("a", ["a.json"])], "--nur", "gibtsnicht")

    def test_reihenfolge_nach_rang(self):
        self.datei("a.json", "2026-01-01", 10)
        self.datei("b.json", "2026-01-01", 10)
        self.starte([stufe("a", ["a.json"], rang=20), stufe("b", ["b.json"], rang=5)])
        self.assertTrue(self.aufrufe("erzeuger_aufrufe.txt")[0].startswith("app/src/main/assets/b.json"))

    def test_handpflege_und_manuelle_eingabe_werden_gemeldet(self):
        self.datei("h.json", "2026-01-01", 10)
        self.datei("m.json", "2026-01-01", 10)
        code, text = self.starte([stufe("h", ["h.json"], handpflege=True, befehl=None), stufe("m", ["m.json"], befehl=None, eingabe_manuell=True)])
        self.assertEqual(self.aufrufe("erzeuger_aufrufe.txt"), [])
        self.assertIn("Handpflege", text)
        self.assertIn("Eingabedateien von Hand noetig", text)
        self.assertEqual(code, 0)

    def test_sec_stufe_braucht_die_umgebungsvariable(self):
        self.datei("s.json", "2026-01-01", 10)
        code, text = self.starte([stufe("s", ["s.json"], kennung_noetig=True)])
        self.assertEqual(self.aufrufe("erzeuger_aufrufe.txt"), [])
        self.assertIn("SEC_KENNUNG ist nicht gesetzt", text)
        os.environ["SEC_KENNUNG"] = "Beispiel-Kennung ohne Wert"
        try:
            code, text = self.starte([stufe("s", ["s.json"], kennung_noetig=True)])
        finally:
            os.environ.pop("SEC_KENNUNG", None)
        self.assertEqual(self.aufrufe("erzeuger_aufrufe.txt"), ["app/src/main/assets/s.json ok kennung=ja"])
        # Die Kennung steht nie im Bericht
        self.assertNotIn("Beispiel-Kennung", text)


class Pruefung(Basis):
    def test_eintraege_um_mehr_als_30_prozent_gefallen(self):
        p = self.datei("a.json", "2026-01-01", 100)
        alt = les(p)
        code, text = self.starte([stufe("a", ["a.json"], anzahl=60)])
        self.assertEqual(code, 1)
        self.assertIn("gefallen (mehr als 30 Prozent)", text)
        self.assertEqual(les(p), alt)
        # Manifest sieht davon nichts
        self.assertEqual(self.aufrufe("manifest_aufrufe.txt"), [])

    def test_knapp_unter_der_grenze_ist_erlaubt(self):
        self.datei("a.json", "2026-01-01", 100)
        code, text = self.starte([stufe("a", ["a.json"], anzahl=71)])
        self.assertEqual(code, 0)

    def test_stand_aelter_als_vorher(self):
        p = self.datei("a.json", "2026-11-10", 10)
        alt = les(p)
        s = stufe("a", ["a.json"], turnus=1)
        s["befehl"][-1] = "2026-10-01"
        code, text = self.starte([s])
        self.assertEqual(code, 1)
        self.assertIn("aelter als vorher", text)
        self.assertEqual(les(p), alt)

    def test_leer_und_kaputt(self):
        for modus, wort in (("leer", "leer"), ("kaputt", "kein gueltiges JSON")):
            p = self.datei("a.json", "2026-01-01", 10)
            alt = les(p)
            code, text = self.starte([stufe("a", ["a.json"], modus=modus)])
            self.assertEqual(code, 1)
            self.assertIn(wort, text)
            self.assertEqual(les(p), alt)

    def test_neue_datei_die_nicht_besteht_wird_entfernt(self):
        p = os.path.join(self.w, "app", "src", "main", "assets", "neu.json")
        code, text = self.starte([stufe("n", ["neu.json"], modus="kaputt")])
        self.assertEqual(code, 1)
        self.assertFalse(os.path.exists(p))

    def test_fehler_des_erzeugers_stellt_alten_stand_her(self):
        p = self.datei("a.json", "2026-01-01", 10)
        alt = les(p)
        code, text = self.starte([stufe("a", ["a.json"], modus="fehler")])
        self.assertEqual(code, 1)
        self.assertIn("Etwas ging schief", text)
        self.assertEqual(les(p), alt)


class Sperre(Basis):
    def test_code_3_bricht_die_stufe_ab_und_blockiert_gleiche_hosts(self):
        p = self.datei("a.json", "2026-01-01", 10)
        self.datei("b.json", "2026-01-01", 10)
        self.datei("c.json", "2026-01-01", 10)
        alt = les(p)
        code, text = self.starte([
            stufe("a", ["a.json"], modus="gesperrt", rang=1, hosts=("x.test",)),
            stufe("b", ["b.json"], rang=2, hosts=("x.test",)),
            stufe("c", ["c.json"], rang=3, hosts=("y.test",)),
        ])
        self.assertEqual(code, 3)
        self.assertIn("Gesperrt (1):", text)
        self.assertIn("Quelle in diesem Lauf gesperrt: x.test", text)
        # a wurde nicht wiederholt, b nicht gestartet, c an anderem Host laeuft
        aufr = self.aufrufe("erzeuger_aufrufe.txt")
        self.assertEqual(len([a for a in aufr if "a.json" in a]), 1)
        self.assertEqual(len([a for a in aufr if "b.json" in a]), 0)
        self.assertEqual(len([a for a in aufr if "c.json" in a]), 1)
        self.assertEqual(les(p), alt)


class Einchecken(Basis):
    def git(self, *a):
        env = dict(os.environ, GIT_CONFIG_GLOBAL=os.devnull, GIT_CONFIG_NOSYSTEM="1", GIT_AUTHOR_NAME="t", GIT_AUTHOR_EMAIL="t@example.test",
                   GIT_COMMITTER_NAME="t", GIT_COMMITTER_EMAIL="t@example.test")
        return subprocess.run(["git"] + list(a), cwd=self.w, env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, universal_newlines=True)

    def test_commit_nimmt_nur_die_erneuerten_pfade(self):
        if shutil.which("git") is None:
            self.skipTest("git fehlt")
        self.datei("a.json", "2026-01-01", 10)
        with open(os.path.join(self.w, "daten", "manifest.json"), "w", encoding="utf-8") as f:
            f.write("{}")
        self.assertEqual(self.git("init", "-q").returncode, 0)
        self.git("add", "-A")
        self.assertEqual(self.git("commit", "-q", "-m", "start").returncode, 0)
        # fremde, schon vorgemerkte Aenderung darf nicht mit hinein
        with open(os.path.join(self.w, "fremd.txt"), "w") as f:
            f.write("x")
        self.git("add", "fremd.txt")
        env = dict(os.environ, GIT_CONFIG_GLOBAL=os.devnull, GIT_CONFIG_NOSYSTEM="1", GIT_AUTHOR_NAME="t", GIT_AUTHOR_EMAIL="t@example.test",
                   GIT_COMMITTER_NAME="t", GIT_COMMITTER_EMAIL="t@example.test")
        alt = dict(os.environ)
        os.environ.update(env)
        try:
            code, text = self.starte([stufe("a", ["a.json"], anzahl=12)], "--commit")
        finally:
            os.environ.clear()
            os.environ.update(alt)
        self.assertEqual(code, 0, text)
        namen = self.git("show", "--name-only", "--format=", "HEAD").stdout.split()
        self.assertEqual(namen, ["app/src/main/assets/a.json"])
        self.assertEqual(self.git("log", "--format=%s").stdout.split("\n")[0], "Daten aktualisiert: a")
        self.assertIn("fremd.txt", self.git("diff", "--cached", "--name-only").stdout)


class Erzeugerliste(unittest.TestCase):
    """Die echte erzeuger.json deckt jede Datei aus dateien.json genau einmal ab und benutzt nur bekannte Platzhalter."""

    def test_echte_liste(self):
        wurzel = aa.WURZEL_STANDARD
        erz = aa.json_laden(os.path.join(wurzel, "tools", "daten", "erzeuger.json"))
        dateien = aa.json_laden(os.path.join(wurzel, "tools", "daten", "dateien.json"))
        self.assertEqual(aa.validiere(erz, dateien), [])
        # kein Befehl enthaelt eine feste Kennung oder Adresse
        text = json.dumps(erz)
        self.assertNotIn("@", text.replace("contact@example.org", ""))

    def test_stufen_mit_sec_brauchen_die_kennung(self):
        erz = aa.json_laden(os.path.join(aa.WURZEL_STANDARD, "tools", "daten", "erzeuger.json"))
        for s in aa.alle_stufen(erz):
            if "sec.gov" in " ".join(s.get("hosts") or []):
                self.assertTrue(s.get("kennung_noetig"), s["kennung"])


if __name__ == "__main__":
    unittest.main()
