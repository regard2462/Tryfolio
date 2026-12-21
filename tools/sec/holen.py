# -*- coding: utf-8 -*-
"""Working file with US insider transactions (Form 4) for analyses, not for the app's assets.

The source is the SEC's Form 345 datasets (Insider Transactions Data Sets, one zip per quarter):
https://www.sec.gov/data-research/sec-markets-data/insider-transactions-data-sets
The SEC only serves them to requests with contact details in the user agent; the zips can also be downloaded in the browser.

Form 4 reports (no amendments) with purchases (P) and sales (S) on the exchange without
derivatives are taken over, aggregated per report and direction: shares, average price, value, holding afterwards. Plus the role of the
reporting person (S top: CEO, CFO, President, Chair; F other officers; A directors; N 10 % shareholders and others)
and whether a sale comes from a plan under Rule 10b5-1.

Invocation: python holen.py <ziel.json> <zip> [<zip> ...]

Supplement: the dataset of a quarter only appears weeks after its end. With --nachtrag the days after that are supplemented from the
daily EDGAR index files (daily-index/<Jahr>/QTR<n>/form.<JJJJMMTT>.idx): per Form 4 report one fetch of the
filing (.txt with the XML), converted into the same structure as the dataset rows. Key report and direction,
so that datasets arriving later do not deliver the same transactions twice.
  python holen.py <ziel.json> [--basis <old working file>] --nachtrag <cache folder> [--von JJJJ-MM-TT] [--bis JJJJ-MM-TT] [<zip> ...]
--von: first filing day of the supplement (otherwise the last day of the basis). Fetches per second: environment variable SEC_MAX_JE_SEKUNDE (default 2).
Without zips, --basis (previous state) serves as the foundation.
"""
import csv
import datetime as dt
import io
import json
import os
import re
import sys
import zipfile
import xml.etree.ElementTree as ET

csv.field_size_limit(1 << 24)
MONATE = {m: i for i, m in enumerate(["JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC"], 1)}
CEO_CFO = re.compile(r"chief executive|\bceo\b|chief financial|\bcfo\b|principal executive|principal financial")
VIZE = re.compile(r"\bvice\b|\bvp\b|\bsvp\b|\bevp\b|deputy|assistant|co-president")
PRAESIDENT = re.compile(r"\bpresident\b|\bchair(man|woman|person)?\b")


def datum(s):
    """'31-JUL-2026' -> '2026-07-31'"""
    try:
        t, m, j = s.strip().split("-")
        return "%04d-%02d-%02d" % (int(j), MONATE[m.upper()], int(t))
    except Exception:  # noqa: BLE001
        return ""


def tabelle(z, name):
    with z.open(name) as f:
        yield from csv.DictReader(io.TextIOWrapper(f, encoding="utf-8", errors="replace"), delimiter="\t", quoting=csv.QUOTE_NONE)


def rolle(beziehung, titel):
    b = beziehung.lower()
    t = titel.lower()
    officer = "officer" in b
    director = "director" in b
    spitze = bool(CEO_CFO.search(t)) or (not VIZE.search(t) and bool(PRAESIDENT.search(t)))
    if (officer or director) and spitze:
        return "S"
    if officer:
        return "F"
    if director:
        return "A"
    return "N"


GROSS_BLEIBT = {"LLC", "LP", "L.P.", "PLC", "NV", "N.V.", "SA", "S.A.", "AG", "SE", "ETF", "REIT", "USA", "US", "II", "III", "IV", "AI"}


def schoen(name):
    """Names entirely in capitals such as „REPUBLIC SERVICES, INC.“ as „Republic Services, Inc.“; suffixes such as
    /NEW/ or /DE/ are dropped. Names in mixed case remain."""
    import re
    n = re.sub(r"\s*/[A-Z]{2,4}/\s*$", "", name.strip())
    if not n or n != n.upper() or not any(c.isalpha() for c in n):
        return n
    worte = []
    for w in n.split(" "):
        kern = w.strip(",.()")
        if kern in GROSS_BLEIBT or (len(kern) <= 3 and "." not in kern and kern.isalpha() and kern not in ("INC", "CO", "THE", "AND", "OF", "LTD", "CORP")):
            worte.append(w)
        else:
            worte.append("-".join("'".join(u[:1].upper() + u[1:].lower() for u in t.split("'")) for t in w.split("-")))
    return " ".join(worte)


def zahl(s):
    try:
        return float(s)
    except (TypeError, ValueError):
        return None


