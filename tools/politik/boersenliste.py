# Hilfen fuer institutionen.py: Boersenlisten aus Wikipedia, Weltbank-Indikatoren, Zeitzone aus dem Factbook.
# Alles wird aus dem Zwischenspeicher gelesen, Abrufe macht institutionen.py (holen) und nur, wenn eine Datei fehlt.

import json
import re
import unicodedata
from html.parser import HTMLParser

# Wikipedia-Listen (REST-HTML, je Seite einmal): Name der Zwischenspeicher-Datei -> Seitenname
WIKI_LISTEN = {
    "wp-boersen-africa.html": "List_of_African_stock_exchanges",
    "wp-boersen-americas.html": "List_of_stock_exchanges_in_the_Americas",
    "wp-boersen-asia.html": "List_of_Asian_stock_exchanges",
    "wp-boersen-europe.html": "List_of_European_stock_exchanges",
    "wp-boersen-oceania.html": "List_of_stock_exchanges_in_Oceania",
    "wp-boersen-commonwealth.html": "List_of_stock_exchanges_in_the_Commonwealth_of_Nations",
}
WIKI_REST = "https://en.wikipedia.org/api/rest_v1/page/html/"
# Regionale Boersen: Mitglieder aus den Artikeln der Boerse (BRVM englisch, BVMAC franzoesisch)
BRVM_DATEI, BRVM_URL = "wp-brvm.html", WIKI_REST + "Bourse_R%C3%A9gionale_des_Valeurs_Mobili%C3%A8res"
BVMAC_DATEI, BVMAC_URL = "wpfr-bvmac.html", "https://fr.wikipedia.org/api/rest_v1/page/html/Bourse_des_valeurs_mobili%C3%A8res_de_l%27Afrique_centrale"
BRVM_NAME = "Bourse Régionale des Valeurs Mobilières (BRVM)"
BVMAC_NAME = "Bourse des Valeurs Mobilières de l'Afrique Centrale (BVMAC)"
ECSE_NAME = "Eastern Caribbean Securities Exchange (ECSE)"

WB_INDIKATOREN = {
    "cap": ("CM.MKT.LCAP.GD.ZS", "wb-LCAP.GD.ZS.json"),
    "firmen": ("CM.MKT.LDOM.NO", "wb-LDOM.NO.json"),
}
WB_URL = "https://api.worldbank.org/v2/country/all/indicator/%s?format=json&per_page=20000&mrnev=1"

# Weltbank-Reihen, die die Boersen eines Landes addieren: Indien fuehrt NSE und BSE, die Reihe (Boersenwert, Firmenzahl) zaehlt
# beide, jede Firma meist zweimal. Boersenwert wird halbiert, die Firmenzahl entfaellt (eine Zahl ohne Doppelzaehlung gibt es nicht).
# Gleiche Regel wie Weltbank.bereinigt in der App (0.90). Ohne diese Ausnahme kaeme bei einer Neuerzeugung der doppelte Wert zurueck.
WB_DOPPELT_GEZAEHLT = {"IND"}

# Zeitzonen, in denen das Factbook veraltet ist. a3 -> (Zone, Begruendung). Gilt statt des Factbook-Werts in institutionen.py und
# zeitzonen_nachziehen.py. Sudan: seit dem 01.11.2017 Zentralafrikanische Zeit (UTC+2, IANA Africa/Khartoum), das Factbook nennt UTC+3.
TZ_AUSNAHME = {"SDN": ("UTC+2", "IANA Africa/Khartoum: seit 2017 CAT (UTC+2), Factbook veraltet")}

# Gebiete ohne Einwohner, Militaerstuetzpunkte und Streitgebiete: zaehlen nicht als Land
KEIN_LAND = {"ATA", "WSB", "ESB", "BRT", "SCR", "PGA", "HMD", "ATF", "SGS", "IOT", "UMI", "USG"}

