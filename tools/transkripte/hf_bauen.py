"""Baut die Transkript-Dateien aus dem Datensatz defeatbeta/yahoo-finance-data (Hugging Face, ODC-By).

Aufruf: python -I hf_bauen.py <parquet> <ordner mit app/src/main/assets> <ausgabeordner> <zwischenspeicher.json> [quartale] [heute JJJJ-MM-TT]

Bezugsstueck zum Import in der App (engine/ImportTranskriptHf.kt): gleiche Auswahl und Bereinigung, mit pyarrow statt mit dem
eigenen Leser. Die Parquet-Datei (data/US/stock_earning_call_transcripts.parquet) und die Ausgabe gehoeren nicht ins Repo; die Tests
vergleichen die Ausgabe der App mit der dieses Werkzeugs (quartale 2 ist der Wert der App). Gewaehlt werden alle Werte, die die App kennt
(S&P 500 und Nasdaq 100 heute, dazu die US-Aktien des Katalogs), je Wert die juengsten Quartale mit Konferenztag bis heute.
Ausgabe: <ausgabeordner>/<KUERZEL ohne Satzzeichen>.json.gz und stand.txt, Format siehe market/TranskripteHf.kt.
"""
import gzip
import json
import os
import re
import sys
import time

import pyarrow.parquet as pq

parquet, assets, aus, zwischen = sys.argv[1:5]
quartale = int(sys.argv[5]) if len(sys.argv) > 5 else 4
heute = sys.argv[6] if len(sys.argv) > 6 else time.strftime('%Y-%m-%d')
MAX = 4


def schluessel(s):
    return re.sub(r'[^A-Z0-9]', '', s.upper())


def universum():
    u = set()
    sp = json.load(open(os.path.join(assets, 'indizes/sp500_mitglieder.json'), encoding='utf-8'))
    u |= {e[0] for e in sp['a'] if len(e) == 2}
    nd = json.load(open(os.path.join(assets, 'indizes/ndx100_mitglieder.json'), encoding='utf-8'))
    u |= {e[0] for e in nd['a'] if len(e) == 2}
    k = json.load(open(os.path.join(assets, 'katalog.json'), encoding='utf-8'))
    u |= {a['s'] for a in k['aktien'] if a.get('c') == 'US'}
    return u


def bereinigen(t):
    n = len(re.findall('�', t))
    t = re.sub('(?<=[A-Za-z])�(?=[A-Za-z])', "'", t)
    t = t.replace('�', '')
    return t.strip(), n


def absaetze(tr):
    aus_, defekt = [], 0
    for p in sorted(tr, key=lambda p: p['paragraph_number']):
        sp = (p['speaker'] or '').strip()
        text, n = bereinigen(p['content'] or '')
        defekt += n
        if not text:
            continue
        if p['paragraph_number'] == 1 and '(' in sp and ')' not in sp:
            continue  # Titelzeile des Datensatzes ("Firma (NYSE", Rest steht im Text)
        rolle = ''
        if ',' in sp:
            a, b = sp.split(',', 1)
            if 0 < len(a.strip()) <= 40 and not re.search(r'\d', a) and 0 < len(b.strip()) <= 90:
                sp, rolle = a.strip(), b.strip()
        e = [sp, text]
        if rolle:
            e.append(rolle)
        aus_.append(e)
    return aus_, defekt


def auswahl():
    f = pq.ParquetFile(parquet)
    meta = f.read(columns=['symbol', 'fiscal_year', 'fiscal_quarter', 'report_date', 'transcripts_id']).to_pylist()
    for i, r in enumerate(meta):
        r['i'] = i
    nach = {}
    for r in meta:
        nach.setdefault(r['symbol'], []).append(r)
    ziel = {}
    fehlt = []
    for s in sorted(universum()):
        kand = [s, s.replace('.', '-'), s.replace('-', '.'), schluessel(s)]
        zeilen = next((nach[c] for c in kand if c in nach), None)
        if not zeilen:
            fehlt.append(s)
            continue
        z = sorted((r for r in zeilen if r['report_date'] and r['report_date'] <= heute), key=lambda r: r['report_date'], reverse=True)
        sicht, tage = [], set()
        for r in z:
            if r['report_date'] in tage:
                continue
            tage.add(r['report_date'])
            sicht.append(r)
            if len(sicht) >= MAX:
                break
        if sicht:
            ziel[s] = sicht
    return f, ziel, fehlt


def lesen():
    if os.path.exists(zwischen):
        return json.load(open(zwischen, encoding='utf-8'))
    f, ziel, fehlt = auswahl()
    gruppen, start = [], 0
    for g in range(f.metadata.num_row_groups):
        n = f.metadata.row_group(g).num_rows
        gruppen.append((start, start + n))
        start += n
    gesucht = {}
    for s, rs in ziel.items():
        for r in rs:
            gesucht[r['i']] = (s, r)
    daten, defekt = {}, 0
    for g, (a, b) in enumerate(gruppen):
        ids = [i for i in gesucht if a <= i < b]
        if not ids:
            continue
        tb = f.read_row_group(g, columns=['transcripts'])
        col = tb.column('transcripts')
        for i in ids:
            s, r = gesucht[i]
            ap, d = absaetze(col[i - a].as_py() or [])
            defekt += d
            if ap:
                daten.setdefault(s, []).append({'d': r['report_date'], 'j': r['fiscal_year'], 'q': r['fiscal_quarter'], 'p': ap})
    for s in daten:
        daten[s].sort(key=lambda e: e['d'], reverse=True)
    erg = {'daten': daten, 'fehlt': fehlt, 'defekt': defekt}
    json.dump(erg, open(zwischen, 'w', encoding='utf-8'), ensure_ascii=False)
    return erg


erg = lesen()
daten = erg['daten']
os.makedirs(aus, exist_ok=True)
for n in os.listdir(aus):
    if n.endswith('.json.gz') or n == 'stand.txt':
        os.remove(os.path.join(aus, n))
roh = gz = 0
dateien = {}
stand = ''
for s, es in sorted(daten.items()):
    k = schluessel(s)
    if k in dateien:
        print('Kollision', s, dateien[k])
        continue
    es = es[:quartale]
    dateien[k] = s
    b = json.dumps({'s': s, 't': es}, ensure_ascii=False, separators=(',', ':')).encode('utf-8')
    z = gzip.compress(b, 9, mtime=0)
    open(os.path.join(aus, k + '.json.gz'), 'wb').write(z)
    roh += len(b)
    gz += len(z)
    stand = max(stand, es[0]['d'])
open(os.path.join(aus, 'stand.txt'), 'w').write(stand)
print('quartale', quartale, 'firmen', len(dateien), 'transkripte', sum(min(len(e), quartale) for e in daten.values()),
      'roh', roh, 'gzip', gz, 'dateien', len(dateien), 'stand', stand, 'ohne Treffer', len(erg['fehlt']), erg['fehlt'], 'defekte Zeichen', erg['defekt'])