def lesen(pfad, aus):
    z = zipfile.ZipFile(pfad)
    meldungen = {}
    for r in tabelle(z, "SUBMISSION.tsv"):
        if r["DOCUMENT_TYPE"].strip() != "4":
            continue
        k = r["ISSUERTRADINGSYMBOL"].strip().upper()
        if not k or k in ("NONE", "N/A", "NA") or " " in k or len(k) > 10:
            continue
        meldungen[r["ACCESSION_NUMBER"]] = {
            "k": k, "e": schoen(r["ISSUERNAME"]), "c": r["ISSUERCIK"].strip().lstrip("0"),
            "f": datum(r["FILING_DATE"]), "plan": r.get("AFF10B5ONE", "").strip() in ("1", "true", "True"),
        }
    eigner = {}
    for r in tabelle(z, "REPORTINGOWNER.tsv"):
        a = r["ACCESSION_NUMBER"]
        if a not in meldungen:
            continue
        neu = (rolle(r["RPTOWNER_RELATIONSHIP"], r["RPTOWNER_TITLE"]), schoen(r["RPTOWNERNAME"]), r["RPTOWNER_TITLE"].strip())
        alt = eigner.get(a)
        if alt is None or "SFAN".index(neu[0]) < "SFAN".index(alt[0]):
            eigner[a] = neu
    for r in tabelle(z, "NONDERIV_TRANS.tsv"):
        a = r["ACCESSION_NUMBER"]
        code = r["TRANS_CODE"].strip()
        if a not in meldungen or a not in eigner or code not in ("P", "S"):
            continue
        n = zahl(r["TRANS_SHARES"])
        p = zahl(r["TRANS_PRICEPERSHARE"]) or 0.0
        if not n or n <= 0:
            continue
        schluessel = (a, code == "P")
        g = aus.get(schluessel)
        if g is None:
            m = meldungen[a]
            r0, name, titel = eigner[a]
            g = aus[schluessel] = {"a": a, "k": m["k"], "e": m["e"], "c": m["c"], "p": name, "r": r0, "t": titel,
                                   "kauf": code == "P", "d": "", "f": m["f"], "n": 0.0, "nd": 0.0, "wert": 0.0, "nach": None,
                                   "plan": m["plan"] and code == "S"}
        # D direct, I indirect; holding afterwards and shares for the fraction only from direct rows
        direkt = r.get("DIRECT_INDIRECT_OWNERSHIP", "D").strip().upper() != "I"
        g["n"] += n
        if direkt:
            g["nd"] += n
        g["wert"] += n * p
        g["d"] = max(g["d"], datum(r["TRANS_DATE"]))
        nach = zahl(r["SHRS_OWND_FOLWNG_TRANS"])
        if nach is not None and direkt:
            g["nach"] = nach
    # Exercises of options (code M) with exercise price: counts as a documented cost price if the sale is on the same day
    # in the same report (field ap, weighted by shares). Without a price (grants) no entry.
    ausuebung = {}
    if "DERIV_TRANS.tsv" in z.namelist():
        for r in tabelle(z, "DERIV_TRANS.tsv"):
            a = r["ACCESSION_NUMBER"]
            if a not in meldungen or r["TRANS_CODE"].strip() != "M":
                continue
            n = zahl(r["TRANS_SHARES"])
            p = zahl(r.get("CONV_EXER_PRICE"))
            if not n or n <= 0 or not p or p <= 0:
                continue
            s = ausuebung.setdefault((a, datum(r["TRANS_DATE"])), [0.0, 0.0])
            s[0] += n
            s[1] += n * p
    for (a, tag), (n, summe) in ausuebung.items():
        g = aus.get((a, False))
        if g is not None and g["d"] == tag:
            g["ap"] = round(summe / n, 4)
    print(pfad.rsplit("\\", 1)[-1].rsplit("/", 1)[-1], "->", len(aus), "Geschaefte bisher", file=sys.stderr)




# ---------------------------------------------------------------- Supplement from the daily index files

UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Safari/537.36 research contact@example.org"
EDGAR = "https://www.sec.gov/Archives/"
MAX_JE_SEKUNDE = float(os.environ.get("SEC_MAX_JE_SEKUNDE", "2"))  # SEC upper limit: 10 per second, here 2, at most 5
XML_BLOCK = re.compile(r"<XML>\s*(.*?)\s*</XML>", re.S)


def _wert(el, pfad):
    """Text of an element, even if it is in a <value> child (Form 4 writes many fields this way)."""
    if el is None:
        return ""
    k = el.find(pfad)
    if k is None:
        return ""
    v = k.find("value")
    t = (v.text if v is not None else k.text) or ""
    return t.strip()


