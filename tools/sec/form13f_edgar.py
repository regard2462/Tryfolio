# -*- coding: utf-8 -*-
"""13F-Meldungen direkt von EDGAR holen und als Zip im Format der "Form 13F Data Sets" der SEC ablegen.

Gedacht fuer die Zeit, in der die SEC den Quartals-Zip noch nicht veroeffentlicht hat. Das Ergebnis ist ein Zip mit
SUBMISSION.tsv, COVERPAGE.tsv, SUMMARYPAGE.tsv und INFOTABLE.tsv (nur die Spalten, die form13f_gesamt.py liest); es kommt
unter dem Namen der SEC-Zips in den Zwischenspeicher, danach laeuft form13f_gesamt.py unveraendert und schreibt
dasselbe Ausgabeformat wie sonst.

Ablauf:
  python -I form13f_edgar.py holen  <ordner> <jahr> <quartal>   Index laden, je Meldung die Volltextdatei holen, Zwischenstand in
                                                                <ordner>/meldungen.jsonl (Fortsetzen: einfach erneut aufrufen)
  python -I form13f_edgar.py zip    <ordner> <ziel.zip>         aus dem Zwischenstand den Zip schreiben
Der Index ist EDGAR full-index/<jahr>/QTR<quartal>/form.idx (13F-HR und 13F-HR/A). Meldungen anderer Berichtszeitraeume
werden mit geholt (der Zeitraum steht erst in der Meldung) und beim Schreiben des Zips gleich mit abgelegt.

Hoefliche Abrufe: Kennung wie form13f_gesamt.py (Umgebungsvariable SEC_KENNUNG, sonst gewoehnlicher Chrome mit
Platzhalter-Kontakt), mindestens 2 Sekunden Pause je Abruf, bei 403 oder 429 sofortiger Abbruch ohne Umgehung.
"""
import datetime as dt
import gzip
import html
import json
import os
import re
import sys
import time
import urllib.error
import urllib.request
import zipfile

PAUSE = 2.0
MONATE = ["JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC"]


def kennung():
    return os.environ.get("SEC_KENNUNG") or (
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) "
        "Chrome/130.0 Safari/537.36 research contact@example.org")


class Gesperrt(Exception):
    pass


_letzter = [0.0]


def abruf(url):
    """Text der Antwort; wartet vor jedem Abruf, bis seit dem letzten mindestens PAUSE Sekunden vergangen sind."""
    for versuch in range(4):
        warte = _letzter[0] + PAUSE - time.time()
        if warte > 0:
            time.sleep(warte)
        _letzter[0] = time.time()
        req = urllib.request.Request(url, headers={"User-Agent": kennung(), "Accept-Encoding": "gzip"})
        try:
            with urllib.request.urlopen(req, timeout=180) as r:
                b = r.read()
                if r.headers.get("Content-Encoding") == "gzip":
                    b = gzip.decompress(b)
                _letzter[0] = time.time()
                return b.decode("utf-8", "replace")
        except urllib.error.HTTPError as e:
            if e.code in (403, 429):
                raise Gesperrt("HTTP %d bei %s" % (e.code, url))
            if e.code == 404:
                return None
            time.sleep(10 * (versuch + 1))
        except Exception:  # noqa: BLE001
            time.sleep(10 * (versuch + 1))
    return ""


def index_laden(ordner, jahr, quartal):
    pfad = os.path.join(ordner, "form.idx")
    if not os.path.exists(pfad):
        t = abruf("https://www.sec.gov/Archives/edgar/full-index/%d/QTR%d/form.idx" % (jahr, quartal))
        if not t:
            raise SystemExit("Index nicht erhaeltlich")
        with open(pfad, "w", encoding="utf-8", newline="\n") as f:
            f.write(t)
    with open(pfad, encoding="utf-8") as f:
        zeilen = f.read().splitlines()
    kopf = next(i for i, z in enumerate(zeilen) if z.startswith("---"))
    liste = []
    for z in zeilen[kopf + 1:]:
        m = re.match(r"^(13F-HR(?:/A)?)\s+(.*?)\s+(\d+)\s+(\d{4}-\d{2}-\d{2})\s+(edgar/data/\S+)\s*$", z)
        if m:
            liste.append({"typ": m.group(1), "name": m.group(2), "cik": m.group(3), "datum": m.group(4), "pfad": m.group(5)})
    liste.sort(key=lambda e: (e["datum"], e["pfad"]))
    return liste


