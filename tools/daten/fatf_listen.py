#!/usr/bin/env python3
# Baut app/src/main/assets/globus/fatf.json: graue und schwarze Liste der FATF (Financial Action Task Force).
#
# Quelle und Bedingungen (am 26.11.2026 auf https://www.fatf-gafi.org/en/pages/terms-conditions.html gelesen): "Written content
# published by the FATF is licensed under a Creative Commons Attribution BY 4.0 licence (CC BY 4.0). This licence permits users to
# reproduce, distribute and adapt (including translate) such content for any purpose without seeking authorisation from the FATF."
# Verlangt: Quellenangabe "FATF (Monat, Jahr), Titel, Adresse" und bei Anpassung den Hinweis "This is an adaptation of an original
# work by the Financial Action Task Force (FATF). The opinions expressed and arguments employed in this adaptation should not be
# reported as representing the official views of the FATF or of its Members or of its Secretariat." (steht in NOTICE), kein Logo.
# Die Datei traegt nur die Namen der Laender, die auf den beiden Listen stehen, und die Stufe (eine Anpassung).
# robots.txt von www.fatf-gafi.org sperrt nur /content/dam/fatf-gafi/ und /adobe/dynamicmedia/deliver/.
#   Seite 1: Jurisdictions under Increased Monitoring (graue Liste, Ueberschriften der Laender vor dem Abschnitt
#            "No Longer subject to Increased Monitoring", die dort genannten Laender sind entfernt und zaehlen nicht)
#   Seite 2: High-Risk Jurisdictions subject to a Call for Action (schwarze Liste): Laender unter der Ueberschrift der
#            Gegenmassnahmen (countermeasures) und die uebrigen Laender (verstaerkte Sorgfalt, enhanced due diligence)
#
# Aufruf:
#   python -I tools/daten/fatf_listen.py holen <Ordner>                      laedt die beiden Seiten (Browserkennung, 2 s Pause)
#   python -I tools/daten/fatf_listen.py bauen <Ordner>                      liest sie aus dem Ordner und schreibt die Datei
# Danach: python tools/daten/manifest.py bauen   (nicht signieren)
#
# Pflege: die Listen aendern sich dreimal im Jahr (Februar, Juni, Oktober); die Adressen tragen Monat und Jahr (unten
# anpassen, die Listenseite der FATF verweist auf die neuen). Bei 403 oder 429 aufhoeren.
#
# Schnittstelle der Datei: stand (Tag der Veroeffentlichung), l = {alpha-3: Stufe}, Stufe 1 = graue Liste (verstaerkte
# Ueberwachung), 2 = schwarze Liste mit Aufruf zu verstaerkter Sorgfalt, 3 = schwarze Liste mit Aufruf zu Gegenmassnahmen

import html
import json
import os
import re
import sys
import time
import urllib.request

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import laender_namen  # noqa: E402

KENNUNG = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Safari/537.36"
BASIS = "https://www.fatf-gafi.org/en/publications/High-risk-and-other-monitored-jurisdictions/"
SEITEN = {"fatf_grau.html": BASIS + "increased-monitoring-october-2026.html", "fatf_schwarz.html": BASIS + "call-for-action-october-2026.html"}
EXTRA_ALIAS = {"virgin islands (uk)": "VGB", "democratic republic of korea": "PRK", "dprk": "PRK",
               "democratic people's republic of korea (dprk)": "PRK", "democratic people's republic of korea": "PRK"}


def repo():
    return os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))


def holen(ordner):
    os.makedirs(ordner, exist_ok=True)
    n = 0
    for datei, url in SEITEN.items():
        r = urllib.request.Request(url, headers={"User-Agent": KENNUNG, "Accept": "text/html"})
        with urllib.request.urlopen(r, timeout=120) as a:
            b = a.read()
        with open(os.path.join(ordner, datei), "wb") as f:
            f.write(b)
        print("%s: %d Bytes" % (datei, len(b)))
        n += 1
        time.sleep(2)
    print("Abrufe fatf-gafi.org: %d" % n)


def lesen_text(pfad):
    with open(pfad, encoding="utf-8", errors="replace") as f:
        return f.read()


def klartext(s):
    return re.sub(r"\s+", " ", html.unescape(re.sub(r"<[^>]+>", "", s))).strip()


def land(namen, name):
    n = klartext(name).lower().replace("�", "'")
    if n in EXTRA_ALIAS:
        return EXTRA_ALIAS[n]
    a = namen.a3(n)
    if a is None:
        raise SystemExit("Land ausgelassen? %r" % name)
    return namen.pruefen(a, name)


