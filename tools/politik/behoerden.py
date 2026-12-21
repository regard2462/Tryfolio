#!/usr/bin/env python3
# Builds tools/politik/behoerden.json: agencies per country from open member lists of international associations, without Wikidata.
# bauen.py includes the file in politik.json (also with --ohne-wikidata).
#
# Sources (one list each, 3 seconds pause for single pages, everything in the cache --roh):
#   zb  central banks         BIS, members (bis.org/about/organisation/members) and NGFS, members (ngfs.net)
#   wa  securities supervision IOSCO, Ordinary Members (iosco.org); financial supervisors with a broad mandate are listed as fa
#   fa  financial supervision IOSCO, see above
#   bo  exchanges             ISO 10383 MIC list (iso20022.org), active operators with exchange character
#   sa  statistics offices    UN Statistics Division, National Statistical Offices (unstats.un.org/home/nso_sites)
#   st  tax authorities       IOTA (iota-tax.org, Europe) and CIAT (ciat.org, Americas and others)
# Not retrievable (HTTP 403): ICN (competition) and INTOSAI (courts of audit). Finance ministries: no open list
# with websites found. On 403, 429 or a challenge page the fetch of the source aborts, without retry.
#
#   python tools/politik/behoerden.py --roh ORDNER   fetch (or read from ORDNER), write the file
#   python tools/politik/behoerden.py --selbsttest   check the evaluation on small examples, no fetch
#
# Assignment to ISO alpha-3 only via the country name of the map (laender.json) with table ALIAS; ambiguous ones (provinces,
# constituent states, unions of states) are left out. The sources do not provide head and independence, these stay empty.

import argparse
import csv
import datetime
import html
import io
import json
import os
import re
import sys
import time
import unicodedata
import urllib.error
import urllib.request

UA = os.environ.get(
    "POLITIK_UA",
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Safari/537.36",
)
PAUSE = 3
QUELLEN = {
    "bis": ("BIS", "https://www.bis.org/about/organisation/members", "Zentralbanken"),
    "ngfs": ("NGFS", "https://www.ngfs.net/en/about-us/membership", "Zentralbanken und Aufsichten"),
    "iosco": ("IOSCO", "https://www.iosco.org/about/?subsection=membership&memid=1", "Aufsichten"),
    "mic": ("ISO 10383", "https://www.iso20022.org/market-identifier-codes", "Börsen"),
    "unsd": ("UN Statistics Division", "https://unstats.un.org/home/nso_sites/", "Statistikämter"),
    "iota": ("IOTA", "https://www.iota-tax.org/about-us/member-countries", "Steuerbehörden"),
    "ciat": ("CIAT", "https://www.ciat.org/quienes-somos/?lang=en", "Steuerbehörden"),
}
MAX_BOERSEN = 5


class Gesperrt(Exception):
    pass


# ------------------------------------------------------------ Fetch with cache

class Holer:
    def __init__(self, ordner):
        self.ordner = ordner
        self.zahl = 0

    def text(self, url, name, pause=PAUSE):
        pfad = os.path.join(self.ordner, name) if self.ordner else None
        if pfad and os.path.exists(pfad):
            with open(pfad, "rb") as f:
                return f.read().decode("utf-8", "replace")
        anfrage = urllib.request.Request(url, headers={"User-Agent": UA})
        roh = None
        for versuch in range(4):
            try:
                with urllib.request.urlopen(anfrage, timeout=120) as r:
                    roh = r.read()
                break
            except urllib.error.HTTPError as e:
                if e.code in (403, 429):
                    raise Gesperrt("%s: HTTP %d, Quelle ausgelassen" % (name, e.code))
                raise
            except urllib.error.URLError:
                # Name resolution or connection (no HTTP status): wait briefly and retry
                if versuch == 3:
                    raise
                time.sleep(8)
        text = roh.decode("utf-8", "replace")
        if re.search(r"captcha|cf-challenge|just a moment|attention required", text[:4000], re.I):
            raise Gesperrt("%s: Pruefseite, Quelle ausgelassen" % name)
        self.zahl += 1
        if pfad:
            os.makedirs(os.path.dirname(pfad), exist_ok=True)
            with open(pfad, "wb") as f:
                f.write(roh)
        time.sleep(pause)
        return text


# ------------------------------------------------------------ Countries

def norm(s):
    s = unicodedata.normalize("NFKD", html.unescape(s or "")).encode("ascii", "ignore").decode().lower()
    s = s.replace("&", " and ")
    s = re.sub(r"\(.*?\)", " ", s)
    s = re.sub(r"[^a-z ]", " ", s)
    s = re.sub(r"\bst\b", "saint", s)
    s = re.sub(r"\bthe\b", " ", s)
    return " ".join(s.split())


