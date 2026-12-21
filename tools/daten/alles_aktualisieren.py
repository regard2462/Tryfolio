#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Ein Befehl fuer die Pflege der gepflegten Daten (laeuft am Rechner des Auftraggebers, nicht in der App).

Liest tools/daten/erzeuger.json (je Stufe: Dateien, Befehl, Turnus der Quelle, Quelle, ob die SEC-Kennung noetig ist) und fuehrt
die Erzeuger der faelligen Stufen in der Reihenfolge ihres Rangs aus. Danach baut es das Manifest (tools/daten/manifest.py bauen,
ohne Signatur). Signieren, Commit und Push sind eigene Schritte:

  --signieren   das Manifest dazu signieren (Schluessel des Auftraggebers, wie manifest.py bauen --signieren)
  --commit      die erneuerten Dateien und das Manifest einchecken (nur diese Pfade, ohne -a, ohne --no-verify, ohne Identitaet
                im Skript; Datum und Verfasser kommen aus der Git-Umgebung des Aufrufers)
  Push gibt es nicht: den macht der Auftraggeber selbst.

Aufruf (Arbeitsordner beliebig, das Skript findet die Wurzel des Repos):
  python -I tools/daten/alles_aktualisieren.py --trocken            nur anzeigen, was faellig waere (nichts wird geschrieben)
  python -I tools/daten/alles_aktualisieren.py                      alle faelligen Stufen erneuern, Manifest bauen
  python -I tools/daten/alles_aktualisieren.py --nur sec_investoren,sec_gesamt13f
  python -I tools/daten/alles_aktualisieren.py --ohne warn_rueckblick
  python -I tools/daten/alles_aktualisieren.py --alle               Turnus ignorieren (ausser Handpflege)
  python -I tools/daten/alles_aktualisieren.py --liste              Stufen mit Turnus und Quelle auflisten

Weitere Angaben: --wurzel, --erzeuger, --zwischen (Zwischenspeicher der Erzeuger, ausserhalb des Repos), --heute JJJJ-MM-TT,
--zeitgrenze Sekunden je Befehl, --bericht Datei.

Regeln
- SEC-Stufen laufen nur mit der Umgebungsvariable SEC_KENNUNG (Kontaktangabe). Sie steht nie im Code und nie im Bericht.
- Eine Stufe, deren Erzeuger mit Code 3 endet (oder HTTP 403 oder 429 meldet), bricht ab: kein zweiter Versuch, keine
  weitere Stufe an denselben Hosts in diesem Lauf.
- Nach jeder Stufe prueft das Skript jede Datei: vorhanden und nicht leer, ein JSON-Objekt, die Zahl der Eintraege nicht um mehr
  als 30 Prozent gefallen, der Stand nicht aelter als vorher. Besteht eine Datei nicht, kommt der alte Inhalt aller Dateien der
  Stufe zurueck und das Manifest sieht nichts davon.
- Handpflege-Stufen und Stufen mit manuellen Eingabedateien erneuert das Skript nicht; es meldet sie (bei --trocken mit der Frist).
- Abrufzaehler: Die Erzeuger melden ihre Zahl der Abrufe mit einer Zeile "Abrufe ...: N" (stderr oder stdout). Das Skript summiert sie
  je Quelle; ohne Zeile steht "unbekannt".