# Namen der Listen, die vom Namen der Karte abweichen (normiert)
ALIAS = {
    "china": "CHN", "united states": "USA", "cote d ivoire": "CIV", "ivory coast": "CIV", "dr congo": "COD",
    "democratic republic of congo": "COD", "democratic republic of the congo": "COD", "republic of the congo": "COG",
    "congo republic": "COG", "czechia": "CZE", "turkiye": "TUR", "burma": "MMR", "timor leste": "TLS", "swaziland": "SWZ",
    "bahamas": "BHS", "the bahamas": "BHS", "gambia": "GMB", "the gambia": "GMB", "micronesia": "FSM", "korea south": "KOR",
    "south korea": "KOR", "state of palestine": "PSE", "palestinian territories": "PSE", "guinea bissau": "GNB",
    "saint kitts and nevis": "KNA", "st kitts and nevis": "KNA", "saint lucia": "LCA", "saint vincent and the grenadines": "VCT",
    "russian federation": "RUS", "vatican": "VAT", "macao": "MAC", "cabo verde": "CPV", "sao tome and principe": "STP",
    "brunei darussalam": "BRN", "viet nam": "VNM", "united kingdom": "GBR", "uk": "GBR", "uae": "ARE", "macedonia": "MKD",
    "republic of macedonia": "MKD", "australia": "AUS", "france": "FRA", "british virgin islands": "VGB", "us virgin islands": "VIR",
}
# Eintraege, die keine Wertpapierboerse sind (Rohstoffe, Derivate, Energie, Edelmetalle)
KEINE_AKTIENBOERSE = re.compile(
    r"commodit|mercantile|futures|derivativ|metal|energy ex|power ex|agricult|diamond|coffee|tea |cotton|bullion|grain|"
    r"gold ex|carbon|forward|options ex|bourse de commerce|rubber|palm oil|sugar|cocoa|spice", re.I)


# Zeilen "Pan-European" der europaeischen Liste: Land nach der Stadt der Boerse (Euronext, Nasdaq Nordic und Baltic)
STADT = {
    "amsterdam": "NLD", "athens": "GRC", "brussels": "BEL", "dublin": "IRL", "lisbon": "PRT", "milan": "ITA", "oslo": "NOR",
    "paris": "FRA", "vilnius": "LTU", "riga": "LVA", "tallinn": "EST", "copenhagen": "DNK", "stockholm": "SWE", "helsinki": "FIN",
    "reykjavik": "ISL",
}


def norm(s):
    s = (s or "").replace("’", "'").replace("‘", "'")
    s = unicodedata.normalize("NFKD", s).encode("ascii", "ignore").decode().lower()
    return re.sub(r"[^a-z0-9]+", " ", s).strip()


# ------------------------------------------------------------ Tabellen aus HTML

class _Tabellen(HTMLParser):
    def __init__(self):
        super().__init__(convert_charrefs=True)
        self.fertig = []
        self.stapel = []
        self.aus = []

    def handle_starttag(self, tag, attrs):
        a = dict(attrs)
        if tag == "table":
            self.stapel.append({"zeilen": [], "zeile": None, "zelle": None})
        elif not self.stapel:
            return
        elif tag == "tr":
            self.stapel[-1]["zeile"] = []
        elif tag in ("td", "th"):
            def zahl(k):
                try:
                    return max(1, int(re.sub(r"\D", "", a.get(k) or "1") or 1))
                except ValueError:
                    return 1
            self.stapel[-1]["zelle"] = {"t": [], "rs": zahl("rowspan"), "cs": zahl("colspan")}
        elif tag in ("sup", "style", "script"):
            self.aus.append(tag)
        elif tag == "br" and self.stapel[-1]["zelle"] is not None:
            self.stapel[-1]["zelle"]["t"].append(" ")

    def handle_endtag(self, tag):
        if not self.stapel:
            return
        t = self.stapel[-1]
        if tag in ("td", "th") and t["zelle"] is not None:
            z = t["zelle"]
            text = re.sub(r"\s+", " ", "".join(z["t"])).strip()
            if t["zeile"] is not None:
                t["zeile"].append((text, z["rs"], z["cs"]))
            t["zelle"] = None
        elif tag == "tr" and t["zeile"] is not None:
            t["zeilen"].append(t["zeile"])
            t["zeile"] = None
        elif tag == "table":
            self.fertig.append(self.stapel.pop()["zeilen"])
        elif tag in ("sup", "style", "script") and tag in self.aus:
            self.aus.reverse()
            self.aus.remove(tag)
            self.aus.reverse()

    def handle_data(self, data):
        if self.stapel and not self.aus and self.stapel[-1]["zelle"] is not None:
            self.stapel[-1]["zelle"]["t"].append(data)