def _ja(s):
    return s.strip().lower() in ("1", "true")


def form4_geschaefte(xml, accession, eingang, aus):
    """Converts the XML file of a Form 4 report (ownershipDocument) into the same rows as lesen() does the datasets:
    per report and direction (P purchase, S sale, without derivatives) one row in aus[(accession, kauf)] with raw sums n, nd, wert."""
    try:
        wurzel = ET.fromstring(xml.encode("utf-8") if isinstance(xml, str) else xml)
    except ET.ParseError:
        return
    if wurzel.tag != "ownershipDocument" or _wert(wurzel, "documentType") not in ("4", ""):
        return
    emittent = wurzel.find("issuer")
    k = _wert(emittent, "issuerTradingSymbol").upper()
    if not k or k in ("NONE", "N/A", "NA") or " " in k or len(k) > 10:
        return
    name = schoen(_wert(emittent, "issuerName"))
    cik = _wert(emittent, "issuerCik").lstrip("0")
    plan = _ja(_wert(wurzel, "aff10b5One"))
    eigner = None
    for o in wurzel.findall("reportingOwner"):
        rel = o.find("reportingOwnerRelationship")
        beziehung = ",".join(n for n, f in (("Director", "isDirector"), ("Officer", "isOfficer")) if _ja(_wert(rel, f)))
        titel = _wert(rel, "officerTitle")
        neu = (rolle(beziehung, titel), schoen(_wert(o.find("reportingOwnerId"), "rptOwnerName")), titel)
        if eigner is None or "SFAN".index(neu[0]) < "SFAN".index(eigner[0]):
            eigner = neu
    if eigner is None:
        return
    for t in wurzel.findall("nonDerivativeTable/nonDerivativeTransaction"):
        code = _wert(t.find("transactionCoding"), "transactionCode")
        if code not in ("P", "S"):
            continue
        betrag = t.find("transactionAmounts")
        n = zahl(_wert(betrag, "transactionShares"))
        p = zahl(_wert(betrag, "transactionPricePerShare")) or 0.0
        if not n or n <= 0:
            continue
        schluessel = (accession, code == "P")
        g = aus.get(schluessel)
        if g is None:
            r0, person, titel = eigner
            g = aus[schluessel] = {"a": accession, "k": k, "e": name, "c": cik, "p": person, "r": r0, "t": titel,
                                   "kauf": code == "P", "d": "", "f": eingang, "n": 0.0, "nd": 0.0, "wert": 0.0, "nach": None,
                                   "plan": plan and code == "S"}
        eigentum = t.find("ownershipNature")
        direkt = _wert(eigentum, "directOrIndirectOwnership").upper() != "I"
        g["n"] += n
        if direkt:
            g["nd"] += n
        g["wert"] += n * p
        g["d"] = max(g["d"], _wert(t, "transactionDate")[:10])
        nach = zahl(_wert(t.find("postTransactionAmounts"), "sharesOwnedFollowingTransaction"))
        if nach is not None and direkt:
            g["nach"] = nach
    # Exercises (code M) with price, applies to the sale on the same day
    ausuebung = {}
    for t in wurzel.findall("derivativeTable/derivativeTransaction"):
        if _wert(t.find("transactionCoding"), "transactionCode") != "M":
            continue
        n = zahl(_wert(t.find("transactionAmounts"), "transactionShares"))
        p = zahl(_wert(t, "conversionOrExercisePrice"))
        if not n or n <= 0 or not p or p <= 0:
            continue
        s = ausuebung.setdefault(_wert(t, "transactionDate")[:10], [0.0, 0.0])
        s[0] += n
        s[1] += n * p
    for tag, (n, summe) in ausuebung.items():
        g = aus.get((accession, False))
        if g is not None and g["d"] == tag:
            g["ap"] = round(summe / n, 4)


