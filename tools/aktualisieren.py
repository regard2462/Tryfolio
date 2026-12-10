#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Aktualisierungs-Lauf fuer Builds: erneuert die mitgelieferten Daten (app/src/main/assets) vor einer Veroeffentlichung.

  python -I tools/aktualisieren.py [--nur gruppe,...] [--trocken] [--ungeklaert] [--alle] [--liste]

  --nur        nur diese Gruppen (auch die langen), sonst alle Gruppen ohne Kennzeichen "lang"
  --trocken    nichts abrufen, nichts schreiben, nur Plan und Alter zeigen
  --ungeklaert auch Gruppen, deren Nutzungsbedingungen noch nicht geklaert sind (ohne Schalter nur Gruppen mit geklaerter Quelle)
  --offen      ohne Wirkung (alter Schalter, gleiche Auswahl wie ohne Schalter)
  --alle       Turnus der Quelle ignorieren (sonst werden nur faellige Teile abgerufen)
  --roh DIR    Zwischenspeicher fuer Rohdaten (sonst Umgebungsvariable TRYFOLIO_ROH, sonst Temp/tryfolio-roh)
  --alter      nichts abrufen: Stand und Alter aller Dateien zeigen, Ausgang 1 wenn eine automatisch erneuerbare Datei aelter bleibt als
               max(14 Tage, Turnus der Quelle). Ausnahmen (Handpflege, Datentag-Staende, ungeklaerte Quellen, Luecken) stehen dabei.
  --heute JJJJ-MM-TT   nur fuer Tests