def tabellen(html_text):
    # Liste von Tabellen, jede eine Liste von Zeilen (Texte), Zeilen- und Spaltenverbund aufgeloest
    p = _Tabellen()
    p.feed(html_text)
    aus = []
    for zeilen in p.fertig:
        carry = {}
        tab = []
        for zeile in zeilen:
            out, col, i = [], 0, 0
            while True:
                if col in carry and carry[col][1] > 0:
                    out.append(carry[col][0])
                    carry[col][1] -= 1
                    col += 1
                    continue
                if i >= len(zeile):
                    break
                text, rs, cs = zeile[i]
                i += 1
                for _ in range(cs):
                    out.append(text)
                    if rs > 1:
                        carry[col] = [text, rs - 1]
                    col += 1
            if out:
                tab.append(out)
        aus.append(tab)
    return aus


# ------------------------------------------------------------ Zuordnung Name -> Land

class Namen:
    def __init__(self, karte):
        self.karte = karte
        self.exakt = {norm(n): a3 for a3, n in karte.items()}
        self.exakt.update(ALIAS)
        # Laengere Namen zuerst, damit "Guinea" nicht in "Equatorial Guinea" anschlaegt
        self.lang = sorted((n for n in self.exakt if len(n) >= 5), key=len, reverse=True)

    def eins(self, text):
        return self.exakt.get(norm(text))

    def viele(self, text):
        n = " " + norm(text) + " "
        if (" " + norm(text) + " ").strip() in self.exakt:
            return [self.exakt[norm(text)]]
        gefunden = []
        for name in self.lang:
            m = " " + name + " "
            if m in n:
                gefunden.append(self.exakt[name])
                n = n.replace(m, " ")
        return gefunden


def ganzzahl(text):
    m = re.search(r"\d[\d,\.]*", text or "")
    if not m:
        return None
    s = m.group(0).rstrip(",.")
    s = s.replace(",", "")
    try:
        v = float(s)
    except ValueError:
        return None
    return int(v) if v >= 1 and v == int(v) else None


def sauber(name):
    name = re.sub(r"\s*\[[^\]]*\]", "", name or "")
    name = re.sub(r"\s*\(formerly[^)]*\)", "", name)
    name = re.sub(r"\s*\*+$", "", name).strip()
    name = re.sub(r"\s+\(.*?(archived|wayback).*?\)", "", name, flags=re.I)
    return name


def wiki_boersen(texte, namen):
    # texte: Dateiname -> HTML. Liefert a3 -> Liste {n, ort, f (Zahl Firmen oder None), g (Gruppe), mic}; Mehrfachzeilen
    # (eine Boerse fuer mehrere Laender) werden jedem Land zugeordnet. Rohstoff- und Derivateboersen entfallen.
    aus = {}
    for datei in sorted(texte):
        for tab in tabellen(texte[datei]):
            if not tab:
                continue
            kopf = [norm(c) for c in tab[0]]

            def ix(*namen_):
                for n_ in namen_:
                    if n_ in kopf:
                        return kopf.index(n_)
                return None
            ic = ix("economy", "country")
            ie = ix("exchange", "stock exchange", "exchange name")
            if ic is None or ie is None:
                continue
            il, ig, im, ia = ix("location", "city"), ix("group"), ix("operating mic"), ix("listings")
            for z in tab[1:]:
                if len(z) <= max(ic, ie):
                    continue
                name = sauber(z[ie])
                if not name or KEINE_AKTIENBOERSE.search(name):
                    continue
                land = namen.eins(z[ic])
                laender = [land] if land else namen.viele(z[ic])
                if not laender and norm(z[ic]) == "pan european" and il is not None and il < len(z):
                    laender = [STADT[norm(z[il])]] if norm(z[il]) in STADT else []
                for a3 in laender:
                    rec = {
                        "n": name, "ort": z[il] if il is not None and il < len(z) else "",
                        "f": ganzzahl(z[ia]) if ia is not None and ia < len(z) else None,
                        "g": z[ig] if ig is not None and ig < len(z) else "",
                        "mic": z[im] if im is not None and im < len(z) else "",
                    }
                    liste = aus.setdefault(a3, [])
                    vorhanden = next((r for r in liste if norm(r["n"]) == norm(name)), None)
                    if vorhanden is None:
                        liste.append(rec)
                    else:
                        for k, v in rec.items():
                            if not vorhanden.get(k) and v:
                                vorhanden[k] = v
    return aus