# Names of the sources that deviate from those of the map (normalized)
ALIAS = {
    "korea": "KOR", "republic of korea": "KOR", "korea republic": "KOR", "south korea": "KOR", "korea rep": "KOR",
    "korea democratic people s republic of": "PRK", "democratic people s republic of korea": "PRK",
    "czechia": "CZE", "slovak republic": "SVK", "kyrgyz republic": "KGZ", "turkiye": "TUR", "chinese taipei": "TWN",
    "china": "CHN", "people s republic of china": "CHN", "russian federation": "RUS", "viet nam": "VNM", "cabo verde": "CPV",
    "cote d ivoire": "CIV", "timor leste": "TLS", "brunei darussalam": "BRN", "lao pdr": "LAO",
    "lao people s democratic republic": "LAO", "syrian arab republic": "SYR", "iran islamic republic of": "IRN",
    "islamic republic of iran": "IRN", "tanzania united republic of": "TZA", "united republic of tanzania": "TZA",
    "moldova republic of": "MDA", "republic of moldova": "MDA", "macedonia": "MKD", "swaziland": "SWZ",
    "myanmar burma": "MMR", "burma": "MMR", "west bank and gaza": "PSE", "palestine state of": "PSE",
    "state of palestine": "PSE", "palestinian territories": "PSE", "hong kong sar": "HKG", "hong kong china": "HKG",
    "macao": "MAC", "macao sar": "MAC", "macau sar": "MAC", "democratic republic of congo": "COD",
    "democratic republic of the congo": "COD", "congo democratic republic of": "COD", "congo dem rep": "COD", "dr congo": "COD",
    "republic of congo": "COG", "congo republic of": "COG", "congo rep": "COG", "micronesia": "FSM", "united kingdom": "GBR",
    "uk": "GBR", "england": "GBR", "usa": "USA", "united states": "USA", "us": "USA", "bolivia plurinational state of": "BOL",
    "venezuela bolivarian republic of": "VEN", "bahamas": "BHS", "gambia": "GMB", "sao tome and principe": "STP",
    "saint kitts and nevis": "KNA", "saint vincent and the grenadines": "VCT", "east timor": "TLS", "swiss": "CHE",
    "holland": "NLD", "netherlands": "NLD", "vatican": "VAT", "holy see": "VAT", "republic of north macedonia": "MKD", "republic of uzbekistan": "UZB", "kosovo": "KOS", "eswatini": "SWZ",
}
# Parts after the comma that only name the form of government
KOMMA_ZUSATZ = re.compile(
    r"^(republic of|kingdom of|principality of|sultanate of|state of|federation of|islamic republic of|"
    r"plurinational state of|bolivarian republic of|the)$"
)
NICHT_LAND = re.compile(r"federation of bosnia|bosnia and herzegovina federation|srpska|central africa|west african|east african|caribbean|alberta|ontario|quebec|"
                        r"british columbia|abu dhabi|dubai|difc|saskatchewan|manitoba|nova scotia|new brunswick")


class Karte:
    def __init__(self, laender):
        # laender: list (a2, a3, name_de, name_en)
        self.a3 = {}
        self.a2 = {}
        mehrdeutig = set()
        for a2, a3, de, en in laender:
            for n in (de, en):
                k = norm(n)
                if k and self.a3.setdefault(k, a3) != a3:
                    mehrdeutig.add(k)
            self.a2.setdefault(a2.lower(), a3)
        for k in mehrdeutig:
            del self.a3[k]
        for k, a3 in ALIAS.items():
            self.a3[k] = a3
        self.a2["uk"] = "GBR"
        self.a2.pop("eu", None)
        # .gov belongs to the US government (federalreserve.gov, sec.gov)
        self.a2["gov"] = "USA"
        self.woerter = sorted(self.a3, key=lambda k: -len(k))

    def land(self, name):
        # Name of a country as a member list writes it; None for ambiguous ones
        if NICHT_LAND.search(norm(name)):
            return None
        k = norm(name)
        if k in self.a3:
            return self.a3[k]
        if "," in name:
            vorn, _, hinten = name.partition(",")
            vk, hk = norm(vorn), norm(hinten)
            if vk == "congo":
                return "COD" if "democratic" in hk else ("COG" if "republic" in hk else None)
            if vk == "korea" and "democratic" in hk:
                return "PRK"
            if KOMMA_ZUSATZ.match(hk) or hk in ("republic of", "islamic republic of") or vk in self.a3 and len(hk.split()) <= 4:
                return self.a3.get(vk)
        return None

    def im_text(self, text):
        # Country name within an agency name ("Central Bank of Brazil"); longest name first, one match
        k = " " + norm(text) + " "
        funde = set()
        for w in self.woerter:
            if len(w) >= 4 and (" " + w + " ") in k:
                funde.add(self.a3[w])
                k = k.replace(" " + w + " ", " ")
        return funde.pop() if len(funde) == 1 else None

    def tld(self, url):
        m = re.match(r"https?://([^/]+)", url or "")
        if not m:
            return None
        teile = m.group(1).lower().split(".")
        return self.a2.get(teile[-1]) if len(teile) >= 2 else None


# ------------------------------------------------------------ Helpers

def sauber(s):
    s = re.sub(r"<[^>]+>", " ", s or "")
    s = html.unescape(s).replace("\xa0", " ")
    return re.sub(r"\s+", " ", s).strip(" ,;-–")


def adresse(u):
    # https with host; missing or http scheme becomes https, hosts lowercase
    u = html.unescape((u or "").strip())
    if not u:
        return None
    u = re.sub(r"^http://", "https://", u, flags=re.I)
    if not re.match(r"^https://", u, re.I):
        u = "https://" + u
    m = re.match(r"^https://([^/\s?#]+)(.*)$", u, re.I)
    if not m or "." not in m.group(1) or " " in u:
        return None
    pfad = m.group(2)
    # Endings such as /index.html or a stray slash after .html remain, nothing is guessed
    if re.search(r"\.[a-z]{3,5}/$", pfad, re.I):
        pfad = pfad[:-1]
    # Typos of the sources: ".htmlp" instead of ".html"
    pfad = re.sub(r"\.htmlp$", ".html", pfad)
    return "https://" + m.group(1).lower() + pfad