class Abrufer:
    """Fetches from the SEC: at most MAX_JE_SEKUNDE per second, shared across all threads. 403 and 429 abort."""

    def __init__(self):
        import threading
        self.sperre = threading.Lock()
        self.naechster = 0.0
        self.anfragen = 0

    def holen(self, url, fehlt_403=False):
        """fehlt_403: for days without an index file (holidays) the SEC responds with 403 instead of 404; then the file counts as not present."""
        import gzip
        import time
        import urllib.error
        import urllib.request
        for versuch in range(4):
            with self.sperre:
                jetzt = time.monotonic()
                warte = self.naechster - jetzt
                self.naechster = max(jetzt, self.naechster) + 1.0 / MAX_JE_SEKUNDE
                self.anfragen += 1
            if warte > 0:
                time.sleep(warte)
            req = urllib.request.Request(url, headers={"User-Agent": UA, "Accept-Encoding": "gzip"})
            try:
                with urllib.request.urlopen(req, timeout=60) as r:
                    daten = r.read()
                    if r.headers.get("Content-Encoding") == "gzip":
                        daten = gzip.decompress(daten)
                    return daten
            except urllib.error.HTTPError as e:
                if e.code == 403 and fehlt_403:
                    return None
                if e.code in (403, 429):
                    print("ABBRUCH: HTTP %d bei %s" % (e.code, url), file=sys.stderr)
                    os._exit(3)
                if e.code == 404:
                    return None
                time.sleep(2 * (versuch + 1))
            except Exception:  # noqa: BLE001
                time.sleep(2 * (versuch + 1))
        raise RuntimeError("Abruf fehlgeschlagen: " + url)


def indexzeilen(text):
    """Form 4 filings (type exactly '4') from form.idx: {accession: file path}. The columns have fixed width, the path
    is at the end of the line and contains the accession."""
    aus = {}
    for z in text.splitlines():
        if not z.startswith("4 ") and not z.startswith("4\t"):
            continue
        m = re.search(r"(edgar/data/\d+/(\d{10}-\d{2}-\d{6})\.txt)\s*$", z)
        if m:
            aus.setdefault(m.group(2), m.group(1))
    return aus


def xml_aus_einreichung(daten):
    """The XML document from the complete filing (.txt); empty if there is none."""
    m = XML_BLOCK.search(daten.decode("utf-8", errors="replace"))
    if not m:
        return ""
    x = m.group(1)
    return x[x.index("<ownershipDocument"):] if "<ownershipDocument" in x else ""


def werktage(von, bis):
    t = von
    while t <= bis:
        if t.weekday() < 5:
            yield t
        t += dt.timedelta(days=1)


def _nter(jahr, monat, wochentag, n):
    t = dt.date(jahr, monat, 1)
    t += dt.timedelta(days=(wochentag - t.weekday()) % 7 + 7 * (n - 1))
    return t


def feiertag(tag):
    """Federal holiday on which the SEC accepts no filings (days falling on weekends move to Friday or Monday)."""
    j = tag.year
    letzter_mai = dt.date(j, 5, 31) - dt.timedelta(days=(dt.date(j, 5, 31).weekday()) % 7)
    festen = [dt.date(j, 1, 1), dt.date(j, 6, 19), dt.date(j, 7, 4), dt.date(j, 11, 11), dt.date(j, 12, 25), dt.date(j + 1, 1, 1)]
    beweglich = [_nter(j, 1, 0, 3), _nter(j, 2, 0, 3), letzter_mai, _nter(j, 9, 0, 1), _nter(j, 10, 0, 2), _nter(j, 11, 3, 4)]
    for f in festen:
        if f.weekday() == 5:
            f -= dt.timedelta(days=1)
        elif f.weekday() == 6:
            f += dt.timedelta(days=1)
        beweglich.append(f)
    return tag in beweglich


