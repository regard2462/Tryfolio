# -*- coding: utf-8 -*-
"""Kleiner Leser fuer XLSX-Dateien ohne Zusatzpakete (nur Standardbibliothek).

blaetter(pfad) liefert {Blattname: [[Zelle, ...], ...]}. Zellen sind Texte, Zahlen stehen als Text wie in der Datei
("0.0423", "4.2299999999999997E-2"). Formeln liefern den gespeicherten Wert. Gedacht fuer Dateien, die der Sammler
vorher selbst geladen hat; die Datei wird nur gelesen, nie ausgefuehrt.
"""
import re
import xml.etree.ElementTree as ET
import zipfile


def _spalte(ref):
    s = re.match(r"[A-Z]+", ref).group(0)
    n = 0
    for c in s:
        n = n * 26 + ord(c) - 64
    return n - 1


def _ns(element):
    return element.tag.split("}")[0] + "}" if element.tag.startswith("{") else ""


def blaetter(pfad):
    # Die Namensraeume unterscheiden sich zwischen der Standardfassung und der strikten Fassung (purl.oclc.org) von OOXML
    z = zipfile.ZipFile(pfad)
    texte = []
    if "xl/sharedStrings.xml" in z.namelist():
        wurzel = ET.fromstring(z.read("xl/sharedStrings.xml"))
        n = _ns(wurzel)
        for si in wurzel.iter(n + "si"):
            texte.append("".join(t.text or "" for t in si.iter(n + "t")))
    rels = {r.get("Id"): r.get("Target") for r in ET.fromstring(z.read("xl/_rels/workbook.xml.rels"))}
    buch = ET.fromstring(z.read("xl/workbook.xml"))
    n = _ns(buch)
    aus = {}
    for b in buch.iter(n + "sheet"):
        rid = next(v for k, v in b.attrib.items() if k.endswith("}id"))
        ziel = rels[rid].lstrip("/")
        if not ziel.startswith("xl/"):
            ziel = "xl/" + ziel
        blatt = ET.fromstring(z.read(ziel))
        m = _ns(blatt)
        zeilen = []
        for row in blatt.iter(m + "row"):
            zeile = []
            for c in row.iter(m + "c"):
                i = _spalte(c.get("r"))
                while len(zeile) < i:
                    zeile.append("")
                v = c.find(m + "v")
                t = c.get("t")
                if t == "s" and v is not None:
                    wert = texte[int(v.text)]
                elif t == "inlineStr":
                    wert = "".join(x.text or "" for x in c.iter(m + "t"))
                else:
                    wert = v.text if v is not None else ""
                zeile.append(wert)
            zeilen.append(zeile)
        aus[b.get("name")] = zeilen
    return aus