def eintrag(art, name, url=None, landessprache=None, kuerzel=None):
    name = sauber(name)
    if not name:
        return None
    b = {"k": art, "n": name}
    lang = sauber(landessprache) if landessprache else ""
    if lang and norm(lang) != norm(name):
        b["x"] = lang
    if kuerzel:
        b["c"] = kuerzel
    u = adresse(url)
    if u:
        b["u"] = u
    return b


def klammer_englisch(name):
    # "Comision para el Mercado Financiero (Financial Market Commission)" -> (English, local language); otherwise (name, None)
    m = re.match(r"^(.*?)\s*\(([^()]{8,})\)\s*$", name)
    if m and " " in m.group(2) and not re.match(r"^[A-Z0-9 &.-]{2,12}$", m.group(2)):
        return m.group(2).strip(), m.group(1).strip()
    return name, None


# ------------------------------------------------------------ Central banks (BIS, NGFS)

BANK = re.compile(r"bank|banco|banque|banca|monetary|reserve|nationalbank|riksbank|bundesbank|banka|banki", re.I)
UEBERSTAATLICH = re.compile(r"european central|west african|central african|eastern caribbean|bank for international|union|eurosystem", re.I)


def zb_zeile(karte, name, url):
    # Country from name and domain; if they contradict each other, the entry is dropped
    if UEBERSTAATLICH.search(name) or not BANK.search(name):
        return None
    n = klammer_englisch(sauber(name))
    a = karte.im_text(n[0]) or (karte.im_text(n[1]) if n[1] else None)
    t = karte.tld(url)
    if a and t and a != t:
        return None
    a = a or t
    if not a:
        return None
    return a, eintrag("zb", n[0], url, n[1])


def bis_lesen(karte, text):
    aus = []
    # Member list: external links with the name of the central bank
    i = text.find("Algeria")
    for m in re.finditer(r'<a [^>]*href="(https?://[^"]+)"[^>]*>([^<]{4,90})</a>', text[max(i, 0):]):
        z = zb_zeile(karte, m.group(2), m.group(1))
        if z:
            aus.append(z)
    return aus


def ngfs_lesen(karte, text):
    aus = []
    for m in re.finditer(r'<li data-list-item-id="[^"]*"><a href="(https?://[^"]+)">([^<]{4,120})</a>', text):
        z = zb_zeile(karte, m.group(2), m.group(1))
        if z:
            aus.append(z)
    return aus


# ------------------------------------------------------------ Supervision (IOSCO)

WERTPAPIER = re.compile(
    r"securit|exchange commission|capital market|valore|valori|bourse|titres|borsa|b[oö]rse|financial markets|"
    r"march[eé]s? financier|mercado de capitais|stock|securities", re.I)
KEIN_AUFSICHT = re.compile(r"ministry|ministerium|commodity futures|agriculture|trade and industry", re.I)
# Codes of known supervisors and central banks (key: country, type)
KUERZEL = {
    ("DEU", "fa"): "BaFin", ("USA", "wa"): "SEC", ("FRA", "wa"): "AMF", ("GBR", "fa"): "FCA", ("CHE", "fa"): "FINMA",
    ("JPN", "fa"): "FSA", ("CHN", "wa"): "CSRC", ("IND", "wa"): "SEBI", ("BRA", "wa"): "CVM", ("ZAF", "fa"): "FSCA",
    ("SAU", "wa"): "CMA", ("IRN", "wa"): "SEO", ("ITA", "wa"): "Consob", ("ESP", "wa"): "CNMV", ("NLD", "wa"): "AFM",
    ("AUS", "wa"): "ASIC", ("AUT", "fa"): "FMA", ("BEL", "fa"): "FSMA", ("DNK", "fa"): "Finanstilsynet", ("SWE", "fa"): "FI",
    ("NOR", "fa"): "Finanstilsynet", ("FIN", "fa"): "FIN-FSA", ("LUX", "fa"): "CSSF", ("PRT", "wa"): "CMVM",
    ("GRC", "wa"): "HCMC", ("POL", "fa"): "KNF", ("KOR", "fa"): "FSC", ("SGP", "fa"): "MAS", ("HKG", "wa"): "SFC",
    ("TWN", "fa"): "FSC", ("TUR", "wa"): "CMB", ("MEX", "fa"): "CNBV", ("ARG", "wa"): "CNV", ("CHL", "fa"): "CMF",
    ("COL", "fa"): "SFC", ("PER", "wa"): "SMV", ("RUS", "fa"): "Bank of Russia", ("UKR", "wa"): "NSSMC",
    ("ISR", "wa"): "ISA", ("EGY", "fa"): "FRA", ("NGA", "wa"): "SEC", ("KEN", "wa"): "CMA", ("MYS", "wa"): "SC",
    ("THA", "wa"): "SEC", ("IDN", "fa"): "OJK", ("PHL", "wa"): "SEC", ("PAK", "wa"): "SECP", ("BGD", "wa"): "BSEC",
    ("LKA", "wa"): "SEC", ("NZL", "wa"): "FMA", ("IRL", "fa"): "CBI", ("MLT", "fa"): "MFSA", ("CYP", "wa"): "CySEC",
    ("HRV", "fa"): "HANFA", ("ROU", "fa"): "ASF", ("BGR", "fa"): "FSC", ("EST", "fa"): "FI", ("LVA", "fa"): "Latvijas Banka",
    ("LTU", "fa"): "Bank of Lithuania", ("HUN", "fa"): "MNB", ("CZE", "fa"): "CNB", ("SVK", "fa"): "NBS", ("MAR", "wa"): "AMMC",
    ("TUN", "wa"): "CMF", ("QAT", "wa"): "QFMA", ("KWT", "wa"): "CMA", ("OMN", "fa"): "FSA", ("JOR", "wa"): "JSC",
    ("KAZ", "fa"): "ARDFM", ("URY", "fa"): "BCU", ("ISL", "fa"): "CBI",
}