def tag(text, name):
    m = re.search(r"<%s>\s*(.*?)\s*</%s>" % (name, name), text, re.S | re.I)
    return html.unescape(m.group(1)).strip() if m else ""


def entpraefixt(t):
    return re.sub(r"<(/?)[A-Za-z0-9_]+:", r"<\1", t)


def lesen(text, eintrag):
    """Zerlegt die Volltextdatei in Kopf-, Deckblatt- und Zusammenfassungsdaten und die Aktienpositionen."""
    acc = re.sub(r"\.txt$", "", eintrag["pfad"].rsplit("/", 1)[1])
    kopf = text[:6000]
    m = re.search(r"CONFORMED PERIOD OF REPORT:\s*(\d{8})", kopf)
    periode = "%s-%s-%s" % (m.group(1)[:4], m.group(1)[4:6], m.group(1)[6:]) if m else ""
    x = entpraefixt(text)
    ber = re.search(r"<edgarSubmission.*?</edgarSubmission>", x, re.S)
    ber = ber.group(0) if ber else ""
    if not periode:
        p = tag(ber, "periodOfReport")  # MM-DD-YYYY
        if re.fullmatch(r"\d{2}-\d{2}-\d{4}", p):
            periode = "%s-%s-%s" % (p[6:], p[:2], p[3:5])
    name = tag(re.search(r"<filingManager>.*?</filingManager>", ber, re.S).group(0), "name") if "<filingManager>" in ber else eintrag["name"]
    posten = []
    summe = 0
    for b in re.findall(r"<infoTable>.*?</infoTable>", x, re.S):
        summe += 1
        if tag(b, "putCall"):
            continue
        if tag(b, "sshPrnamtType") != "SH":
            continue
        cusip = tag(b, "cusip").upper()
        try:
            wert = float(tag(b, "value"))
            stueck = float(tag(b, "sshPrnamt"))
        except ValueError:
            continue
        if len(cusip) != 9 or wert <= 0 or stueck <= 0:
            continue
        posten.append([tag(b, "nameOfIssuer"), tag(b, "titleOfClass"), cusip, wert, stueck])
    return {
        "acc": acc, "cik": eintrag["cik"].lstrip("0") or "0", "typ": eintrag["typ"], "datum": eintrag["datum"], "periode": periode,
        "bericht": tag(ber, "reportType"), "art": tag(ber, "amendmentType"), "name": name,
        "eintraege": int(tag(ber, "tableEntryTotal") or 0) or summe, "posten": posten,
    }


def holen(ordner, jahr, quartal):
    os.makedirs(ordner, exist_ok=True)
    liste = index_laden(ordner, jahr, quartal)
    pfad = os.path.join(ordner, "meldungen.jsonl")
    fertig = set()
    if os.path.exists(pfad):
        with open(pfad, encoding="utf-8") as f:
            for z in f:
                try:
                    fertig.add(json.loads(z)["acc"])
                except ValueError:
                    pass  # abgebrochene letzte Zeile
    offen = [e for e in liste if re.sub(r"\.txt$", "", e["pfad"].rsplit("/", 1)[1]) not in fertig]
    print("Index:", len(liste), "Meldungen, fertig:", len(fertig), "offen:", len(offen), flush=True)
    fehl = os.path.join(ordner, "fehler.log")
    t0 = time.time()
    n = 0
    with open(pfad, "a", encoding="utf-8", newline="\n") as aus:
        for e in offen:
            try:
                text = abruf("https://www.sec.gov/Archives/" + e["pfad"])
            except Gesperrt as ex:
                print("ABBRUCH:", ex, flush=True)
                sys.exit(3)
            if not text:
                with open(fehl, "a", encoding="utf-8") as f:
                    f.write("%s\t%s\t%s\n" % (dt.datetime.now().isoformat(timespec="seconds"), e["pfad"], "leer" if text == "" else "404"))
                continue
            try:
                satz = lesen(text, e)
            except Exception as ex:  # noqa: BLE001
                with open(fehl, "a", encoding="utf-8") as f:
                    f.write("%s\t%s\tLesefehler %r\n" % (dt.datetime.now().isoformat(timespec="seconds"), e["pfad"], ex))
                continue
            aus.write(json.dumps(satz, ensure_ascii=False, separators=(",", ":")) + "\n")
            aus.flush()
            n += 1
            if n % 50 == 0:
                s = time.time() - t0
                rest = (len(offen) - n) * s / n
                print("%d/%d, %.1f s je Meldung, Rest etwa %.1f h" % (n, len(offen), s / n, rest / 3600), flush=True)
    print("FERTIG", n, "Meldungen neu", flush=True)


