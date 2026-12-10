"""Baut die kleinen Testdateien fuer den Import der Transkripte (Erfundener Text, gleiches Schema wie der Datensatz defeatbeta).

Aufruf: python -I fixture_bauen.py <ausgabeordner>

Schreibt in <ausgabeordner>: mini_snappy_v1.parquet, mini_gzip_v2.parquet, mini_zstd_v1.parquet (gleicher Inhalt, andere Kompression
und Seitenform, kleine Seiten und kleine Zeilengruppen, damit mehrere Seiten, Woerterbuch mit Rueckfall und mehrere Zeilengruppen
vorkommen) und assets/ mit kleinen Mitgliederlisten. Die erwartete Ausgabe entsteht mit hf_bauen.py auf mini_snappy_v1.parquet:
  python -I hf_bauen.py mini_snappy_v1.parquet assets erwartet zwischen.json 2 2026-11-27
Die Dateien kommen nach app/src/test/resources/import/transkript-hf/. Keine Texte aus dem Datensatz, alles erfunden.
"""
import json
import os
import random
import sys

import types
_pd = types.ModuleType('pandas')  # pandas wird nicht gebraucht; eine unpassende Fassung neben numpy bricht sonst pyarrow
_pd.__version__ = '0.1'
sys.modules['pandas'] = _pd
import pyarrow as pa
import pyarrow.parquet as pq

aus = sys.argv[1]
os.makedirs(os.path.join(aus, 'assets', 'indizes'), exist_ok=True)
rnd = random.Random(7)

WORTE = ('Umsatz Marge Quartal Prognose Kunden Wachstum Kosten Cloud Lieferkette Nachfrage Ergebnis Investitionen Ausblick Region '
         'revenue margin outlook demand growth supply guidance customers pipeline backlog cash flow').split()
SPRECHER = ['Operator', 'Jane Roe, VP Investor Relations', 'John Doe, CEO', None, '  Padded Name  ', 'Max Mustermann, CFO',
            'Alex Analyst, Fake Securities', 'Team 3, Zahlen']
SONDER = ['café', 'Größe', 'Über', '“zitiert”', 'naïve']


def text():
    n = rnd.randint(8, 70)
    t = ' '.join(rnd.choice(WORTE) for _ in range(n))
    if rnd.random() < 0.3:
        t += ' ' + rnd.choice(SONDER)
    if rnd.random() < 0.25:
        t += ' it�s'
    if rnd.random() < 0.2:
        t += ' �'
    return t


def absaetze(sym, titel):
    n = rnd.randint(2, 14)
    ps = []
    if titel:
        ps.append({'paragraph_number': 1, 'speaker': sym + ' Corp (NYSE', 'content': sym + ') calls the quarter'})
    start = len(ps) + 1
    for k in range(n):
        ps.append({'paragraph_number': start + k, 'speaker': rnd.choice(SPRECHER), 'content': text() if rnd.random() > 0.05 else ''})
    if rnd.random() < 0.5:
        rnd.shuffle(ps)
    return ps


zeilen = []
tid = 1


def zeile(sym, datum, jahr, quartal, ps):
    global tid
    zeilen.append({'symbol': sym, 'fiscal_year': jahr, 'fiscal_quarter': quartal, 'report_date': datum, 'transcripts_id': tid, 'transcripts': ps})
    tid += 1


for sym, tage in [
    ('AAA', ['2025-01-30', '2025-04-30', '2025-07-30', '2025-10-30', '2026-01-29', '2026-04-29', '2026-07-29', '2027-01-01', '2026-07-29']),
    ('BBB', ['2026-02-01', '2026-05-01']),
    ('BRK-B', ['2026-02-28', '2026-05-02', '2026-08-01']),
    ('CCC', ['2026-03-01', '2026-06-01', '2026-09-01']),
    ('DDD', ['2024-11-01', '2025-02-01', '2025-05-01', '2025-08-01', '2025-11-01']),
    ('ZZZ', ['2026-06-01']),
]:
    for i, t in enumerate(tage):
        ps = absaetze(sym, i % 2 == 0)
        if sym == 'CCC' and i == 1:
            ps = None
        if sym == 'CCC' and i == 2:
            ps = []
        zeile(sym, t, int(t[:4]), (int(t[5:7]) - 1) // 3 + 1, ps)
# Viele Zeilen mehr, damit mehrere Zeilengruppen entstehen, ohne dass sie in die Auswahl kommen
for k in range(30):
    zeile('E%02d' % k, '2026-01-%02d' % (k % 28 + 1), 2026, 1, absaetze('E%02d' % k, False))

typ = pa.list_(pa.struct([('paragraph_number', pa.int32()), ('speaker', pa.string()), ('content', pa.string())]))
tabelle = pa.table({
    'symbol': pa.array([z['symbol'] for z in zeilen], pa.string()),
    'fiscal_year': pa.array([z['fiscal_year'] for z in zeilen], pa.int32()),
    'fiscal_quarter': pa.array([z['fiscal_quarter'] for z in zeilen], pa.int32()),
    'report_date': pa.array([z['report_date'] for z in zeilen], pa.string()),
    'transcripts_id': pa.array([z['transcripts_id'] for z in zeilen], pa.int32()),
    'transcripts': pa.array([z['transcripts'] for z in zeilen], typ),
})
for name, komp, version in [('mini_snappy_v1', 'snappy', '1.0'), ('mini_gzip_v2', 'gzip', '2.0'), ('mini_zstd_v1', 'zstd', '1.0')]:
    pq.write_table(tabelle, os.path.join(aus, name + '.parquet'), row_group_size=9, compression=komp, data_page_size=700,
                   data_page_version=version, use_dictionary=True, dictionary_pagesize_limit=400)

json.dump({'stand': '2026-01-01', 'a': [['AAA', 1], ['BRK.B', 2], ['OLD', 3, 4], ['DDD', 5]]},
          open(os.path.join(aus, 'assets', 'indizes', 'sp500_mitglieder.json'), 'w'))
json.dump({'stand': '2026-01-01', 'a': [['CCC', 1], ['NOPE', 2]]}, open(os.path.join(aus, 'assets', 'indizes', 'ndx100_mitglieder.json'), 'w'))
json.dump({'stand': '2026-01-01', 'aktien': [{'s': 'AAA', 'c': 'US'}, {'s': 'BBBX', 'c': 'DE'}]}, open(os.path.join(aus, 'assets', 'katalog.json'), 'w'))
print('zeilen', len(zeilen))