def iosco_art(name):
    return "wa" if WERTPAPIER.search(name) else "fa"


def iosco_lesen(karte, seiten):
    # seiten: texts of the list pages; one entry per country and type (the first with a website, securities supervision before the rest)
    gesehen = set()
    aus = []
    for text in seiten:
        for blk in text.split('<li class="list-group-item')[1:]:
            c = re.search(r'<h2 class="fw-bold">(.*?)</h2>', blk, re.S)
            o = re.search(r"<h3>(.*?)(?:<strong|</h3>)", blk, re.S)
            if not c or not o:
                continue
            land, org = sauber(c.group(1)), sauber(o.group(1))
            u = re.search(r"Internet:</strong>\s*<a href=\"([^\"]*)\"", blk)
            if (land, org) in gesehen:
                continue
            gesehen.add((land, org))
            a3 = karte.land(land)
            if not a3 or KEIN_AUFSICHT.search(org):
                continue
            n, lang = klammer_englisch(org)
            art = iosco_art(org)
            b = eintrag(art, n, u.group(1) if u else None, lang, KUERZEL.get((a3, art)))
            if b:
                aus.append((a3, b))
    return aus


# ------------------------------------------------------------ Exchanges (ISO 10383)

BOERSE = re.compile(r"exchange|boerse|b[oö]rse|bourse|bolsa|borsa|bursa|stock market|securities market|nasdaq|\bb3\b|bvmf|euronext|xetra", re.I)
KEINE_BOERSE = re.compile(
    r"crypto|digital asset|coin|\becn\b|\bats\b|dark|\botc\b|broker|forex|\bfx\b|\bmtf\b|\botf\b|systematic|trading llc|report|"
    r"matching|clearing|depositor|derivativ|futures|commodit|energy|carbon|gold|metal|freight|insurance|bond market|"
    r"agricultur|mercantile|options|grain|cotton|power|emission|electricity|token|nft|private|venture|sme market|growth market|"
    r"steel|cereal|baltic|bond|gmex|financial exchange|international securities exchange|mercadorias|treasury|money market|\bgas\b|property|social|green|impact|digital|\bosl\b", re.I)
# Leading exchanges first (ranking, not a selection criterion): operator MICs of the most important trading venues
FLAGGSCHIFF = (
    "XNYS XNAS XLON XFRA XETR XPAR XAMS XBRU XLIS XMIL XMAD XSWX XJPX XSHG XSHE XHKG XNSE XBOM BVMF XJSE XTAE XSAU XTSE XASX "
    "XKRX XSES XTAI XIST XMOS XWAR XWBO XSTO XCSE XHEL XOSL XDUB XATH XPRA XBUD XBSE XSGO XBOG XMEX XBUE XLIM XCAI XNZE XKLS "
    "XIDX XBKK XPHS XKAR XDHA XCOL XTEH XDFM XADS XDSM XMUS XICE XLUX XRIS XTAL XLIT XLJU XZAG XBEL XSOF XBRA XNGM XTSX"
).split()
STARK = re.compile(r"stock|boerse|b[oö]rse|bourse|bolsa|borsa|bursa|nasdaq|securities exchange|equities exchange|national equities", re.I)
GROSSBUCHSTABEN = {"AS", "AB", "HF", "OY", "ASA", "TSX", "SPA", "GMBH", "NYSE", "NASDAQ", "BSE", "NSE", "SIX", "JSE", "TSE", "SSE", "LSE", "B3", "SA", "AG", "LLC", "SE", "NV", "BV", "OMX",
                   "PJSC", "OJSC", "JSC", "USA", "UK", "US", "MCX", "SZSE", "HKEX", "KRX", "TWSE", "TASE", "BME", "DFM", "ADX", "QSE",
                   "MSM", "BVB", "PSE", "IDX", "SGX", "ASX", "NZX", "NGX", "EGX", "BRVM", "ZSE", "LUSE", "DSE", "RSE", "USE", "NSX",
                   "BVC", "BVL", "BCS", "BVRD", "CSE", "KASE", "UZSE", "MSE", "BSX", "JMD", "II", "III", "IV", "ICE", "CME", "CBOE",
                   "MIAX", "MEMX", "IEX", "LTSE", "TXSE", "TMX", "XTSX", "SIX", "PFTS", "WSE", "ATHEX", "OTC", "LLP"}
KLEIN = {"of", "the", "and", "de", "du", "des", "la", "le", "di", "del", "da", "do", "dos", "y", "e", "der", "und", "for"}
UMLAUT = {"BOERSE": "Börse", "BOERSEN": "Börsen", "BOURSE": "Bourse", "BOLSA": "Bolsa", "BORSA": "Borsa"}