Regeln: Eine Ergebnisdatei wird nur ersetzt, wenn der Lauf vollstaendig war und das Ergebnis plausibel ist (JSON-Objekt, Pflichtfelder,
Mindestzeilen, Zeilenzahl nicht um mehr als 30 Prozent gefallen, Dateigroesse nicht unter 50 Prozent, Stand nicht aelter als vorher).
Sonst bleibt die alte Datei und der Grund steht im Bericht tools/aktualisieren-bericht.md. Das Skript aendert keinen Quellcode, baut
und signiert kein Manifest (daten/manifest.json bleibt unberuehrt) und committet nichts. 403 oder 429 einer Quelle beenden die
Gruppe ohne zweiten Versuch. robots.txt: Teile, deren Pfad dort gesperrt ist, laufen nicht (Kennzeichen "gesperrt").
Ausgang: 0 gut, 1 mindestens ein Fehler, 3 mindestens eine Quelle gesperrt.
"""
import datetime
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import time
import unicodedata
import urllib.error
import urllib.request

WURZEL = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
ASSETS = os.path.join(WURZEL, "app", "src", "main", "assets")

UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Safari/537.36"
SEC_UA = UA + " research contact@example.org"

# ------------------------------------------------------------------ Plausibilitaet (reine Funktionen, in Kotlin gespiegelt:
# engine/DatenPlausibel.kt, gleiche Testvektoren in Fassung083DatenstandTest und tools/test_aktualisieren.py)

GRENZE_ZEILEN = 0.30   # Zeilenzahl darf hoechstens um 30 Prozent fallen
GRENZE_BYTES = 0.50    # Dateigroesse darf nicht unter 50 Prozent fallen
STAND_FELDER = ("stand", "Stand", "asOf", "stichtag")
STAND_MUSTER = re.compile(r"^\d{4}-\d{2}(-\d{2})?$")


def lade_objekt(b):
    """JSON-Objekt aus Bytes oder None."""
    try:
        o = json.loads(b.decode("utf-8"))
    except (ValueError, UnicodeDecodeError, AttributeError):
        return None
    return o if isinstance(o, dict) else None


def zeilen(o):
    """Zeilen einer Datei: Summe der Laengen aller Listen und Objekte auf oberster Ebene, mindestens 1."""
    if not isinstance(o, dict):
        return 0
    n = sum(len(v) for v in o.values() if isinstance(v, (list, dict)))
    return n if n > 0 else 1


def stand_von(o):
    """Stand JJJJ-MM-TT (JJJJ-MM wird zum Ersten des Monats) aus den Standfeldern, sonst ''."""
    if not isinstance(o, dict):
        return ""
    for k in STAND_FELDER:
        v = o.get(k)
        if isinstance(v, str) and STAND_MUSTER.match(v):
            return v if len(v) == 10 else v + "-01"
    return ""


def alter_tage(stand, heute):
    """Alter in Tagen (heute: datetime.date), None bei unlesbarem Stand."""
    try:
        return (heute - datetime.date.fromisoformat(stand[:10])).days
    except (ValueError, TypeError):
        return None


def plausibel(alt, neu, min_zeilen=1, pflicht=()):
    """(ok, grund). alt und neu sind Bytes (alt darf None sein)."""
    o = lade_objekt(neu)
    if o is None:
        return False, "kein JSON-Objekt"
    fehlt = [k for k in pflicht if k not in o]
    if fehlt:
        return False, "Pflichtfeld fehlt: " + ", ".join(fehlt)
    n = zeilen(o)
    if n < min_zeilen:
        return False, "nur %d Zeilen, mindestens %d erwartet" % (n, min_zeilen)
    if alt:
        a = lade_objekt(alt)
        if a is not None:
            na = zeilen(a)
            if na > 0 and n < na * (1 - GRENZE_ZEILEN):
                return False, "Zeilen von %d auf %d gefallen (mehr als 30 Prozent)" % (na, n)
            sa, sn = stand_von(a), stand_von(o)
            if sa and not sn:
                return False, "Stand fehlt (vorher %s)" % sa
            if sa and sn and sn < sa:
                return False, "Stand %s ist aelter als vorher (%s)" % (sn, sa)
        if len(neu) < len(alt) * GRENZE_BYTES:
            return False, "Groesse von %d auf %d Bytes gefallen (unter 50 Prozent)" % (len(alt), len(neu))
    return True, ""


def ergebnis_art(alt, neu):
    """'unveraendert' bei gleichen Bytes, sonst 'OK'."""
    return "unveraendert" if alt is not None and alt == neu else "OK"


# ------------------------------------------------------------------ Gruppen
# lizenz: "frei" (freie Lizenz, amtliche Gemeinfreiheit, NC-Lizenz oder keine Lizenz genannt: Quellenangabe genuegt) oder
# "ungeklaert" (Share-Alike-Konflikt, Fremdschutz oder Nutzungsbedingungen, die noch nicht gelesen sind).
# Eingestuft nach den Quellenangaben in tools/daten/erzeuger.json und den Kopfkommentaren der Skripte. Die Nutzungsbedingungen der
# Quellen selbst sind nicht rechtlich geprueft. Ein ausdrueckliches Verbot der Nutzung macht eine Quelle ungeklaert.

BUENDEL_LIZENZ = {
    "analysten_haeuser": ("frei", "Yahoo Finance, abgeleitete Werte, Quellenangabe in NOTICE"),
    "btc_frueh": ("frei", "Coin Metrics, CC BY-NC 4.0, nicht kommerzielle Nutzung mit Quellenangabe"),
    "damodaran": ("frei", "NYU Stern (Damodaran), keine Lizenz genannt, Nennung erwuenscht"),
    "emissionen_epa": ("frei", "US-Umweltbehoerde EPA, amtlich gemeinfrei"),
    "emissionen_eu": ("frei", "EU-Kommission, CC BY 4.0"),
    "epu": ("frei", "policyuncertainty.com, CC BY 4.0"),
    "fed_punkte": ("frei", "Federal Reserve, amtlich gemeinfrei"),
    "gold": ("ungeklaert", "IWF, Nutzungsbedingungen ungeprueft"),
    "gpr": ("frei", "Caldara und Iacoviello, CC BY"),
    "hist_cot": ("frei", "CFTC, amtlich gemeinfrei"),
    "hist_krypto": ("ungeklaert", "alternative.me, API-Bedingungen ohne freie Lizenz"),
    "hist_rezession": ("ungeklaert", "NY Fed, Nutzungsbedingungen ungeprueft"),
    "historie": ("ungeklaert", "Jorda-Schularick-Taylor CC BY-NC-SA, Dallas Fed ungeprueft"),
    "institutionen": ("ungeklaert", "ParlGov CC BY-NC-SA, V-Dem, CHES, Wikipedia (Share-Alike), Seed-Dateien"),
    "kaufkraft": ("ungeklaert", "Weltbank CC BY und Economist CC BY, UNDP-Anteil ungeprueft"),
    "lange_reihen": ("frei", "BLS und Federal Reserve gemeinfrei, Weltbank Pink Sheet CC BY 4.0"),
    "langreihen": ("frei", "Riksbank (frei nutzbar mit Quelle) und Norges Bank (Kopien mit Quelle, unveraendert)"),
    "lebensrenditen": ("frei", "Bessembinder (ASU), keine Lizenz genannt, nur eigene Auszaehlung"),
    "leitzins": ("ungeklaert", "BIS, Nutzungsbedingungen ungeprueft"),
    "politik": ("frei", "CIA World Factbook gemeinfrei, Wikidata CC0, Behoerdenliste eigen"),
    "schulden": ("frei", "Weltbank WDI, CC BY 4.0"),
    "sec_cluster": ("frei", "SEC EDGAR gemeinfrei, Ergebnisse mit Yahoo-Kursen gerechnet, Quellenangabe in NOTICE"),
    "sec_gesamt13f": ("frei", "SEC EDGAR, amtlich gemeinfrei"),
    "sec_investoren": ("frei", "SEC EDGAR, amtlich gemeinfrei"),
    "staatsgeld_eu": ("frei", "EU-Kommission FTS, CC BY 4.0"),
    "ucdp": ("frei", "UCDP/PRIO, CC BY 4.0"),
}

# Teile ohne Eintrag in erzeuger.json: eigene Erzeuger dieses Skripts.
# kind "eigen": datei (Asset) wird aus einem Skript erzeugt; "gesperrt": darf nicht laufen (Grund steht dabei).
EIGEN = {
    "kongress": dict(
        dateien=["copytrading/kongress.json"], lizenz=("frei", "unitedstates/congress-legislators, CC0"), min=400, pflicht=["aktuell", "ehemalig"],
        quelle="https://unitedstates.github.io/congress-legislators/", hosts=["unitedstates.github.io"]),
    "personen": dict(
        dateien=["copytrading/personen.json"], lizenz=("frei", "unitedstates/congress-legislators, CC0"), min=400, pflicht=["p"],
        quelle="https://unitedstates.github.io/congress-legislators/", hosts=["unitedstates.github.io"]),
    "sp500": dict(
        dateien=["indizes/sp500_mitglieder.json"], lizenz=("frei", "fja05680/sp500, MIT"), min=800, pflicht=["a"],
        quelle="https://github.com/fja05680/sp500", hosts=["raw.githubusercontent.com"], datentag=True),
    "ndx100": dict(
        dateien=["indizes/ndx100_mitglieder.json"], lizenz=("frei", "jmccarrell/n100tickers, MIT"), min=200, pflicht=["a"],
        quelle="https://github.com/jmccarrell/n100tickers", hosts=["raw.githubusercontent.com"], datentag=True),
    "entlassungen": dict(
        dateien=["behoerden/entlassungen.json"], lizenz=("frei", "WARN Feed (APVentureEngine), CC BY 4.0"), min=60, pflicht=["firmen"],
        quelle="https://github.com/APVentureEngine/warn-act-notices", hosts=["raw.githubusercontent.com"]),
    "lobbying": dict(
        dateien=["behoerden/lobbying.json"], lizenz=("frei", "Clerk of the House, amtlich gemeinfrei"), min=200, pflicht=["firmen"],
        quelle="https://disclosurespreview.house.gov/data/LD/", hosts=["disclosurespreview.house.gov"]),
    "leer_se": dict(
        dateien=["copytrading/leerpositionen_se.json"], lizenz=("frei", "Finansinspektionen, offene Daten mit Quellenangabe"), min=80, pflicht=["titel"],
        quelle="https://www.fi.se/BlankningsRegister/", hosts=["www.fi.se"]),
    "leer_fr": dict(
        dateien=["copytrading/leerpositionen_fr.json"], lizenz=("frei", "AMF auf data.gouv.fr, Licence Ouverte 2.0"), min=80, pflicht=["titel"],
        quelle="https://www.data.gouv.fr/api/1/datasets/historique-des-positions-courtes-nettes-rendues-publiques-depuis-le-1er-novembre-2012/",
        hosts=["www.data.gouv.fr", "static.data.gouv.fr"]),
    "lobby_welt": dict(
        dateien=["behoerden/lobby_welt.json"], lizenz=("ungeklaert", "EU-Transparenzregister, HATVP, Bundestag: Bedingungen je Quelle"), min=100,
        pflicht=["firmen"], quelle="EU, HATVP, Bundestag", hosts=[],
        gesperrt="Eingabedateien (eu.xml, hatvp.json) muessen von Hand geladen werden, kein Abruf im Skript"),
    "senat": dict(
        dateien=["copytrading/senat.json"],
        lizenz=("frei", "kadoa-org/congress-trading-monitor (MIT), amtliche Senate-eFD-Daten"),
        min=100, pflicht=["meldungen"],
        quelle="https://raw.githubusercontent.com/kadoa-org/congress-trading-monitor/main/public/data/trades.json",
        hosts=["raw.githubusercontent.com"]),
}

SENAT_SPIEGEL_URL = "https://raw.githubusercontent.com/kadoa-org/congress-trading-monitor/main/public/data/trades.json"
_SENAT_PTR_RE = re.compile(r"/ptr/([0-9a-fA-F-]{36})/")
_SENAT_TICKER_RE = re.compile(r"^[A-Z0-9][A-Z0-9.-]{0,9}$")
_SENAT_DATUM_RE = re.compile(r"^\d{4}-\d{2}-\d{2}$")


def _senat_normal(s):
    nfd = unicodedata.normalize("NFD", s or "")
    return "".join(ch for ch in nfd.lower() if ("a" <= ch <= "z") or ("0" <= ch <= "9"))


def _senat_kuerzel(raw):
    if not raw or not isinstance(raw, str):
        return None
    s = raw.strip().upper()
    if not s or s in ("--", "N/A", "NONE", "NULL"):
        return None
    return s if _SENAT_TICKER_RE.match(s) else None


def _senat_bericht_id(z):
    doc = z.get("doc_url") or ""
    m = _SENAT_PTR_RE.search(doc)
    if m:
        return m.group(1)
    zid = str(z.get("id") or "")
    if zid.startswith("senate_"):
        zid = zid[len("senate_"):]
    kern = zid.rsplit("_t", 1)[0]
    return kern if len(kern) == 36 else None


def _senat_geschaeft(z):
    art_map = {"purchase": "K", "sale (full)": "V", "sale": "V", "sale (partial)": "T", "exchange": "X"}
    a = art_map.get(str(z.get("transaction_type") or "").strip().lower())
    if not a:
        return None
    inhaber_map = {"spouse": "SP", "joint": "JT", "child": "DC", "dependent child": "DC"}
    i = inhaber_map.get(str(z.get("owner") or "").strip().lower(), "")
    datum = str(z.get("transaction_date") or "").strip()
    if not _SENAT_DATUM_RE.match(datum):
        return None
    von = z.get("amount_range_low")
    if not isinstance(von, (int, float)) or isinstance(von, bool) or von <= 0:
        return None
    von = int(von)
    bis_raw = z.get("amount_range_high")
    bis = int(bis_raw) if isinstance(bis_raw, (int, float)) and not isinstance(bis_raw, bool) else None
    spanne = str(z.get("amount_range_label") or "")
    offen = ("over" in spanne.lower()) or bis is None or bis <= von
    name = re.sub(r"\s+", " ", str(z.get("asset_name") or "")).strip()
    typ = str(z.get("asset_type") or "").strip() or "Other"
    kommentar = str(z.get("comment") or "").strip() or None
    return {"d": datum, "i": i, "k": _senat_kuerzel(z.get("ticker")), "n": name, "t": typ, "a": a, "von": von, "bis": None if offen else bis, "c": kommentar}


def senat_spiegel_vereinen(basis_obj, spiegel_zeilen, heute=None):
    """Wendet neue Senatsmeldungen aus dem MIT-Spiegel (kadoa-org/congress-trading-monitor) auf die Basis an.

    Entspricht market/SenatSpiegel.kt (neue + zusammen): dedupliziert nach Berichts-UUID, ordnet bekannte
    Personen ueber Kennung oder Namen zu und aktualisiert das Feld stand auf das juengste Eingangsdatum.
    """
    if not isinstance(spiegel_zeilen, list):
        raise ValueError("Spiegel-Antwort ist keine JSON-Liste")
    basis = dict(basis_obj) if isinstance(basis_obj, dict) else {}
    alt = list(basis.get("meldungen") or [])
    bekannte_ids = {m.get("id") for m in alt if isinstance(m, dict) and m.get("id")}
    sortiert = sorted((m for m in alt if isinstance(m, dict)), key=lambda m: str(m.get("eingang") or ""), reverse=True)
    nach_kennung = {}
    nach_name = {}
    for m in sortiert:
        v = str(m.get("vorname") or "")
        n = str(m.get("nachname") or "")
        k1 = _senat_normal(v) + "_" + _senat_normal(n)
        k2 = _senat_normal(v + n.split(",", 1)[0].strip())
        nach_kennung.setdefault(k1, m)
        nach_name.setdefault(k2, m)
    gruppen = {}
    for z in spiegel_zeilen:
        if not isinstance(z, dict):
            continue
        kammer = str(z.get("chamber") or "").lower()
        quelle = str(z.get("source_id") or "").lower()
        if kammer != "senate" and not quelle.startswith("senate"):
            continue
        bid = _senat_bericht_id(z)
        if not bid or bid in bekannte_ids:
            continue
        gruppen.setdefault(bid, []).append(z)
    neu = []
    for bid, liste in gruppen.items():
        erste = liste[0]
        eingang = str(erste.get("filing_date") or "").strip()
        if not _SENAT_DATUM_RE.match(eingang):
            continue
        pid = str(erste.get("filer_id") or "")
        if pid.startswith("senate_"):
            pid = pid[len("senate_"):]
        name = re.sub(r"\s+", " ", str(erste.get("filer_name") or "")).strip()
        vorbild = nach_kennung.get(pid) or nach_name.get(_senat_normal(name))
        if vorbild is not None:
            vorname, nachname = str(vorbild.get("vorname") or ""), str(vorbild.get("nachname") or "")
        elif " " in name:
            vorname, nachname = name.rsplit(" ", 1)
        elif name:
            vorname, nachname = "", name
        else:
            continue
        geschaefte = [g for g in (_senat_geschaeft(x) for x in liste) if g is not None]
        if not geschaefte:
            continue
        neu.append({
            "id": bid, "vorname": vorname, "nachname": nachname, "amt": "",
            "eingang": eingang, "titel": "Periodic Transaction Report", "papier": False, "geschaefte": geschaefte,
        })
    alle = sorted(alt + neu, key=lambda m: str(m.get("eingang") or ""), reverse=True)
    staende = [s for s in [basis.get("stand")] + [m.get("eingang") for m in neu] if isinstance(s, str) and _SENAT_DATUM_RE.match(s)]
    stand = max(staende) if staende else (heute.isoformat() if heute else "")
    aus = dict(basis)
    aus["stand"] = stand
    if not aus.get("quelle"):
        aus["quelle"] = "U.S. Senate PTR via kadoa-org/congress-trading-monitor (MIT)"
    aus["meldungen"] = alle
    return aus

# Stufen, deren Stand der Monat oder Tag der juengsten Daten in der Quelle ist (nicht der Abruftag): hoeheres Alter ist dort kein Versaeumnis
DATENTAG_TEILE = {"hist_rezession", "sec_gesamt13f"}

# Gruppen: name -> Teile (Kennungen aus erzeuger.json oder Schluessel aus EIGEN), Zeitgrenze je Teil in Sekunden, lang = nur mit --nur
GRUPPEN = {
    "kongress": dict(titel="Kongress und Personen", teile=["kongress", "personen"], zeit=900),
    "indizes": dict(titel="Indexmitglieder", teile=["sp500", "ndx100"], zeit=600),
    "washington": dict(titel="Washington: Entlassungen und Lobbying", teile=["entlassungen", "lobbying"], zeit=1200),
    "europa": dict(titel="Leerverkaeufe in Europa", teile=["leer_se", "leer_fr", "lobby_welt"], zeit=900),
    "senat": dict(titel="Senat (Spiegel kadoa-org, MIT)", teile=["senat"], zeit=600),
    "marktdaten": dict(
        titel="Indikatoren und Marktreihen",
        teile=["hist_cot", "hist_krypto", "hist_rezession", "fed_punkte", "epu", "gpr", "lange_reihen", "leitzins", "btc_frueh"], zeit=1500),
    "welt": dict(
        titel="Weltdaten", teile=["kaufkraft", "schulden", "historie", "ucdp", "langreihen", "gold", "damodaran", "lebensrenditen", "politik"], zeit=2400),
    "firmen": dict(titel="Firmen: Emissionen und Staatsgeld", teile=["emissionen_epa", "emissionen_eu", "staatsgeld_eu"], zeit=2400),
    "sec_13f": dict(titel="SEC 13F: Investoren, Gesamt, Cluster", teile=["sec_investoren", "sec_gesamt13f", "sec_cluster"], zeit=3600, lang=True),
    "yahoo": dict(titel="Yahoo: Analystenhaeuser", teile=["analysten_haeuser"], zeit=3000, lang=True),
    "institutionen": dict(titel="Institutionen, Boersen, Parteien", teile=["institutionen"], zeit=3000, lang=True),
}

# Ohne Erzeuger oder mit Eingabedateien von Hand: nur im Bericht als Luecke gefuehrt
OHNE_ERZEUGER = {
    "indikatoren/finder_top20.json": "Gradle-Werkzeug finderTop20 (alte Stichtage eingefroren), datenaktuell.sh ruft es einmal im Monat, Pruefung tools/finder_top20_faellig.py",
    "copytrading/haus.json": "Gradle-Werkzeug HausSammlung (desktop/src/test), liest das Clerk-Archiv, nicht im Orchestrator (andere Agenten bauen parallel)",
    "copytrading/vermoegen.json": "Gradle-Werkzeug HausSammlung, jaehrliche Meldung",
    "copytrading/papier.json": "tools/kongress-papier (Texterkennung der Papiermeldungen, von Hand)",
    "copytrading/regierung.json": "tools/praesident und tools/politik, OGE-PDFs von Hand",
    "copytrading/praesident.json": "tools/praesident/verlauf.py, braucht regierung.json und Kurse",
    "copytrading/verlauf.json": "tools/sec/verlauf_bauen.py (13F bei EDGAR, Kurse Yahoo; neue Anleger bauen, vorhandene um neue Quartale verlaengern)",
    "copytrading/bilder.json": "tools/copytrading/regierung_bilder.py (Wikidata, nur bei neuen Personen)",
}


# ------------------------------------------------------------------ Hilfen

def lesen(pfad):
    try:
        with open(pfad, "rb") as f:
            return f.read()
    except OSError:
        return None


def schreiben(pfad, b):
    os.makedirs(os.path.dirname(pfad), exist_ok=True)
    tmp = pfad + ".neu"
    with open(tmp, "wb") as f:
        f.write(b)
    os.replace(tmp, pfad)


def asset(name):
    return os.path.join(ASSETS, *name.split("/"))


def holen(url, ziel, ua=UA, max_bytes=60_000_000):
    """Laedt eine Datei nach ziel. Wirft Gesperrt bei 403 oder 429."""
    req = urllib.request.Request(url, headers={"User-Agent": ua})
    try:
        with urllib.request.urlopen(req, timeout=120) as r:
            daten = r.read(max_bytes + 1)
    except urllib.error.HTTPError as e:
        if e.code in (403, 429):
            raise Gesperrt("HTTP %d von %s" % (e.code, url.split("/")[2]))
        raise
    if len(daten) > max_bytes:
        raise RuntimeError("Antwort zu gross: " + url)
    os.makedirs(os.path.dirname(ziel), exist_ok=True)
    with open(ziel, "wb") as f:
        f.write(daten)


class Gesperrt(Exception):
    pass


def umgebung():
    e = dict(os.environ)
    e["PYTHONIOENCODING"] = "utf-8"
    e["SEC_KENNUNG"] = SEC_UA
    return e


def ausfuehren(befehl, zeit, cwd=None, extra_env=None):
    """(code, ausgabe). code 124 bei Zeitgrenze."""
    env = umgebung()
    if extra_env:
        env.update(extra_env)
    try:
        r = subprocess.run(befehl, cwd=cwd or WURZEL, env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=zeit)
        return r.returncode, r.stdout.decode("utf-8", "replace")
    except subprocess.TimeoutExpired as e:
        return 124, (e.stdout or b"").decode("utf-8", "replace")


GESPERRT_MUSTER = re.compile(r"\b(403|429)\b|gesperrt|Forbidden|Too Many Requests", re.I)


def letzte_zeile(text):
    z = [x.strip() for x in text.strip().splitlines() if x.strip()]
    return z[-1][:220] if z else ""


# ------------------------------------------------------------------ Teile

def py(*a):
    return [sys.executable, "-I"] + list(a)


def eigen_lauf(k, spec, roh, heute):
    """Erzeugt die Dateien des Teils in roh/<k>/aus. Gibt (dict name->bytes, fehlertext) zurueck. Wirft Gesperrt."""
    ordner = os.path.join(roh, k)
    aus = os.path.join(ordner, "aus")
    shutil.rmtree(aus, ignore_errors=True)
    os.makedirs(aus)
    name = spec["dateien"][0]
    ziel = os.path.join(aus, os.path.basename(name))
    zeit = spec.get("zeit", 900)
    if k == "kongress":
        for f in ("legislators-current.json", "legislators-historical.json"):
            holen("https://unitedstates.github.io/congress-legislators/" + f, os.path.join(ordner, f))
            time.sleep(2)
        c, o = ausfuehren(py("tools/copytrading/kongress.py", ordner, ziel, heute.isoformat()), zeit)
        if c == 0:
            # Portraets der Mitglieder (assets/copytrading/kongress), die App ruft sie nicht selbst ab; vorhandene bleiben
            c2, o2 = ausfuehren(py("tools/copytrading/kongress_bilder.py", ziel, os.path.join(ASSETS, "copytrading", "kongress")), zeit)
            o += "\n" + o2
            if c2 != 0:
                c = c2
    elif k == "personen":
        for f in ("legislators-current.json", "committee-membership-current.json", "committees-current.json"):
            holen("https://unitedstates.github.io/congress-legislators/" + f, os.path.join(ordner, f))
            time.sleep(2)
        c, o = ausfuehren(py("tools/copytrading/personen.py", ordner, ziel), zeit)
        if c == 0:
            neu, alt = lade_objekt(lesen(ziel) or b""), lade_objekt(lesen(asset(name)) or b"")
            if neu is not None and alt is not None and "x" not in neu and "x" in alt:
                neu["x"] = alt["x"]  # Parteien weiterer Regierungsmitglieder (Wikidata) bleiben, regierung_bilder.py erneuert sie getrennt
                with open(ziel, "w", encoding="utf-8", newline="\n") as f:
                    json.dump(neu, f, ensure_ascii=False, separators=(",", ":"))
    elif k in ("sp500", "ndx100"):
        skript = "tools/indizes/sp500_mitglieder.py" if k == "sp500" else "tools/indizes/ndx100_mitglieder.py"
        c, o = ausfuehren(py(skript, ziel), zeit)
    elif k == "entlassungen":  # ohne -I: das Skript importiert namen.py aus seinem eigenen Ordner (eigener Code)
        c, o = ausfuehren([sys.executable, "entlassungen.py", asset("katalog.json"), ziel], zeit, cwd=os.path.join(WURZEL, "tools", "washington"))
    elif k == "lobbying":
        zw = os.path.join(ordner, "ld")
        os.makedirs(zw, exist_ok=True)
        c, o = ausfuehren([sys.executable, "lobbying.py", asset("katalog.json"), zw, ziel], zeit, cwd=os.path.join(WURZEL, "tools", "washington"))
    elif k == "leer_se":
        c, o = ausfuehren(py("tools/fi_blankning/holen.py", ziel), zeit)
    elif k == "leer_fr":
        c, o = ausfuehren(py("tools/amf/holen.py", ziel), zeit)
    elif k == "senat":
        spiegel = os.path.join(ordner, "trades.json")
        holen(SENAT_SPIEGEL_URL, spiegel)
        zeilen_spiegel = json.loads((lesen(spiegel) or b"[]").decode("utf-8"))
        basis = lade_objekt(lesen(asset(name)) or b"") or {}
        vereint = senat_spiegel_vereinen(basis, zeilen_spiegel, heute)
        with open(ziel, "w", encoding="utf-8", newline="\n") as f:
            json.dump(vereint, f, ensure_ascii=False, separators=(",", ":"))
        c, o = 0, ""
    else:
        return {}, "kein Erzeuger"
    if GESPERRT_MUSTER.search(o) and c != 0:
        raise Gesperrt(letzte_zeile(o))
    if c == 124:
        return {}, "Zeitgrenze von %d Sekunden erreicht" % zeit
    if c != 0:
        return {}, "Skript endete mit Code %d: %s" % (c, letzte_zeile(o))
    b = lesen(ziel)
    if b is None:
        return {}, "Skript lieferte keine Datei"
    return {name: b}, ""


class Zeile:
    def __init__(self, datei, gruppe, teil, lizenz):
        self.datei, self.gruppe, self.teil, self.lizenz = datei, gruppe, teil, lizenz
        self.stand_v = self.stand_n = ""
        self.zeilen_v = self.zeilen_n = 0
        self.ergebnis = "nicht gelaufen"
        self.grund = ""
        self.alter_n = None


def momentaufnahme(zeile, vorher, nachher):
    ov, on = lade_objekt(vorher or b""), lade_objekt(nachher or b"")
    zeile.stand_v, zeile.stand_n = stand_von(ov), stand_von(on)
    zeile.zeilen_v, zeile.zeilen_n = zeilen(ov), zeilen(on)


def bundle_stufen(erz):
    return {s["kennung"]: s for s in list(erz["stufen"]) + list(erz.get("ausserhalb_des_buendels", []))}


def naechste_13f_ausgabe(o):
    """Die SEC veroeffentlicht den 13F-Datensatz eines Quartals etwa fuenf Tage nach Ende des Meldefensters (bis + 3 Monate). Gibt den
    ersten Tag zurueck, ab dem ein neuer Datensatz da sein kann, oder None ohne Angabe bis."""
    try:
        d = datetime.date.fromisoformat(o["bis"])
    except (KeyError, ValueError, TypeError):
        return None
    m = d.month + 3
    j = d.year + (m - 1) // 12
    m = (m - 1) % 12 + 1
    return datetime.date(j, m, min(d.day, 28)) + datetime.timedelta(days=5)


def faellig(dateien, turnus, heute, alle, teil=""):
    """(bool, text). Faellig, wenn das aelteste Standdatum mindestens den Turnus alt ist."""
    if teil == "sec_gesamt13f":
        ab = naechste_13f_ausgabe(lade_objekt(lesen(asset(dateien[0])) or b"") or {})
        if ab is not None and heute < ab:
            return False, "naechster 13F-Datensatz der SEC erst ab %s" % ab.isoformat()
    if alle:
        return True, "mit --alle"
    staende = []
    for d in dateien:
        s = stand_von(lade_objekt(lesen(asset(d)) or b""))
        if s:
            staende.append(s)
    if not staende:
        return True, "Stand unbekannt"
    a = alter_tage(min(staende), heute)
    if a is None:
        return True, "Stand unlesbar"
    t = turnus if turnus and turnus > 0 else 91
    if a >= t:
        return True, "%d Tage alt, Turnus %d" % (a, t)
    return False, "%d Tage alt, Turnus %d, noch nicht faellig" % (a, t)


def lauf_gruppe(name, g, opt, erz, zeilen_liste, stand):
    stufen = bundle_stufen(erz)
    for teil in g["teile"]:
        if teil in EIGEN:
            spec = EIGEN[teil]
            dateien, lizenz, turnus = spec["dateien"], spec["lizenz"], spec.get("turnus", 7)
        else:
            s = stufen.get(teil)
            if s is None:
                continue
            dateien, lizenz, turnus = s.get("dateien", []), BUENDEL_LIZENZ.get(teil, ("ungeklaert", "nicht eingestuft")), s.get("turnus_tage", 0)
        teil_zeilen = [Zeile(d, name, teil, lizenz) for d in dateien]
        zeilen_liste.extend(teil_zeilen)
        vorher = {d: lesen(asset(d)) for d in dateien}
        for z in teil_zeilen:
            momentaufnahme(z, vorher[z.datei], vorher[z.datei])
            z.ergebnis = "unveraendert"
        if lizenz[0] == "ungeklaert" and not opt["ungeklaert"]:
            for z in teil_zeilen:
                z.ergebnis = "uebersprungen"
                z.grund = "Nutzungsbedingungen noch nicht geklaert (%s), Lauf ohne --ungeklaert" % lizenz[1]
            continue
        if teil in EIGEN and EIGEN[teil].get("gesperrt"):
            for z in teil_zeilen:
                z.ergebnis = "gesperrt"
                z.grund = EIGEN[teil]["gesperrt"]
            stand["gesperrt"] = True
            continue
        ok, text = faellig(dateien, turnus, opt["heute"], opt["alle"], teil)
        if not ok:
            for z in teil_zeilen:
                z.ergebnis = "unveraendert"
                z.grund = text
            continue
        if opt["trocken"]:
            for z in teil_zeilen:
                z.ergebnis = "faellig" if ok else "nicht faellig"
                z.grund = text + " (Trockenlauf)"
            continue
        if stand["gesperrte_hosts"] & set((EIGEN.get(teil) or stufen.get(teil) or {}).get("hosts") or []):
            for z in teil_zeilen:
                z.ergebnis = "uebersprungen"
                z.grund = "Quelle in diesem Lauf gesperrt"
            continue
        try:
            if teil in EIGEN:
                spec = dict(EIGEN[teil], zeit=g["zeit"])
                neu, fehler = eigen_lauf(teil, spec, opt["roh"], opt["heute"])
            else:
                neu, fehler = bundle_lauf(teil, stufen[teil], g["zeit"], opt, erz)
        except Gesperrt as e:
            stand["gesperrt"] = True
            stand["gesperrte_hosts"] |= set((EIGEN.get(teil) or stufen.get(teil) or {}).get("hosts") or [])
            wiederherstellen(vorher)
            for z in teil_zeilen:
                z.ergebnis = "gesperrt"
                z.grund = "403 oder 429 der Quelle, nichts wiederholt: " + str(e)
            continue
        except Exception as e:  # jeder andere Fehler: alter Stand bleibt
            wiederherstellen(vorher)
            for z in teil_zeilen:
                z.ergebnis = "Fehler"
                z.grund = "%s: %s" % (type(e).__name__, str(e)[:200])
            continue
        if fehler and not neu:
            wiederherstellen(vorher)
            for z in teil_zeilen:
                z.ergebnis = "Fehler"
                z.grund = fehler
            continue
        for z in teil_zeilen:
            b = neu.get(z.datei)
            if b is None:
                z.ergebnis, z.grund = "Fehler", fehler or "Datei nicht erzeugt"
                continue
            mz = (EIGEN.get(teil) or {}).get("min", 1)
            pf = (EIGEN.get(teil) or {}).get("pflicht", ())
            gut, grund = plausibel(vorher[z.datei], b, mz, pf)
            if not gut:
                wiederherstellen({z.datei: vorher[z.datei]})
                z.ergebnis, z.grund = "Fehler", "nicht plausibel, alte Datei bleibt: " + grund
                continue
            if vorher[z.datei] != b:
                schreiben(asset(z.datei), b)
            z.ergebnis = ergebnis_art(vorher[z.datei], b)
            momentaufnahme(z, vorher[z.datei], b)
            if fehler:
                z.grund = fehler
        # Bundle-Teile haben die Dateien schon selbst geschrieben und ggf. zurueckgerollt: nachpruefen
        for z in teil_zeilen:
            if teil in EIGEN:
                continue
            nach = lesen(asset(z.datei))
            momentaufnahme(z, vorher[z.datei], nach)
            if z.ergebnis in ("OK", "unveraendert"):
                z.ergebnis = ergebnis_art(vorher[z.datei], nach)


def wiederherstellen(vorher):
    for d, b in vorher.items():
        if b is None:
            if os.path.exists(asset(d)):
                os.remove(asset(d))
        elif lesen(asset(d)) != b:
            schreiben(asset(d), b)


def bundle_lauf(teil, stufe, zeit, opt, erz):
    """Fuehrt eine Stufe aus tools/daten/erzeuger.json ueber alles_aktualisieren.py aus, aber ohne Manifest-Nachlauf."""
    ordner = os.path.join(opt["roh"], teil)
    os.makedirs(ordner, exist_ok=True)
    eig = dict(erz)
    eig["nachlauf"] = []   # daten/manifest.json bleibt unberuehrt
    ez = os.path.join(ordner, "erzeuger.json")
    with open(ez, "w", encoding="utf-8", newline="\n") as f:
        json.dump(eig, f, ensure_ascii=False)
    bericht = os.path.join(ordner, "bericht.txt")
    c, o = ausfuehren(
        py("tools/daten/alles_aktualisieren.py", "--nur", teil, "--erzeuger", ez, "--zwischen", os.path.join(ordner, "zw"),
           "--zeitgrenze", str(max(60, zeit - 30)), "--bericht", bericht, "--heute", opt["heute"].isoformat()),
        zeit + 60)
    if c == 124:
        raise RuntimeError("Zeitgrenze von %d Sekunden erreicht" % zeit)
    # alles_aktualisieren rollt bei Fehlern selbst zurueck. Meldet es gesperrt (Code 3), folgt kein zweiter Versuch.
    if c == 3:
        raise Gesperrt(letzte_zeile(o))
    fehler = ""
    if c != 0:
        zeilen_f = [x.strip() for x in o.splitlines() if re.search(r"gescheitert|Pruefung|uebersprungen|Befehl endete|SEC_KENNUNG", x)]
        fehler = ("; ".join(zeilen_f[:3]) or letzte_zeile(o))[:300]
        return {}, fehler or "Code %d" % c
    # Ergebnis: die Dateien liegen bereits an ihrem Platz
    return {d: lesen(asset(d)) for d in stufe.get("dateien", []) if lesen(asset(d)) is not None}, ""


# ------------------------------------------------------------------ Bericht

def bericht_text(zl, opt, dauer, uebersprungene):
    heute = opt["heute"]
    z_ok = sum(1 for z in zl if z.ergebnis == "OK")
    z_gleich = sum(1 for z in zl if z.ergebnis == "unveraendert")
    z_fehler = sum(1 for z in zl if z.ergebnis == "Fehler")
    z_gesperrt = sum(1 for z in zl if z.ergebnis == "gesperrt")
    t = ["# Aktualisierungsbericht", "",
         "Lauf am %s, %s%s, Dauer %d Minuten." % (heute.isoformat(), "mit ungeklaerten Quellen" if opt["ungeklaert"] else "nur geklaerte Quellen",
                                                  ", Trockenlauf" if opt["trocken"] else "", dauer // 60),
         "Dateien: %d aktualisiert (OK), %d unveraendert, %d Fehler, %d gesperrt." % (z_ok, z_gleich, z_fehler, z_gesperrt), "",
         "Zeilen: Datei | Stand vorher | Stand nachher | Zeilen vorher | Zeilen nachher | Ergebnis | Lizenz | Grund", ""]
    for z in zl:
        t.append("- %s | %s | %s | %d | %d | %s | %s | %s" % (
            z.datei, z.stand_v or "-", z.stand_n or "-", z.zeilen_v, z.zeilen_n, z.ergebnis, z.lizenz[0], z.grund or "-"))
    t += ["", "Ohne Erzeuger im Orchestrator (Luecken):", ""]
    for d, g in OHNE_ERZEUGER.items():
        t.append("- %s: %s | Stand %s | %s Tage alt" % (d, g, stand_von(lade_objekt(lesen(asset(d)) or b"")) or "-",
                                                     alter_tage(stand_von(lade_objekt(lesen(asset(d)) or b"")), heute)))
    if uebersprungene:
        t += ["", "Gruppen nicht gelaufen (lang, mit --nur starten): " + ", ".join(uebersprungene)]
    t += ["", "Nach dem Lauf: daten/manifest.json wurde nicht angefasst. Wer die Dateien ueber das signierte Datenpaket ausliefern will, baut das Manifest",
          "(python -I tools/daten/manifest.py bauen) und signiert es selbst.", ""]
    return "\n".join(t)


def alter_pruefen(opt, erz):
    stufen = bundle_stufen(erz)
    heute, rot, ausnahmen = opt["heute"], 0, []
    print("%-44s %-10s %5s  %s" % ("Datei", "Stand", "Tage", "Frist/Hinweis"))
    gesehen = set()
    for n, g in GRUPPEN.items():
        for teil in g["teile"]:
            spec = EIGEN.get(teil) or stufen.get(teil) or {}
            lizenz = EIGEN[teil]["lizenz"] if teil in EIGEN else BUENDEL_LIZENZ.get(teil, ("ungeklaert", ""))
            turnus = spec.get("turnus", 7) if teil in EIGEN else spec.get("turnus_tage", 0)
            frist = max(14, turnus or 91)
            for d in spec.get("dateien", []):
                gesehen.add(d)
                s = stand_von(lade_objekt(lesen(asset(d)) or b""))
                a = alter_tage(s, heute)
                notiz = "Frist %d" % frist
                if lizenz[0] == "ungeklaert" and not opt["ungeklaert"]:
                    ausnahmen.append((d, "ungeklaert, ohne --ungeklaert nicht erneuert"))
                    notiz = "Ausnahme: ungeklaert"
                elif spec.get("gesperrt"):
                    ausnahmen.append((d, "Quelle gesperrt: " + spec["gesperrt"][:80]))
                    notiz = "Ausnahme: Quelle gesperrt"
                elif spec.get("datentag") or teil in DATENTAG_TEILE:
                    ausnahmen.append((d, "Stand ist der Tag der letzten Aenderung in der Quelle"))
                    notiz = "Ausnahme: Datentag"
                elif a is None or a > frist:
                    rot += 1
                    notiz = "ZU ALT (Frist %d)" % frist
                print("%-44s %-10s %5s  %s" % (d, s or "-", "-" if a is None else a, notiz))
    for d, g in OHNE_ERZEUGER.items():
        s = stand_von(lade_objekt(lesen(asset(d)) or b""))
        a = alter_tage(s, heute)
        print("%-44s %-10s %5s  Ausnahme: ohne Erzeuger im Orchestrator" % (d, s or "-", "-" if a is None else a))
    print("Ausnahmen (nicht in der Pruefung): %d, ohne Erzeuger: %d. Zu alt: %d" % (len(ausnahmen), len(OHNE_ERZEUGER), rot))
    return 1 if rot else 0


def optionen(argv):
    opt = dict(nur=set(), alter=False, trocken=False, ungeklaert=False, alle=False, liste=False, roh=None, heute=datetime.date.today())
    i = 0
    while i < len(argv):
        a = argv[i]
        if a == "--nur":
            i += 1
            opt["nur"] = {x for x in argv[i].split(",") if x}
        elif a == "--trocken":
            opt["trocken"] = True
        elif a == "--offen":
            pass
        elif a == "--ungeklaert":
            opt["ungeklaert"] = True
        elif a == "--alle":
            opt["alle"] = True
        elif a == "--alter":
            opt["alter"] = True
        elif a == "--liste":
            opt["liste"] = True
        elif a == "--roh":
            i += 1
            opt["roh"] = argv[i]
        elif a == "--heute":
            i += 1
            opt["heute"] = datetime.date.fromisoformat(argv[i])
        else:
            raise SystemExit("Unbekannte Angabe: " + a + "\n" + __doc__)
        i += 1
    opt["roh"] = opt["roh"] or os.environ.get("TRYFOLIO_ROH") or os.path.join(tempfile.gettempdir(), "tryfolio-roh")
    return opt


def main(argv=None):
    opt = optionen(sys.argv[1:] if argv is None else argv)
    with open(os.path.join(WURZEL, "tools", "daten", "erzeuger.json"), encoding="utf-8") as f:
        erz = json.load(f)
    unbekannt = opt["nur"] - set(GRUPPEN)
    if unbekannt:
        raise SystemExit("Unbekannte Gruppe: %s. Bekannt: %s" % (", ".join(sorted(unbekannt)), ", ".join(GRUPPEN)))
    if opt["alter"]:
        return alter_pruefen(opt, erz)
    if opt["liste"]:
        for n, g in GRUPPEN.items():
            print("%-14s %s%s | %s" % (n, "lang " if g.get("lang") else "", "Zeitgrenze %d s" % g["zeit"], ", ".join(g["teile"])))
        return 0
    os.makedirs(opt["roh"], exist_ok=True)
    start = time.time()
    zl, stand = [], dict(gesperrt=False, gesperrte_hosts=set())
    nicht = []
    for n, g in GRUPPEN.items():
        if opt["nur"] and n not in opt["nur"]:
            continue
        if not opt["nur"] and g.get("lang"):
            nicht.append(n)
            continue
        print("== Gruppe %s (%s)" % (n, g["titel"]), flush=True)
        lauf_gruppe(n, g, opt, erz, zl, stand)
        for z in zl:
            if z.gruppe == n:
                print("   %-45s %s %s" % (z.datei, z.ergebnis, z.grund[:120]), flush=True)
    for z in zl:
        z.alter_n = alter_tage(z.stand_n or z.stand_v, opt["heute"])
    text = bericht_text(zl, opt, int(time.time() - start), nicht)
    if not opt["trocken"]:
        with open(os.path.join(WURZEL, "tools", "aktualisieren-bericht.md"), "w", encoding="utf-8", newline="\n") as f:
            f.write(text)
    print(text)
    if any(z.ergebnis == "gesperrt" and z.grund.startswith("403") for z in zl):
        return 3
    return 1 if any(z.ergebnis == "Fehler" for z in zl) else 0


if __name__ == "__main__":
    sys.exit(main())