def tag(text):
    m = re.search(r"<h1[^>]*>(.*?)</h1>", text, re.S)
    t = klartext(m.group(1)) if m else ""
    m = re.search(r"(\d{1,2}) (January|February|March|April|May|June|July|August|September|October|November|December) (\d{4})", t)
    if not m:
        raise SystemExit("Datum der Liste nicht gefunden: %r" % t)
    monat = ["January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December"].index(m.group(2)) + 1
    return "%s-%02d-%02d" % (m.group(3), monat, int(m.group(1)))


def graue_liste(text, namen):
    kopf = re.search(r"Publication details", text)
    ende = re.search(r"<h4[^>]*>\s*Jurisdictions No Longer", text, re.I)
    bis = ende.start() if ende else None
    if kopf is None or bis is None:
        raise SystemExit("Aufbau der grauen Liste unerwartet")
    teil = text[kopf.end():bis]
    codes = []
    for m in re.finditer(r"<h([23])[^>]*>(.*?)</h\1>", teil, re.S):
        name = klartext(m.group(2))
        if name and name.lower() not in ("related materials",):
            codes.append(land(namen, name))
    if not 10 <= len(codes) <= 40 or len(set(codes)) != len(codes):
        raise SystemExit("unplausible graue Liste: %s" % codes)
    return codes


def schwarze_liste(text, namen):
    links = []
    for m in re.finditer(r'<a href="/en/countries/detail/([^"/]+)\.html">([^<]+)</a>', text):
        if m.group(1).lower() not in [x.lower() for x in links]:
            links.append(m.group(1))
    if not 1 <= len(links) <= 10:
        raise SystemExit("unplausible schwarze Liste: %s" % links)
    # Gegenmassnahmen: Ueberschriften zwischen der h2 mit "countermeasures" und der naechsten h2
    h2 = [(m.start(), klartext(m.group(1))) for m in re.finditer(r"<h2[^>]*>(.*?)</h2>", text, re.S)]
    start = next((p for p, t in h2 if "countermeasures" in t.lower()), None)
    if start is None:
        raise SystemExit("Abschnitt der Gegenmassnahmen nicht gefunden")
    ende = next((p for p, t in h2 if p > start), len(text))
    gegen = [land(namen, klartext(m.group(1))) for m in re.finditer(r"<h3[^>]*>(.*?)</h3>", text[start:ende], re.S) if klartext(m.group(1))]
    alle = [land(namen, s) for s in links]
    if not gegen or not set(gegen) <= set(alle):
        raise SystemExit("Gegenmassnahmen passen nicht zu den Laendern der Liste: %s gegen %s" % (gegen, alle))
    return gegen, [a for a in alle if a not in gegen]


def bauen(ordner):
    namen = laender_namen.Namen()
    grau = lesen_text(os.path.join(ordner, "fatf_grau.html"))
    schwarz = lesen_text(os.path.join(ordner, "fatf_schwarz.html"))
    tg, ts = tag(grau), tag(schwarz)
    if tg != ts:
        raise SystemExit("Die Listen tragen verschiedene Tage: %s und %s" % (tg, ts))
    l = {}
    for a in graue_liste(grau, namen):
        l[a] = 1
    gegen, sorgfalt = schwarze_liste(schwarz, namen)
    for a in sorgfalt:
        l[a] = 2
    for a in gegen:
        l[a] = 3
    out = {
        "stand": tg, "schema": 1,
        "quelle": "FATF (%s), Jurisdictions under Increased Monitoring und High-Risk Jurisdictions subject to a Call for Action, CC BY 4.0 (https://www.fatf-gafi.org/en/pages/terms-conditions.html)" % tg,
        "url": SEITEN["fatf_grau.html"],
        "einheit": "l: alpha-3 zu Stufe, 1 graue Liste, 2 schwarze Liste mit verstaerkter Sorgfalt, 3 schwarze Liste mit Gegenmassnahmen",
        "l": dict(sorted(l.items())),
    }
    ziel = os.path.join(repo(), "app", "src", "main", "assets", "globus", "fatf.json")
    with open(ziel, "w", encoding="utf-8", newline="\n") as f:
        json.dump(out, f, ensure_ascii=False, separators=(",", ":"))
    print("%s: %d Bytes, Stand %s, grau %d, schwarz %d (Gegenmassnahmen %s)" % (ziel, os.path.getsize(ziel), tg, sum(1 for v in l.values() if v == 1), len(sorgfalt) + len(gegen), gegen))


def main():
    if len(sys.argv) < 3 or sys.argv[1] not in ("holen", "bauen"):
        raise SystemExit("Aufruf: fatf_listen.py holen <Ordner> | fatf_listen.py bauen <Ordner>")
    if sys.argv[1] == "holen":
        holen(sys.argv[2])
    else:
        bauen(sys.argv[2])


if __name__ == "__main__":
    main()