def schoen(name, kuerzel):
    teile = []
    name = re.sub(r"^(\w+) - \1\b", r"\1", name.strip(), flags=re.I)
    for i, w in enumerate(re.split(r"(\s+|-)", name)):
        if not w or w.isspace() or w == "-":
            teile.append(w)
            continue
        kern = re.sub(r"[^A-Z0-9]", "", w)
        if w in UMLAUT:
            teile.append(UMLAUT[w])
        elif kern in GROSSBUCHSTABEN or (kuerzel and kern == kuerzel.upper() and len(kern) <= 4):
            teile.append(w)
        elif w.lower() in KLEIN and i > 0:
            teile.append(w.lower())
        elif w in ("LTD", "LTD."):
            teile.append("Ltd")
        elif w in ("INC", "INC."):
            teile.append("Inc")
        elif w in ("PLC",):
            teile.append("Plc")
        else:
            # first letter uppercase, also after a parenthesis
            teile.append(re.sub(r"[a-z]", lambda m: m.group(0).upper(), w.lower(), count=1))
    s = "".join(teile)
    s = re.sub(r"boerse", "börse", s, flags=re.I).replace("Duesseldorf", "Düsseldorf").replace("Zurcher", "Zürcher")
    return re.sub(r"\s+", " ", s).strip(" ,.-")


def mic_lesen(karte, text):
    zeilen = list(csv.DictReader(io.StringIO(text.lstrip("﻿"))))
    seg = {}
    for r in zeilen:
        if r["STATUS"] == "ACTIVE":
            seg[r["OPERATING MIC"]] = seg.get(r["OPERATING MIC"], 0) + 1
    je = {}
    for r in zeilen:
        if r["OPRT/SGMT"] != "OPRT" or r["STATUS"] != "ACTIVE" or r["MARKET CATEGORY CODE"] not in ("RMKT", "NSPD"):
            continue
        beschr = " ".join(r["MARKET NAME-INSTITUTION DESCRIPTION"].split())
        # Leading exchanges count without further check of the name; all others only with a clear exchange word
        if r["OPERATING MIC"] not in FLAGGSCHIFF and (not STARK.search(beschr) or KEINE_BOERSE.search(beschr)):
            continue
        a2 = r["ISO COUNTRY CODE (ISO 3166)"].strip().lower()
        a3 = karte.a2.get(a2)
        if not a3:
            continue
        web = r["WEBSITE"].strip()
        host = re.sub(r"^https?://", "", web, flags=re.I).split("/")[0].split("?")[0]
        if not host or "." not in host:
            continue
        # Key: country of the exchange; the country of the map (a2 of the map) is here the same as the ISO code
        kurz = r["ACRONYM"].strip()
        b = eintrag("bo", schoen(re.sub(" - ALL MARKETS$", "", beschr), kurz), "https://" + host.lower() + "/", None, kurz[:12] if kurz else None)
        if b:
            mic = r["OPERATING MIC"]
            rang = FLAGGSCHIFF.index(mic) if mic in FLAGGSCHIFF else 1000
            je.setdefault(a3, []).append((rang, -seg.get(mic, 0), b["n"], b))
    aus = []
    for a3, liste in je.items():
        liste.sort(key=lambda x: x[:3])
        gesehen = set()
        n = 0
        for *_, b in liste:
            # same website and same name only once
            if (b["n"].lower(), b.get("u")) in gesehen:
                continue
            gesehen.add((b["n"].lower(), b.get("u")))
            aus.append((a3, b))
            n += 1
            if n >= MAX_BOERSEN:
                break
    return aus


# ------------------------------------------------------------ Statistics offices (UNSD)

def unsd_lesen(karte, text):
    aus = []
    text = re.sub(r"<!--.*?-->", "", text, flags=re.S)
    for m in re.finditer(r'<li class="leaf"><strong>(.*?)</strong>.*?<a [^>]*href="([^"]+)"[^>]*>(.*?)</a>', text, re.S):
        a3 = karte.land(sauber(m.group(1)))
        if not a3:
            continue
        n, lang = klammer_englisch(sauber(m.group(3)).replace("Statistcs", "Statistics"))
        b = eintrag("sa", n, m.group(2), lang)
        if b:
            aus.append((a3, b))
    return aus


# ------------------------------------------------------------ Tax authorities (IOTA, CIAT)

def iota_laender(text):
    return sorted(set(re.findall(r'href="/about-us/member-countries/([a-z0-9-]+)"', text)))


def iota_lesen(karte, text):
    h1 = re.search(r'<h1 class="full-page-title">.*?<span[^>]*>(.*?)</span>', text, re.S)
    en = re.search(r'<h2 class="country-title"><span[^>]*>(.*?)</span>', text, re.S)
    nat = re.search(r'<h3 class="country-title"><span[^>]*>(.*?)</span>', text, re.S)
    u = re.search(r'<a class="btn[^"]*"\s+href="([^"]+)"[^>]*>\s*Official website', text)
    if not (h1 and en):
        return None
    a3 = karte.land(sauber(h1.group(1)))
    if not a3:
        return None
    b = eintrag("st", sauber(en.group(1)), u.group(1) if u else None, sauber(nat.group(1)) if nat else None)
    return (a3, b) if b else None


def ciat_laender(text):
    i = text.find("Member Countries")
    return sorted(set(re.findall(r'<a href="/([a-z0-9-]+)/\?lang=en"><i class="sprite', text[i:] if i >= 0 else text)))


CIAT_FREMD = re.compile(r"ciat|twitter|facebook|gmpg|fonts\.|linkedin|youtube|instagram|wpml|^https?://\d")


