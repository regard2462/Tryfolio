"""Ergaenzt data/suchindex.json und data/en/suchindex.json um das Feld "g".

"g" nennt je Lektion die Positionen (Index im jeweiligen glossar.json) aller Glossarbegriffe, die im vollen
Lektionstext vorkommen (auch in der Fassung fuer eine Region). Die Suche und das Glossarfenster finden damit
jede Lektion zu einem Begriff, nicht nur die, in deren ersten 1400 Zeichen er steht.

Aufruf (aus dem Wurzelordner des Projekts): python tools/finanzwissen/suchindex_glossar.py
Nach jeder Aenderung an glossar.json oder an Lektionen erneut ausfuehren.
"""
import glob
import json
import os
import re

WURZEL = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', 'app', 'src', 'main', 'assets', 'finanzwissen', 'data')


def lies(pfad):
    with open(pfad, encoding='utf-8') as f:
        return json.load(f)


def schreibe(pfad, daten, kompakt):
    kw = {'separators': (',', ':')} if kompakt else {}
    with open(pfad, 'w', encoding='utf-8', newline='') as f:
        f.write(json.dumps(daten, ensure_ascii=False, **kw))


def texte(obj, aus):
    if isinstance(obj, str):
        aus.append(obj)
    elif isinstance(obj, list):
        for x in obj:
            texte(x, aus)
    elif isinstance(obj, dict):
        for k, v in obj.items():
            if k in ('id', 'rechtsstand', 'marken'):
                continue
            texte(v, aus)


def lektionstext(basis, lid):
    teile = []
    for ordner in ('lektionen', os.path.join('us', 'lektionen')):
        p = os.path.join(basis, ordner, lid + '.json')
        if os.path.exists(p):
            texte(lies(p), teile)
    t = '\n'.join(teile)
    t = re.sub(r'\[\[(?:[^\]|]+\|)?([^\]]+)\]\]', r'\1', t)
    return t.lower().replace('*', '').replace('`', '')


def namen(eintrag):
    s = set()
    for n in [eintrag['begriff']] + list(eintrag.get('alias', [])):
        n = n.lower().strip()
        s.add(n)
        v = re.sub(r'\s*\([^)]*\)', '', n).strip()
        if v:
            s.add(v)
        m = re.search(r'\(([^)]+)\)', n)
        if m and len(m.group(1)) >= 3:
            s.add(m.group(1).strip())
    return [n for n in s if len(n) >= 3]


def muster(name, en):
    suffix = r'(?:s|es|ed|ing|ies)?' if en else r'(?:e|en|n|s|es|er|em)?'
    return re.compile(r'(?<![a-zäöüß0-9])' + re.escape(name) + suffix + r'(?![a-zäöüß0-9])')


def baue(basis, sprache):
    pfad_idx = os.path.join(basis, 'suchindex.json')
    gl = lies(os.path.join(basis, 'glossar.json'))
    idx = lies(pfad_idx)
    en = sprache == 'en'
    regeln = []
    for i, e in enumerate(gl):
        regeln.append((i, [(n, muster(n, en)) for n in namen(e)]))
    for z in idx:
        t = lektionstext(basis, z['id'])
        gefunden = []
        for i, ns in regeln:
            for n, rx in ns:
                if n in t and rx.search(t):
                    gefunden.append(i)
                    break
        z['g'] = gefunden
    schreibe(pfad_idx, idx, en)
    print(sprache, len(idx), 'Lektionen, mittlere Zahl Begriffe', sum(len(z['g']) for z in idx) // max(1, len(idx)))


if __name__ == '__main__':
    baue(WURZEL, 'de')
    baue(os.path.join(WURZEL, 'en'), 'en')