Ausgang: 0 alles gut, 1 mindestens eine Stufe gescheitert, 3 mindestens eine Stufe gesperrt.
"""
import datetime
import json
import os
import re
import subprocess
import sys

GRENZE_FALL = 0.30
HIER = os.path.dirname(os.path.abspath(__file__))
WURZEL_STANDARD = os.path.normpath(os.path.join(HIER, "..", ".."))
GESPERRT_MUSTER = re.compile(r"HTTP[ _]?(?:Error|Status|Code)?[ :=]*(403|429)\b|\b(403|429)\b.{0,30}(Forbidden|Too Many)", re.I)
ABRUF_MUSTER = re.compile(r"Abrufe[^0-9\n]{0,40}?(\d+)", re.I)
PLATZHALTER = ("{python}", "{zwischen}", "{stand}", "{gradlew}")


# ------------------------------------------------------------------ Files and data date

def lesen(pfad):
    with open(pfad, "rb") as f:
        return f.read()


def json_laden(pfad):
    return json.loads(lesen(pfad).decode("utf-8"))


def assets(wurzel):
    return os.path.join(wurzel, "app", "src", "main", "assets")


def asset_pfad(wurzel, name):
    return os.path.join(assets(wurzel), *name.split("/"))


def stand_aus_inhalt(b):
    """Date of the data from the top-level field stand (as manifest.py), otherwise empty."""
    try:
        o = json.loads(b.decode("utf-8"))
    except (ValueError, UnicodeDecodeError):
        return ""
    if isinstance(o, dict):
        for k in ("stand", "Stand", "asOf"):
            v = o.get(k)
            if isinstance(v, str) and re.fullmatch(r"\d{4}-\d{2}(-\d{2})?", v):
                return v if len(v) == 10 else v + "-01"
    return ""


def eintraege(b):
    """Number of entries of a file: sum of the lengths of all lists and objects at the top level; 1 without any."""
    try:
        o = json.loads(b.decode("utf-8"))
    except (ValueError, UnicodeDecodeError):
        return 0
    if not isinstance(o, dict):
        return 0
    n = sum(len(v) for v in o.values() if isinstance(v, (list, dict)))
    return n if n > 0 else 1


def stand_der_datei(wurzel, name):
    """Data date of the file: manifest (daten/manifest.json), otherwise the field stand in the file, otherwise empty."""
    try:
        m = json_laden(os.path.join(wurzel, "daten", "manifest.json"))
        s = m.get("dateien", {}).get(name, {}).get("stand", "")
        if s:
            return s
    except (OSError, ValueError):
        pass
    try:
        return stand_aus_inhalt(lesen(asset_pfad(wurzel, name)))
    except OSError:
        return ""


def tage_seit(stand, heute):
    try:
        d = datetime.date.fromisoformat(stand[:10])
    except ValueError:
        return None
    return (heute - d).days


# ------------------------------------------------------------------ Plan

def alle_stufen(erz):
    """Stages of the bundle and those outside the bundle (sec.json), by rank and order."""
    stufen = []
    for i, s in enumerate(list(erz.get("stufen", [])) + list(erz.get("ausserhalb_des_buendels", []))):
        stufen.append((s.get("rang", 10), i, s))
    stufen.sort(key=lambda t: (t[0], t[1]))
    return [s for _, _, s in stufen]


def validiere(erz, dateien_json):
    """Error list: every file from dateien.json exactly once, identifiers unique, only known placeholders."""
    fehler = []
    kennungen = set()
    zaehler = {}
    for s in erz.get("stufen", []):
        k = s.get("kennung")
        if not k or k in kennungen:
            fehler.append("Kennung fehlt oder doppelt: %r" % k)
        kennungen.add(k)
        for d in s.get("dateien", []):
            zaehler[d] = zaehler.get(d, 0) + 1
        for befehl in [s.get("befehl")] + list(s.get("folgebefehle") or []):
            for a in befehl or []:
                for p in re.findall(r"\{[a-z]+\}", a):
                    if p not in PLATZHALTER:
                        fehler.append("%s: unbekannter Platzhalter %s" % (k, p))
    for s in erz.get("ausserhalb_des_buendels", []):
        if s.get("kennung") in kennungen:
            fehler.append("Kennung doppelt: %s" % s.get("kennung"))
    for e in dateien_json.get("dateien", []):
        n = zaehler.get(e["name"], 0)
        if n != 1:
            fehler.append("%s steht in %d Stufen" % (e["name"], n))
    for d in zaehler:
        if d not in {e["name"] for e in dateien_json.get("dateien", [])}:
            fehler.append("%s steht nicht in dateien.json" % d)
    return fehler


def faelligkeit(stufe, wurzel, heute):
    """(due: True/False/None, text). None: no fixed cycle."""
    turnus = stufe.get("turnus_tage", 0)
    staende = [stand_der_datei(wurzel, d) for d in stufe.get("dateien", [])]
    staende = [s for s in staende if s]
    if not staende:
        return True, "Stand unbekannt"
    aeltester = min(staende)
    alter = tage_seit(aeltester, heute)
    if alter is None:
        return True, "Stand unlesbar (%s)" % aeltester
    if not turnus:
        return None, "kein fester Turnus, Stand %s (%d Tage)" % (aeltester, alter)
    if alter >= turnus:
        return True, "Stand %s, %d Tage alt, Turnus %d" % (aeltester, alter, turnus)
    return False, "Stand %s, noch %d Tage bis zum Turnus von %d" % (aeltester, turnus - alter, turnus)


def ohne_erzeuger(stufe):
    if stufe.get("handpflege"):
        return "Handpflege"
    if not stufe.get("befehl"):
        return "Eingabedateien von Hand noetig (siehe hinweis)" if stufe.get("eingabe_manuell") else "kein Erzeuger"
    return ""


# ------------------------------------------------------------------ Execution

class Lauf:
    def __init__(self, opt):
        self.opt = opt
        self.wurzel = opt["wurzel"]
        self.heute = opt["heute"]
        self.erneuert = []
        self.unveraendert = []
        self.uebersprungen = []
        self.gescheitert = []
        self.gesperrt = []
        self.nicht_faellig = []
        self.faellig = []
        self.abrufe = {}
        self.unbekannt_abrufe = []
        self.gesperrte_hosts = set()
        self.geaenderte_dateien = []

    def ersetzen(self, a, stufe):
        zw = self.opt["zwischen"]
        gw = os.path.join(self.wurzel, "gradlew.bat" if os.name == "nt" else "gradlew")
        return (a.replace("{python}", self.opt["python"]).replace("{zwischen}", zw).replace("{stand}", self.heute.isoformat())
                .replace("{gradlew}", gw))

    def befehle(self, stufe):
        folge = stufe.get("folgebefehle") or []
        return [stufe["befehl"]] + list(folge)

    def ausfuehren(self, befehl, stufe):
        """(code, output). Output never with identifier: the environment is only passed through, never printed."""
        args = [self.ersetzen(a, stufe) for a in befehl]
        try:
            p = subprocess.run(args, cwd=self.wurzel, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=self.opt["zeitgrenze"],
                               env=dict(os.environ), universal_newlines=True, encoding="utf-8", errors="replace")
        except subprocess.TimeoutExpired:
            return 124, "Zeitgrenze ueberschritten"
        except OSError as e:
            return 127, "Start nicht moeglich: %s" % e
        return p.returncode, p.stdout or ""

    def zaehlen(self, stufe, ausgabe):
        n = [int(m.group(1)) for m in ABRUF_MUSTER.finditer(ausgabe)]
        quelle = "/".join(stufe.get("hosts") or []) or stufe.get("kennung")
        if n:
            self.abrufe[quelle] = self.abrufe.get(quelle, 0) + max(n)
        elif stufe.get("netz"):
            self.unbekannt_abrufe.append(stufe["kennung"])

    def pruefen_dateien(self, stufe, vorher):
        """Error text or None. vorher: name -> bytes (None if the file was missing)."""
        for name in stufe.get("dateien", []):
            pfad = asset_pfad(self.wurzel, name)
            if not os.path.exists(pfad):
                return "%s fehlt nach dem Lauf" % name
            b = lesen(pfad)
            if not b.strip():
                return "%s ist leer" % name
            try:
                o = json.loads(b.decode("utf-8"))
            except (ValueError, UnicodeDecodeError):
                return "%s ist kein gueltiges JSON" % name
            if not isinstance(o, dict):
                return "%s ist kein JSON-Objekt" % name
            alt = vorher.get(name)
            if alt is None:
                continue
            n_alt, n_neu = eintraege(alt), eintraege(b)
            if n_alt > 0 and n_neu < n_alt * (1 - GRENZE_FALL):
                return "%s: Zahl der Eintraege von %d auf %d gefallen (mehr als 30 Prozent)" % (name, n_alt, n_neu)
            s_alt, s_neu = stand_aus_inhalt(alt), stand_aus_inhalt(b)
            if s_alt and s_neu and s_neu < s_alt:
                return "%s: Stand %s ist aelter als vorher (%s)" % (name, s_neu, s_alt)
        return None

    def stufe_laufen(self, stufe):
        k = stufe["kennung"]
        grund = ohne_erzeuger(stufe)
        if grund:
            self.uebersprungen.append((k, grund))
            return
        if stufe.get("kennung_noetig") and not os.environ.get("SEC_KENNUNG"):
            self.uebersprungen.append((k, "SEC_KENNUNG ist nicht gesetzt (Kontaktangabe fuer die SEC)"))
            return
        blockiert = set(stufe.get("hosts") or []) & self.gesperrte_hosts
        if blockiert:
            self.uebersprungen.append((k, "Quelle in diesem Lauf gesperrt: " + ", ".join(sorted(blockiert))))
            return
        vorher = {}
        for name in stufe.get("dateien", []):
            pfad = asset_pfad(self.wurzel, name)
            vorher[name] = lesen(pfad) if os.path.exists(pfad) else None
        os.makedirs(self.opt["zwischen"], exist_ok=True)
        ausgabe_gesamt = ""
        for befehl in self.befehle(stufe):
            code, ausgabe = self.ausfuehren(befehl, stufe)
            ausgabe_gesamt += ausgabe
            gesperrt = code == 3 or bool(GESPERRT_MUSTER.search(ausgabe))
            if gesperrt:
                self.zaehlen(stufe, ausgabe_gesamt)
                self.gesperrte_hosts.update(stufe.get("hosts") or [k])
                self.zurueck(vorher)
                self.gesperrt.append((k, "403 oder 429 der Quelle, Stufe abgebrochen, nichts wiederholt"))
                return
            if code != 0:
                self.zaehlen(stufe, ausgabe_gesamt)
                self.zurueck(vorher)
                letzte = [z for z in ausgabe.strip().splitlines() if z.strip()][-1:] or [""]
                self.gescheitert.append((k, "Befehl endete mit Code %d: %s" % (code, letzte[0][:200])))
                return
        self.zaehlen(stufe, ausgabe_gesamt)
        fehler = self.pruefen_dateien(stufe, vorher)
        if fehler:
            self.zurueck(vorher)
            self.gescheitert.append((k, "Pruefung nicht bestanden, alter Stand zurueck: " + fehler))
            return
        geaendert = [n for n in stufe.get("dateien", []) if lesen(asset_pfad(self.wurzel, n)) != vorher.get(n)]
        if geaendert:
            self.erneuert.append((k, ", ".join(geaendert)))
            self.geaenderte_dateien.extend(geaendert)
        else:
            self.unveraendert.append(k)

    def zurueck(self, vorher):
        for name, b in vorher.items():
            pfad = asset_pfad(self.wurzel, name)
            if b is None:
                if os.path.exists(pfad):
                    os.remove(pfad)
            else:
                with open(pfad, "wb") as f:
                    f.write(b)

    def manifest(self, signieren):
        for befehl in self.opt["erz"].get("nachlauf", [["{python}", "-I", "tools/daten/manifest.py", "bauen"]]):
            befehl = list(befehl) + (["--signieren"] if signieren else [])
            code, ausgabe = self.ausfuehren(befehl, {})
            if code != 0:
                letzte = [z for z in ausgabe.strip().splitlines() if z.strip()][-1:] or [""]
                self.gescheitert.append(("manifest", "Manifest bauen endete mit Code %d: %s" % (code, letzte[0][:200])))
                return False
        return True

    def einchecken(self):
        pfade = []
        for n in sorted(set(self.geaenderte_dateien)):
            for p in (os.path.join("app", "src", "main", "assets", *n.split("/")), os.path.join("daten", *n.split("/"))):
                if os.path.exists(os.path.join(self.wurzel, p)):
                    pfade.append(p.replace(os.sep, "/"))
        for p in ("daten/manifest.json", "daten/manifest.json.sig", "app/src/main/assets/daten/manifest.json"):
            if os.path.exists(os.path.join(self.wurzel, p)):
                pfade.append(p)
        if not pfade:
            self.uebersprungen.append(("commit", "nichts zu einchecken"))
            return
        r = subprocess.run(["git", "add", "--"] + pfade, cwd=self.wurzel, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, universal_newlines=True)
        if r.returncode != 0:
            self.gescheitert.append(("commit", "git add: " + r.stdout.strip()[:200]))
            return
        text = "Daten aktualisiert: " + ", ".join(k for k, _ in self.erneuert)
        r = subprocess.run(["git", "commit", "-m", text, "--only", "--"] + pfade, cwd=self.wurzel, stdout=subprocess.PIPE,
                           stderr=subprocess.STDOUT, universal_newlines=True)
        if r.returncode != 0:
            self.gescheitert.append(("commit", "git commit: " + r.stdout.strip()[:300]))
        else:
            self.erneuert.append(("commit", "%d Pfade eingecheckt" % len(pfade)))


# ------------------------------------------------------------------ Report

def bericht(lauf, trocken):
    z = []
    if trocken:
        z.append("Trockenlauf: nichts geschrieben, nichts abgerufen.")
        z.append("")
        z.append("Faellig (%d):" % len(lauf.faellig))
        z += ["  %-18s %s" % (k, t) for k, t in lauf.faellig]
        z.append("Nicht faellig (%d):" % len(lauf.nicht_faellig))
        z += ["  %-18s %s" % (k, t) for k, t in lauf.nicht_faellig]
        z.append("Nicht automatisch (%d):" % len(lauf.uebersprungen))
        z += ["  %-18s %s" % (k, t) for k, t in lauf.uebersprungen]
        return "\n".join(z)
    z.append("Erneuert (%d):" % len(lauf.erneuert))
    z += ["  %-18s %s" % (k, t) for k, t in lauf.erneuert]
    z.append("Unveraendert (%d): %s" % (len(lauf.unveraendert), ", ".join(lauf.unveraendert)))
    z.append("Nicht faellig (%d): %s" % (len(lauf.nicht_faellig), ", ".join(k for k, _ in lauf.nicht_faellig)))
    z.append("Uebersprungen (%d):" % len(lauf.uebersprungen))
    z += ["  %-18s %s" % (k, t) for k, t in lauf.uebersprungen]
    z.append("Gesperrt (%d):" % len(lauf.gesperrt))
    z += ["  %-18s %s" % (k, t) for k, t in lauf.gesperrt]
    z.append("Gescheitert (%d):" % len(lauf.gescheitert))
    z += ["  %-18s %s" % (k, t) for k, t in lauf.gescheitert]
    z.append("Abrufe je Quelle: " + (", ".join("%s: %d" % (q, n) for q, n in sorted(lauf.abrufe.items())) or "keine gemeldet"))
    if lauf.unbekannt_abrufe:
        z.append("Abrufe unbekannt (Erzeuger meldet keine Zahl): " + ", ".join(lauf.unbekannt_abrufe))
    return "\n".join(z)


# ------------------------------------------------------------------ Invocation

def optionen(argv):
    opt = {"wurzel": WURZEL_STANDARD, "erzeuger": "", "zwischen": "", "python": sys.executable, "heute": datetime.date.today(),
           "zeitgrenze": 7200, "nur": set(), "ohne": set(), "trocken": False, "signieren": False, "commit": False, "alle": False,
           "liste": False, "bericht": ""}
    mit_wert = {"--wurzel": "wurzel", "--erzeuger": "erzeuger", "--zwischen": "zwischen", "--python": "python", "--heute": "heute",
                "--zeitgrenze": "zeitgrenze", "--nur": "nur", "--ohne": "ohne", "--bericht": "bericht"}
    schalter = {"--trocken": "trocken", "--signieren": "signieren", "--commit": "commit", "--alle": "alle", "--liste": "liste"}
    a = list(argv)
    while a:
        k = a.pop(0)
        if k in schalter:
            opt[schalter[k]] = True
        elif k in mit_wert and a:
            v = a.pop(0)
            if k == "--heute":
                v = datetime.date.fromisoformat(v)
            elif k == "--zeitgrenze":
                v = int(v)
            elif k in ("--nur", "--ohne"):
                v = {x for x in v.split(",") if x}
            opt[mit_wert[k]] = v
        else:
            raise SystemExit(__doc__)
    opt["wurzel"] = os.path.abspath(opt["wurzel"])
    if not opt["erzeuger"]:
        opt["erzeuger"] = os.path.join(opt["wurzel"], "tools", "daten", "erzeuger.json")
    if not opt["zwischen"]:
        opt["zwischen"] = os.path.join(os.environ.get("TRYFOLIO_CACHE") or os.path.join(os.environ.get("TEMP") or os.environ.get("TMPDIR") or ".", "tryfolio-cache"), "aktualisieren")
    return opt


def main(argv=None):
    opt = optionen(sys.argv[1:] if argv is None else argv)
    erz = json_laden(opt["erzeuger"])
    opt["erz"] = erz
    stufen = alle_stufen(erz)
    bekannt = {s["kennung"] for s in stufen}
    unbekannt = (opt["nur"] | opt["ohne"]) - bekannt
    if unbekannt:
        raise SystemExit("Unbekannte Stufe: " + ", ".join(sorted(unbekannt)) + "\nBekannt: " + ", ".join(sorted(bekannt)))
    if opt["liste"]:
        for s in stufen:
            print("%-18s rang %-3s turnus %-4s %s | %s" % (s["kennung"], s.get("rang", ""), s.get("turnus_tage", ""), ",".join(s.get("dateien", [])), s.get("quelle", "")))
        return 0
    if opt["trocken"] and (opt["signieren"] or opt["commit"]):
        raise SystemExit("--trocken schreibt nichts: nicht mit --signieren oder --commit zusammen")
    lauf = Lauf(opt)
    for s in stufen:
        k = s["kennung"]
        if opt["nur"] and k not in opt["nur"]:
            continue
        if k in opt["ohne"]:
            lauf.uebersprungen.append((k, "mit --ohne abgeschaltet"))
            continue
        grund = ohne_erzeuger(s)
        faellig, text = faelligkeit(s, lauf.wurzel, lauf.heute)
        if grund:
            lauf.uebersprungen.append((k, grund + "; " + text))
            continue
        gewollt = bool(opt["nur"]) or opt["alle"]
        if not gewollt and faellig is not True:
            lauf.nicht_faellig.append((k, text))
            continue
        if opt["trocken"]:
            lauf.faellig.append((k, text + ("" if not s.get("kennung_noetig") or os.environ.get("SEC_KENNUNG") else "; SEC_KENNUNG fehlt")))
            continue
        lauf.stufe_laufen(s)
    manifest_ok = True
    if not opt["trocken"]:
        if lauf.erneuert:
            manifest_ok = lauf.manifest(opt["signieren"])
        else:
            lauf.uebersprungen.append(("manifest", "nichts erneuert, nichts zu bauen"))
        if opt["commit"] and lauf.erneuert and manifest_ok:
            lauf.einchecken()
    text = bericht(lauf, opt["trocken"])
    print(text)
    if opt["bericht"] and not opt["trocken"]:
        with open(opt["bericht"], "w", encoding="utf-8", newline="\n") as f:
            f.write(text + "\n")
    if lauf.gesperrt:
        return 3
    return 1 if lauf.gescheitert else 0


if __name__ == "__main__":
    sys.exit(main())