def ciat_lesen(karte, text):
    # Head of the page: "Land - Behoerde" or only "Behoerde", below it "Land is a CIAT's member since ..."
    t = re.sub(r"<script.*?</script>|<style.*?</style>", "", text, flags=re.S)
    zeilen = [sauber(z) for z in re.sub(r"<[^>]+>", "\n", t).split("\n")]
    zeilen = [z for z in zeilen if z]
    idx = next((k for k, z in enumerate(zeilen) if re.match(r"^.{3,50} is a CIAT\S* member since", z)), None)
    if idx is None or idx == 0:
        return None
    land = re.match(r"^(.{3,50}) is a CIAT", zeilen[idx]).group(1)
    a3 = karte.land(land)
    org = zeilen[idx - 1]
    if " - " in org and karte.land(org.split(" - ")[0]):
        org = org.split(" - ", 1)[1]
    if not a3 or len(org) < 4:
        return None
    i = t.find("Links of Interest")
    anker = [(h, sauber(a)) for h, a in re.findall(r'<a href="(https?://[^"]+)"[^>]*>(.*?)</a>', t[i:] if i >= 0 else "", re.S)
             if not CIAT_FREMD.search(h)]
    url = next((h for h, a in anker if norm(a) == norm(org)), None)
    if url is None and len({h for h, _ in anker}) == 1:
        url = anker[0][0]
    # A ministry is not a tax authority; an address from another country (mother country) or with a download page does not count
    if re.match(r"^ministry", org, re.I):
        return None
    t3 = karte.tld(url)
    if url and ((t3 and t3 != a3) or re.search(r"download|\?|,$", url, re.I)):
        url = None
    b = eintrag("st", org, url)
    return (a3, b) if b else None


# ------------------------------------------------------------ Assembly

# Ranking of the sources per type: for a body the first source that knows it wins
RANG = {"zb": ["bis", "ngfs"], "wa": ["iosco"], "fa": ["iosco"], "bo": ["mic"], "sa": ["unsd"], "st": ["iota", "ciat"]}
KATEGORIEN = ("zb", "fm", "wm", "fa", "wa", "bo", "wb", "st", "sa", "rh")


def gleicher_host(h, hosts):
    return bool(h) and any(h == k or h.endswith("." + k) or k.endswith("." + h) for k in hosts)


def host(u):
    m = re.match(r"^https://(?:www\.)?([^/]+)", u or "")
    return m.group(1) if m else None


# Errors of the sources corrected by hand (spot check against own knowledge). Key: (country, type)
KORREKTUR = {
    ("GBR", "st"): {"u": "https://www.gov.uk/government/organisations/hm-revenue-customs"},
    ("JPN", "sa"): {"n": "Statistics Bureau of Japan", "u": "https://www.stat.go.jp/english/"},
    ("USA", "sa"): {"n": "U.S. Census Bureau", "u": "https://www.census.gov/"},
    ("USA", "zb"): {"n": "Federal Reserve", "c": "Fed"},
    ("UZB", "fa"): {"k": "wa"},
    ("CPV", "wa"): {"n": "Auditoria Geral do Mercado de Valores Mobiliários"},
}


def zusammen(je_quelle):
    # je_quelle: {quelle: [(a3, eintrag)]} -> {a3: [eintrag]}; one agency per country and type, exchanges up to MAX_BOERSEN
    aus = {}
    for art, quellen in RANG.items():
        for a3 in sorted({a for q in quellen for a, b in je_quelle.get(q, []) if b["k"] == art}):
            for q in quellen:
                liste = [b for a, b in je_quelle.get(q, []) if a == a3 and b["k"] == art]
                if liste:
                    # Uniform: with website first, otherwise order of the source
                    liste.sort(key=lambda b: "u" not in b)
                    aus.setdefault(a3, []).extend(liste if art == "bo" else liste[:1])
                    break
    for (a3, art), fix in KORREKTUR.items():
        for b in aus.get(a3, []):
            if b["k"] == art:
                b.update(fix)
                if b["k"] == art and "n" in fix:
                    b.pop("x", None)
    for a3 in aus:
        # The same body as central bank and as supervisor (same website) only as central bank
        zb_host = {host(b.get("u")) for b in aus[a3] if b["k"] == "zb" and b.get("u")}
        aus[a3] = [b for b in aus[a3] if b["k"] not in ("fa", "wa") or not gleicher_host(host(b.get("u")), zb_host)]
        aus[a3].sort(key=lambda b: KATEGORIEN.index(b["k"]))
        gesehen = set()
        neu = []
        for b in aus[a3]:
            k = (b["k"], norm(b["n"]))
            if k not in gesehen:
                gesehen.add(k)
                neu.append(b)
        aus[a3] = neu
    return aus


def repo():
    return os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))


def karte_laden():
    with open(os.path.join(repo(), "app", "src", "main", "assets", "globus", "laender.json"), "r", encoding="utf-8") as f:
        d = json.load(f)
    return Karte([(c[0], c[1], c[2], c[3]) for c in d["c"]])