def nachtrag(aus, von, bis, ordner):
    """Supplements aus with all Form 4 reports of the filing days von..bis. Cache: ordner/idx and ordner/xml."""
    from concurrent.futures import ThreadPoolExecutor
    idx_dir = os.path.join(ordner, "idx")
    xml_dir = os.path.join(ordner, "xml")
    os.makedirs(idx_dir, exist_ok=True)
    os.makedirs(xml_dir, exist_ok=True)
    abruf = Abrufer()
    liste = []
    for tag in werktage(von, bis):
        name = "form.%s.idx" % tag.strftime("%Y%m%d")
        pfad = os.path.join(idx_dir, name)
        if not os.path.exists(pfad):
            url = "%sedgar/daily-index/%d/QTR%d/%s" % (EDGAR, tag.year, (tag.month - 1) // 3 + 1, name)
            daten = abruf.holen(url, fehlt_403=feiertag(tag))
            with open(pfad, "wb") as f:
                f.write(daten or b"")  # empty: day without index (holiday)
        with open(pfad, "rb") as f:
            text = f.read().decode("utf-8", errors="replace")
        for acc, rel in indexzeilen(text).items():
            liste.append((tag.isoformat(), acc, rel))
    print("Nachtrag: %d Form-4-Einreichungen im Index" % len(liste), file=sys.stderr)

    def laden(e):
        _, acc, rel = e
        pfad = os.path.join(xml_dir, acc + ".xml")
        if not os.path.exists(pfad):
            daten = abruf.holen(EDGAR + rel)
            x = xml_aus_einreichung(daten) if daten else ""
            with open(pfad, "w", encoding="utf-8", newline="\n") as f:
                f.write(x)
        with open(pfad, encoding="utf-8") as f:
            return f.read()

    fertig = 0
    with ThreadPoolExecutor(max_workers=16) as pool:
        for e, x in zip(liste, pool.map(laden, liste)):
            if x:
                form4_geschaefte(x, e[1], e[0], aus)
            fertig += 1
            if fertig % 2000 == 0:
                print("  %d/%d, Anfragen %d, Geschaefte %d" % (fertig, len(liste), abruf.anfragen, len(aus)), file=sys.stderr)
    print("Nachtrag fertig, Anfragen:", abruf.anfragen, file=sys.stderr)
    return len(liste), abruf.anfragen


def fertigstellen(aus, ab):
    liste = []
    for g in aus.values():
        if g["wert"] <= 0 or not g["d"] or g["d"] < ab:
            continue
        if "preis" not in g:  # Entries from --basis keep their price (computed from the unrounded value)
            g["preis"] = round(g["wert"] / g["n"], 4)
        g["wert"] = round(g["wert"], 2)
        g["n"] = round(g["n"], 4)
        g["nd"] = round(g["nd"], 4)
        if g["nd"] == g["n"]:
            g.pop("nd")
        for feld in ("t", "c", "f"):
            if not g[feld]:
                g.pop(feld)
        if g["nach"] is None:
            g.pop("nach")
        if not g["plan"]:
            g.pop("plan")
        if g["r"] == "N":
            g.pop("r")
        liste.append(g)
    liste.sort(key=lambda g: (g["d"], g.get("f", ""), g["a"]), reverse=True)
    return liste


def aus_basis(pfad, aus):
    """Load the previous state (finished working file) as the foundation, in the raw form of lesen()."""
    with open(pfad, encoding="utf-8") as f:
        for g in json.load(f)["geschaefte"]:
            z = dict(g)
            z.setdefault("t", "")
            z.setdefault("c", "")
            z.setdefault("f", "")
            z.setdefault("nach", None)
            z["plan"] = bool(z.get("plan"))
            z.setdefault("r", "N")
            z.setdefault("nd", z["n"])
            z["wert"] = float(z["wert"])
            aus[(z["a"], z["kauf"])] = z


def main():
    args = sys.argv[1:]
    ziel = args.pop(0)
    if "src/main/assets" in os.path.abspath(ziel).replace("\\", "/"):
        sys.exit("Ziel liegt in den Assets: Die Datei ist eine Arbeitsdatei und gehoert nicht in die App.")
    opt = {}
    for name in ("--basis", "--nachtrag", "--bis", "--von"):
        if name in args:
            i = args.index(name)
            opt[name] = args[i + 1]
            del args[i:i + 2]
    aus = {}
    if "--basis" in opt:
        aus_basis(opt["--basis"], aus)
    for pfad in args:
        lesen(pfad, aus)
    # Only transactions from the first quarter of the datasets on (some reports carry a date from earlier years)
    ab = min((g["f"] for g in aus.values() if g["f"]), default="")[:8] + "01"
    stand_tag = ""
    if "--nachtrag" in opt:
        letzter = max((g["f"] for g in aus.values() if g["f"]), default="")
        von = dt.date.fromisoformat(opt["--von"]) if "--von" in opt else dt.date.fromisoformat(letzter)
        bis = dt.date.fromisoformat(opt["--bis"]) if "--bis" in opt else dt.date.today() - dt.timedelta(days=1)
        nachtrag(aus, von, bis, opt["--nachtrag"])
        stand_tag = bis.isoformat()
    liste = fertigstellen(aus, ab)
    stand = max((g.get("f", "") for g in liste), default="") or dt.date.today().isoformat()
    if stand_tag and stand_tag > stand:
        stand = stand_tag
    with open(ziel, "w", encoding="utf-8", newline="\n") as f:
        json.dump({"stand": stand, "quelle": "U.S. Securities and Exchange Commission (EDGAR, Form 4)", "geschaefte": liste},
                  f, ensure_ascii=False, separators=(",", ":"))
    kaeufe = sum(1 for g in liste if g["kauf"])
    print("fertig:", len(liste), "Geschaefte,", kaeufe, "Kaeufe,", len(liste) - kaeufe, "Verkaeufe, Stand", stand, file=sys.stderr)


if __name__ == "__main__":
    main()