def tsvfeld(s):
    return str(s).replace("\t", " ").replace("\r", " ").replace("\n", " ")


def datum_sec(iso):
    if not re.fullmatch(r"\d{4}-\d{2}-\d{2}", iso or ""):
        return ""
    return "%s-%s-%s" % (iso[8:], MONATE[int(iso[5:7]) - 1], iso[:4])


def zip_schreiben(ordner, ziel):
    # Je Meldung nur einmal (die letzte Zeile gewinnt, falls sie doppelt steht)
    saetze = {}
    with open(os.path.join(ordner, "meldungen.jsonl"), encoding="utf-8") as f:
        for z in f:
            try:
                s = json.loads(z)
            except ValueError:
                continue
            saetze[s["acc"]] = s
    with zipfile.ZipFile(ziel, "w", zipfile.ZIP_DEFLATED) as z:
        z.writestr("SUBMISSION.tsv", "ACCESSION_NUMBER\tFILING_DATE\tSUBMISSIONTYPE\tCIK\tPERIODOFREPORT\n" + "".join(
            "%s\t%s\t%s\t%s\t%s\n" % (s["acc"], datum_sec(s["datum"]), s["typ"], str(s["cik"]).zfill(10), datum_sec(s["periode"])) for s in saetze.values()))
        z.writestr("COVERPAGE.tsv", "ACCESSION_NUMBER\tREPORTTYPE\tAMENDMENTTYPE\tFILINGMANAGER_NAME\n" + "".join(
            "%s\t%s\t%s\t%s\n" % (s["acc"], tsvfeld(s["bericht"]), tsvfeld(s["art"]), tsvfeld(s["name"])) for s in saetze.values()))
        z.writestr("SUMMARYPAGE.tsv", "ACCESSION_NUMBER\tTABLEENTRYTOTAL\n" + "".join(
            "%s\t%d\n" % (s["acc"], s["eintraege"]) for s in saetze.values()))
        with z.open("INFOTABLE.tsv", "w") as f:
            f.write(b"ACCESSION_NUMBER\tNAMEOFISSUER\tTITLEOFCLASS\tCUSIP\tVALUE\tSSHPRNAMT\tSSHPRNAMTTYPE\tPUTCALL\n")
            for s in saetze.values():
                zeilen = "".join(
                    "%s\t%s\t%s\t%s\t%d\t%d\tSH\t\n" % (s["acc"], tsvfeld(p[0]), tsvfeld(p[1]), p[2], round(p[3]), round(p[4]))
                    for p in s["posten"])
                f.write(zeilen.encode("utf-8"))
    print("Zip:", ziel, len(saetze), "Meldungen")


if __name__ == "__main__":
    a = sys.argv[1:]
    if len(a) == 4 and a[0] == "holen":
        holen(a[1], int(a[2]), int(a[3]))
    elif len(a) == 3 and a[0] == "zip":
        zip_schreiben(a[1], a[2])
    else:
        raise SystemExit(__doc__)