def abrufen(holer, karte, log):
    je = {}

    def versuch(schluessel, f):
        try:
            je[schluessel] = f()
            log("%s: %d Eintraege" % (schluessel, len(je[schluessel])))
        except Gesperrt as e:
            log("GESPERRT %s" % e)

    versuch("bis", lambda: bis_lesen(karte, holer.text(QUELLEN["bis"][1], "bis.html")))
    versuch("ngfs", lambda: ngfs_lesen(karte, holer.text(QUELLEN["ngfs"][1], "ngfs.html")))

    def iosco():
        seiten = []
        n_alt = -1
        for p in range(1, 12):
            url = QUELLEN["iosco"][1] if p == 1 else (
                "https://www.iosco.org/about/?orgID=0&subsection=membership&LISTTODISPLAY=membership&memid=1&subSection1=main&page=%d" % p)
            t = holer.text(url, "iosco-p%d.html" % p)
            n = t.count('<h2 class="fw-bold">')
            seiten.append(t)
            # The page after the last one repeats the first: then stop
            if n < 20 or (p > 1 and t.split('<h2 class="fw-bold">')[1][:80] == seiten[0].split('<h2 class="fw-bold">')[1][:80]):
                break
        return iosco_lesen(karte, seiten[:-1] if len(seiten) > 1 and seiten[-1].split('<h2 class="fw-bold">')[1][:80] == seiten[0].split('<h2 class="fw-bold">')[1][:80] else seiten)
    versuch("iosco", iosco)
    versuch("mic", lambda: mic_lesen(karte, holer.text("https://www.iso20022.org/sites/default/files/ISO10383_MIC/ISO10383_MIC.csv", "mic.csv")))
    versuch("unsd", lambda: unsd_lesen(karte, holer.text(QUELLEN["unsd"][1], "nso.html")))

    def iota():
        liste = holer.text(QUELLEN["iota"][1], "iota-liste.html")
        aus = []
        for slug in iota_laender(liste):
            e = iota_lesen(karte, holer.text(QUELLEN["iota"][1] + "/" + slug, "iota/%s.html" % slug))
            if e:
                aus.append(e)
            else:
                log("IOTA ohne Zuordnung: %s" % slug)
        return aus
    versuch("iota", iota)

    def ciat():
        start = holer.text("https://www.ciat.org/usa/?lang=en", "ciat/usa.html")
        aus = []
        for slug in ciat_laender(start):
            t = start if slug == "usa" else holer.text("https://www.ciat.org/%s/?lang=en" % slug, "ciat/%s.html" % slug)
            e = ciat_lesen(karte, t)
            if e:
                aus.append(e)
            else:
                log("CIAT ohne Zuordnung: %s" % slug)
        return aus
    versuch("ciat", ciat)
    return je