def haupt(liste):
    # Hauptboerse: die mit den meisten gelisteten Firmen, sonst die erste der Liste
    if not liste:
        return None
    mit = [r for r in liste if r.get("f")]
    return max(mit, key=lambda r: r["f"]) if mit else liste[0]


def regionale_mitglieder_liste(html_text, namen):
    # Listenpunkte <li>: Namen einzeln ("Togo." mit Punkt), nur solche, die genau ein Land ergeben
    gefunden = []
    # Nur die Liste direkt nach dem einleitenden Absatz ("serving the following ... countries:")
    i = html_text.find("serving the following")
    j = html_text.find("</ul>", i) if i >= 0 else -1
    if i >= 0 and j > i:
        html_text = html_text[i:j]
    for m in re.finditer(r"<li[^>]*>(.*?)</li>", html_text, flags=re.S):
        t = re.sub(r"<[^>]+>", "", m.group(1))
        t = re.sub(r"\s+", " ", t).strip().rstrip(".")
        a3 = namen.eins(t)
        if a3 is None and len(t) > 40:
            # Eintrag mit anhaengender Quellenangabe: der Name steht am Anfang
            a3 = next((namen.exakt[n] for n in namen.lang if norm(t).startswith(n + " ")), None)
        if a3 and a3 not in gefunden:
            gefunden.append(a3)
    return gefunden


FRANZ = {
    "cameroun": "CMR", "centrafricaine": "CAF", "republique centrafricaine": "CAF", "republique du congo": "COG",
    "gabon": "GAB", "guinee equatoriale": "GNQ", "tchad": "TCD",
}


def bvmac_mitglieder(html_text):
    for m in re.finditer(r"<p[^>]*>(.*?)</p>", html_text, flags=re.S):
        t = re.sub(r"<[^>]+>", "", m.group(1))
        t = re.sub(r"\s+", " ", t).strip()
        if "dessert" in t:
            satz = norm(t.split("dessert", 1)[1].split(".", 1)[0])
            aus = []
            for name in sorted(FRANZ, key=len, reverse=True):
                if " " + name + " " in " " + satz + " ":
                    satz = satz.replace(name, " ")
                    if FRANZ[name] not in aus:
                        aus.append(FRANZ[name])
            return aus
    return []


# ------------------------------------------------------------ Weltbank

def weltbank(roh_bytes):
    # {a3: (Wert, Jahr)} aus der API-Antwort (neuester Wert je Land), ohne Aggregate (die haben kein Land mit 3-Buchstaben-Code
    # der Karte; der Aufrufer filtert)
    d = json.loads(roh_bytes.decode("utf-8"))
    aus = {}
    for r in d[1] if len(d) > 1 and d[1] else []:
        a3 = r.get("countryiso3code") or ""
        w = r.get("value")
        if len(a3) != 3 or w is None:
            continue
        try:
            j = int(r["date"])
        except (KeyError, ValueError):
            continue
        if a3 not in aus or j > aus[a3][1]:
            aus[a3] = (float(w), j)
    return aus


# ------------------------------------------------------------ Zeitzone (Factbook, Hauptstadt, Standardzeit)

def zeitzone_land(a3, factbook_land):
    # Zeitzone mit Ausnahmen (TZ_AUSNAHME), sonst aus dem Factbook
    if a3 in TZ_AUSNAHME:
        return TZ_AUSNAHME[a3][0]
    return zeitzone(factbook_land)


def zeitzone(factbook_land):
    # "UTC+1 (6 hours ahead ...)" -> "UTC+1", "UTC+5:30", "UTC-3:30"; bei mehreren Angaben die erste
    try:
        t = factbook_land["Government"]["Capital"]["time difference"]["text"]
    except (KeyError, TypeError):
        return None
    # Das Factbook schreibt halbe Stunden als Dezimalzahl ("UTC+5.5", "UTC+5.75"), andere Quellen als "UTC+5:30"
    m = re.search(r"UTC\s*([+\-−])\s*(\d{1,2})(?:([:.])(\d{1,2}))?", t or "")
    if not m:
        if re.match(r"\s*UTC\b", t or ""):
            return "UTC"
        return None
    vz = "-" if m.group(1) in "-−" else "+"
    h = str(int(m.group(2)))
    minuten = 0
    if m.group(4):
        minuten = int(m.group(4)) if m.group(3) == ":" else round(float("0." + m.group(4)) * 60)
    return "UTC%s%s%s" % (vz, h, (":%02d" % minuten) if minuten else "")
