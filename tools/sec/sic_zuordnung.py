# -*- coding: utf-8 -*-
"""Zuordnung Kennung (CIK) zu SIC-Branche fuer die boersennotierten US-Firmen, als kleines Asset der App (assets/sec-sic.csv).

Warum: Der Branchenvergleich der App (Peer-Band) holte die Firmen einer Branche bisher seitenweise ueber sec.gov/cgi-bin/browse-edgar
(je SIC-Code bis zu elf Seiten, bei Banken ueber vier Minuten). Mit dieser Zuordnung entfaellt der Weg; die App schlaegt die Branche
lokal nach und holt zur Laufzeit nur noch die XBRL-frames und die Kurse.

Quelle: SEC EDGAR, data.sec.gov (US-Behoerde, gemeinfrei). Die Massendatei submissions.zip auf www.sec.gov liefert ohne
angemeldeten Kontakt 403 und wird deshalb nicht benutzt. Stattdessen:
  1. frames: alle Firmen mit Reingewinn (NetIncomeLoss) im letzten und vorletzten Kalenderjahr. Nur diese koennen im Vergleich
     vorkommen, die App braucht die frames ohnehin.
  2. je Firma data.sec.gov/submissions/CIK<10 Stellen>.json (SIC-Code, Kuerzel). Etwa 6.000 Abrufe, mit Pause und Fortsetzen.
  3. Zuordnung schreiben: nur Firmen mit mindestens einem Kuerzel und einem SIC-Code.

Ablauf:
  python -I sic_zuordnung.py frames   <ordner> [jahr]     Kennungen aus frames nach <ordner>/kennungen.txt (Standard: letztes Kalenderjahr)
  python -I sic_zuordnung.py holen    <ordner>            je Kennung die Meldungsliste, Zwischenstand in <ordner>/firmen.jsonl (erneut aufrufen = fortsetzen)
  python -I sic_zuordnung.py schreiben <ordner> <ziel>    Zuordnung nach <ziel> (assets/sec-sic.csv); schreibt nur, wenn alle Kennungen geholt sind
                                                          (mit --unvollstaendig trotzdem, Kopfzeile sagt es, die App nutzt so eine Datei nicht)
Hoefliche Abrufe: neutrale Browserkennung ohne Kontaktdaten (Umgebungsvariable SEC_KENNUNG ersetzt sie), mindestens 2 Sekunden Pause
je Abruf, bei 403 oder 429 sofortiger Abbruch ohne Umgehung (Ausgabe und Rueckgabewert 2).
"""
import datetime as dt
import gzip
import json
import os
import sys
import time
import urllib.error
import urllib.request

PAUSE = 2.0
FRAMES = "https://data.sec.gov/api/xbrl/frames/us-gaap/NetIncomeLoss/USD/CY{jahr}.json"
SUBMISSIONS = "https://data.sec.gov/submissions/CIK{cik:010d}.json"
FORMAT = "v1"