def selbsttest():
    karte = Karte([("DE", "DEU", "Deutschland", "Germany"), ("US", "USA", "Vereinigte Staaten", "United States of America"),
                   ("KR", "KOR", "Südkorea", "South Korea"), ("KP", "PRK", "Nordkorea", "North Korea"),
                   ("CD", "COD", "Kongo", "Democratic Republic of the Congo"), ("CG", "COG", "Kongo", "Republic of the Congo"),
                   ("GB", "GBR", "Vereinigtes Königreich", "United Kingdom"), ("BR", "BRA", "Brasilien", "Brazil"),
                   ("NE", "NER", "Niger", "Niger"), ("NG", "NGA", "Nigeria", "Nigeria"), ("TR", "TUR", "Türkei", "Turkey"),
                   ("GQ", "GNQ", "Äquatorialguinea", "Equatorial Guinea"), ("GN", "GIN", "Guinea", "Guinea"),
                   ("CH", "CHE", "Schweiz", "Switzerland"), ("FR", "FRA", "Frankreich", "France"), ("JP", "JPN", "Japan", "Japan")])
    assert karte.land("Korea, Republic of") == "KOR" and karte.land("Korea, Democratic People's Republic of") == "PRK"
    assert karte.land("Congo, Democratic Republic of the") == "COD" and karte.land("Congo, Republic of") == "COG"
    assert karte.land("The Netherlands") == "NLD" and karte.land("Atlantis") is None
    assert karte.land("Türkiye") == "TUR" and karte.land("United States of America") == "USA"
    assert karte.land("Alberta") is None and karte.land("Bosnia and Herzegovina, Federation of") is None
    assert karte.im_text("Bank of Niger") == "NER" and karte.im_text("Central Bank of Nigeria") == "NGA"
    assert karte.im_text("Bank of Equatorial Guinea") == "GNQ"
    assert karte.im_text("Bank of England") == "GBR" and karte.im_text("Deutsche Bundesbank") is None
    assert karte.tld("https://www.bundesbank.de/") == "DEU" and karte.tld("https://www.bankofengland.co.uk/x") == "GBR"
    assert karte.tld("https://www.ecb.europa.eu/") is None
    # Central bank: contradiction between name and domain is dropped
    assert zb_zeile(karte, "Central Bank of Brazil", "https://www.bcb.gov.br/?english")[0] == "BRA"
    assert zb_zeile(karte, "Bank of Niger", "https://www.bank.ng/") is None
    assert zb_zeile(karte, "European Central Bank", "https://www.ecb.europa.eu/") is None
    assert zb_zeile(karte, "Deutsche Bundesbank", "https://www.bundesbank.de/")[1] == {"k": "zb", "n": "Deutsche Bundesbank", "u": "https://www.bundesbank.de/"}
    assert zb_zeile(karte, "Banque de France (Bank of France)", "http://www.banque-france.fr/en")[1]["n"] == "Bank of France"
    # Address
    assert adresse("http://WWW.BaFin.de/") == "https://www.bafin.de/" and adresse("www.sec.gov") == "https://www.sec.gov"
    assert adresse("") is None and adresse("keinhost") is None
    assert adresse("http://www.cnb.cz/en/index.html/") == "https://www.cnb.cz/en/index.html"
    # IOSCO
    seite = ('<li class="list-group-item"><h2 class="fw-bold">Germany</h2><h3>Bundesanstalt f&uuml;r Finanzdienstleistungsaufsicht</h3>'
             'Internet:</strong> <a href="http&#x3a;&#x2f;&#x2f;www.bafin.de&#x2f;">x</a></li>'
             '<li class="list-group-item"><h2 class="fw-bold">Japan</h2><h3>Ministry of Economy, Trade and Industry</h3></li>'
             '<li class="list-group-item"><h2 class="fw-bold">Alberta</h2><h3>Alberta Securities Commission</h3></li>'
             '<li class="list-group-item"><h2 class="fw-bold">United States of America</h2><h3>Securities and Exchange Commission'
             '<strong style="color:maroon;">*</strong></h3>Internet:</strong> <a href="http://www.sec.gov/">x</a></li>')
    io = iosco_lesen(karte, [seite])
    assert [(a, b["k"], b["n"], b.get("c"), b.get("u")) for a, b in io] == [
        ("DEU", "fa", "Bundesanstalt für Finanzdienstleistungsaufsicht", "BaFin", "https://www.bafin.de/"),
        ("USA", "wa", "Securities and Exchange Commission", "SEC", "https://www.sec.gov/")], io
    assert iosco_art("Autorité des marchés financiers") == "wa" and iosco_art("Financial Conduct Authority") == "fa"
    assert iosco_art("Comisión Nacional del Mercado de Valores") == "wa" and iosco_art("Swiss Financial Market Supervisory Authority") == "fa"
    # Exchanges
    kopf = '"MIC","OPERATING MIC","OPRT/SGMT","MARKET NAME-INSTITUTION DESCRIPTION","LEGAL ENTITY NAME","LEI","MARKET CATEGORY CODE","ACRONYM","ISO COUNTRY CODE (ISO 3166)","CITY","WEBSITE","STATUS"\n'
    zeilen = (
        '"XFRA","XFRA","OPRT","DEUTSCHE BOERSE AG","","","NSPD","","DE","FRANKFURT","WWW.DEUTSCHE-BOERSE.COM","ACTIVE"\n'
        '"XETR","XETR","OPRT","XETRA","","","NSPD","XETRA","DE","FRANKFURT","WWW.DEUTSCHE-BOERSE.COM","ACTIVE"\n'
        '"ZODM","ZODM","OPRT","ZODIA MARKETS","","","NSPD","","GB","LONDON","WWW.ZODIA-MARKETS.COM","ACTIVE"\n'
        '"CRYP","CRYP","OPRT","CRYPTO EXCHANGE","","","NSPD","","DE","BERLIN","WWW.C.COM","ACTIVE"\n'
        '"OLD","OLD","OPRT","ALTE BOERSE","","","NSPD","","DE","BERLIN","WWW.ALT.DE","EXPIRED"\n'
        '"XNYS","XNYS","OPRT","NEW YORK STOCK EXCHANGE, INC.","","","NSPD","NYSE","US","NEW YORK","WWW.NYSE.COM","ACTIVE"\n'
        '"XNYS","XNYS","SGMT","NYSE ARCA","","","NSPD","","US","NEW YORK","WWW.NYSE.COM","ACTIVE"\n')
    m = mic_lesen(karte, kopf + zeilen)
    m.sort(key=lambda x: (x[0], x[1]["n"]))
    assert [(a, b["n"]) for a, b in m] == [("DEU", "Deutsche Börse AG"), ("DEU", "Xetra"), ("USA", "New York Stock Exchange, Inc")], m
    assert m[2][1]["c"] == "NYSE" and m[2][1]["u"] == "https://www.nyse.com/"
    # Statistics
    st = unsd_lesen(karte, '<li class="leaf"><strong>Germany </strong><span>&dash;</span> <a target="_blank" href="https://www.destatis.de/">Federal Statistical Office</a></li>'
                           '<!-- <li class="leaf"><strong>France </strong><a href="http://x.fr">Alt</a></li> -->')
    assert [(a, b["n"]) for a, b in st] == [("DEU", "Federal Statistical Office")], st
    # Assembly: BIS before NGFS, exchanges multiple
    je = {"bis": [("DEU", {"k": "zb", "n": "Bundesbank", "u": "https://a.de/"})], "ngfs": [("DEU", {"k": "zb", "n": "Andere", "u": "https://b.de/"})],
          "mic": [("DEU", {"k": "bo", "n": "A", "u": "https://x.de/"}), ("DEU", {"k": "bo", "n": "B", "u": "https://y.de/"})]}
    z = zusammen(je)
    assert [b["n"] for b in z["DEU"]] == ["Bundesbank", "A", "B"], z
    print("Selbsttest bestanden")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--roh")
    ap.add_argument("--selbsttest", action="store_true")
    a = ap.parse_args()
    if a.selbsttest:
        selbsttest()
        return
    karte = karte_laden()
    holer = Holer(a.roh)
    je = abrufen(holer, karte, lambda s: print(s))
    if not je:
        print("Keine Quelle erreichbar, nichts geschrieben.", file=sys.stderr)
        sys.exit(2)
    ergebnis = zusammen(je)
    quellen = [{"n": QUELLEN[q][0], "u": QUELLEN[q][1], "a": QUELLEN[q][2]} for q in QUELLEN if q in je and je[q]]
    datei = {"v": 1, "stand": datetime.date.today().isoformat(), "q": quellen, "l": ergebnis}
    pfad = os.path.join(repo(), "tools", "politik", "behoerden.json")
    with open(pfad, "w", encoding="utf-8", newline="") as f:
        f.write(json.dumps(datei, ensure_ascii=False, separators=(",", ":"), sort_keys=True) + "\n")
    arten = {}
    for liste in ergebnis.values():
        for b in liste:
            arten[b["k"]] = arten.get(b["k"], 0) + 1
    print("Laender mit Behoerden: %d, je Art: %s, Abrufe: %d" % (len(ergebnis), arten, holer.zahl))


if __name__ == "__main__":
    main()