def kennung():
    return os.environ.get("SEC_KENNUNG") or (
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Safari/537.36")


class Gesperrt(Exception):
    pass


_letzter = [0.0]


def abruf(url):
    """Text of the response; before each fetch waits until at least PAUSE seconds have passed since the last one. None on 404."""
    for versuch in range(4):
        warte = _letzter[0] + PAUSE - time.time()
        if warte > 0:
            time.sleep(warte)
        _letzter[0] = time.time()
        req = urllib.request.Request(url, headers={"User-Agent": kennung(), "Accept-Encoding": "gzip", "Accept": "*/*"})
        try:
            with urllib.request.urlopen(req, timeout=120) as r:
                b = r.read()
                if r.headers.get("Content-Encoding") == "gzip":
                    b = gzip.decompress(b)
                return b.decode("utf-8", "replace")
        except urllib.error.HTTPError as e:
            if e.code in (403, 429):
                raise Gesperrt("%s liefert %d" % (url, e.code))
            if e.code == 404:
                return None
            if versuch == 3:
                raise
        except (urllib.error.URLError, TimeoutError, ConnectionError):
            if versuch == 3:
                raise
        time.sleep(5 * (versuch + 1))
    return None


# ------------------------------------------------------------ Reading (testable without network)

def kennungen_aus_frames(text):
    """Identifiers (int) from a frames response; unreadable or empty: empty set."""
    try:
        daten = json.loads(text).get("data", [])
    except (ValueError, AttributeError):
        return set()
    aus = set()
    for e in daten:
        try:
            aus.add(int(e["cik"]))
        except (KeyError, TypeError, ValueError):
            continue
    return aus


def firma_aus_meldungen(text):
    """Compact entry {cik, sic, t (ticker), e (exchanges)} from a submissions response; None if unreadable."""
    try:
        o = json.loads(text)
        cik = int(o["cik"])
    except (ValueError, KeyError, TypeError):
        return None
    sic = str(o.get("sic") or "").strip()
    if not sic.isdigit():
        sic = ""
    kuerzel = [str(t).strip() for t in (o.get("tickers") or []) if str(t).strip()]
    boersen = [str(b).strip() for b in (o.get("exchanges") or []) if b and str(b).strip()]
    return {"cik": cik, "sic": sic, "t": kuerzel, "e": boersen}


def zuordnung_text(firmen, stand, vollstaendig=True, jahr=None):
    """Text of the file: header with # and per company 'cik,sic' (only with ticker and four-digit SIC code), sorted by identifier."""
    zeilen = sorted({(f["cik"], f["sic"]) for f in firmen if f.get("t") and len(f.get("sic", "")) == 4})
    kopf = [
        "# Zuordnung CIK,SIC der boersennotierten US-Firmen mit Berichten in frames (tools/sec/sic_zuordnung.py)",
        "# Quelle: SEC EDGAR data.sec.gov submissions, US-Behoerde, gemeinfrei",
        "# format: " + FORMAT,
        "# stand: " + stand,
        "# vollstaendig: " + ("ja" if vollstaendig else "nein"),
        "# firmen: " + str(len(zeilen)),
    ]
    return "\n".join(kopf + ["%d,%s" % z for z in zeilen]) + "\n"


# ------------------------------------------------------------ Steps

def schritt_frames(ordner, jahr):
    os.makedirs(ordner, exist_ok=True)
    alle = set()
    for j in (jahr, jahr - 1):
        text = abruf(FRAMES.format(jahr=j))
        k = kennungen_aus_frames(text or "")
        print("frames CY%d: %d Firmen" % (j, len(k)))
        alle |= k
    if len(alle) < 1000:
        print("Zu wenige Kennungen, Abbruch")
        return 1
    with open(os.path.join(ordner, "kennungen.txt"), "w", encoding="utf-8") as f:
        f.write("\n".join(str(c) for c in sorted(alle)) + "\n")
    print("kennungen.txt:", len(alle))
    return 0


def lies_kennungen(ordner):
    with open(os.path.join(ordner, "kennungen.txt"), encoding="utf-8") as f:
        return [int(z) for z in f.read().split() if z.isdigit()]


def lies_firmen(ordner):
    pfad = os.path.join(ordner, "firmen.jsonl")
    firmen = {}
    if os.path.exists(pfad):
        with open(pfad, encoding="utf-8") as f:
            for z in f:
                try:
                    o = json.loads(z)
                    firmen[o["cik"]] = o
                except (ValueError, KeyError):
                    continue
    return firmen

def schritt_holen(ordner):
    kennungen = lies_kennungen(ordner)
    firmen = lies_firmen(ordner)
    offen = [c for c in kennungen if c not in firmen]
    print("%d Kennungen, %d geholt, %d offen" % (len(kennungen), len(firmen), len(offen)))
    with open(os.path.join(ordner, "firmen.jsonl"), "a", encoding="utf-8") as f:
        for i, c in enumerate(offen, 1):
            text = abruf(SUBMISSIONS.format(cik=c))
            # 404: company without a list of filings, record as empty so that it is not requested again
            e = firma_aus_meldungen(text) if text else None
            f.write(json.dumps(e or {"cik": c, "sic": "", "t": [], "e": []}, ensure_ascii=False) + "\n")
            f.flush()
            if i % 100 == 0:
                print("%d von %d" % (i, len(offen)), flush=True)
    return 0


def schritt_schreiben(ordner, ziel, unvollstaendig):
    kennungen = lies_kennungen(ordner)
    firmen = lies_firmen(ordner)
    fehlt = [c for c in kennungen if c not in firmen]
    if fehlt and not unvollstaendig:
        print("Es fehlen %d von %d Kennungen, erst 'holen' abschliessen" % (len(fehlt), len(kennungen)))
        return 1
    text = zuordnung_text(list(firmen.values()), dt.date.today().isoformat(), vollstaendig=not fehlt)
    with open(ziel, "w", encoding="utf-8", newline="\n") as f:
        f.write(text)
    print("geschrieben:", ziel, len(text), "Zeichen")
    return 0


def main(argv):
    if len(argv) < 3:
        print(__doc__)
        return 1
    try:
        if argv[1] == "frames":
            jahr = int(argv[3]) if len(argv) > 3 else dt.date.today().year - 1
            return schritt_frames(argv[2], jahr)
        if argv[1] == "holen":
            return schritt_holen(argv[2])
        if argv[1] == "schreiben" and len(argv) >= 4:
            return schritt_schreiben(argv[2], argv[3], "--unvollstaendig" in argv)
    except Gesperrt as e:
        print("Gesperrt, Abbruch ohne Umgehung:", e)
        return 2
    print(__doc__)
    return 1


if __name__ == "__main__":
    sys.exit(main(sys.argv))
