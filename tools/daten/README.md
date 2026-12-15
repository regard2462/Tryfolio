# Pflege der gepflegten Daten

Ein Befehl erneuert alle Dateien des Datenbuendels, deren Quelle neue Daten hat: `tools/daten/alles_aktualisieren.py`.
Die Liste der Erzeuger steht in `tools/daten/erzeuger.json` (je Stufe: Dateien, Befehl, Turnus der Quelle, Quelle, Hosts, ob die
SEC-Kennung noetig ist). Die App holt zusaetzlich Bestaende (13F) und Insider-Meldungen selbst (siehe unten).

## Starten

Im Repo-Ordner, mit `-I` (Isolationsmodus):

    python -I tools/daten/alles_aktualisieren.py --trocken      zeigt nur, was faellig waere (Turnus gegen Stand der Datei), schreibt nichts
    python -I tools/daten/alles_aktualisieren.py                faellige Stufen erneuern, danach Manifest bauen (ohne Signatur)
    python -I tools/daten/alles_aktualisieren.py --nur sec_investoren,sec_gesamt13f
    python -I tools/daten/alles_aktualisieren.py --ohne warn_rueckblick
    python -I tools/daten/alles_aktualisieren.py --alle         Turnus ignorieren
    python -I tools/daten/alles_aktualisieren.py --liste        alle Stufen auflisten

`--signieren` signiert das Manifest dazu (Schluessel des Auftraggebers, wie `manifest.py bauen --signieren`). `--commit` checkt nur die
erneuerten Dateien und das Manifest ein (kein `-a`, kein `--no-verify`; Verfasser und Datum aus der Git-Umgebung des Aufrufers, zum
Beispiel `GIT_AUTHOR_DATE`). Push gibt es nicht. Beide Schalter sind ohne Angabe aus.

SEC-Stufen laufen nur mit der Umgebungsvariable `SEC_KENNUNG` (Kontaktangabe fuer die SEC, ein gewoehnlicher Browser-Kennzeichner mit
Kontakt). Sie steht nie im Code und nie im Bericht. Ohne sie meldet das Skript die Stufe als uebersprungen.
`SEC_MAX_JE_SEKUNDE` (Vorgabe 2) gilt fuer die SEC-Erzeuger.

## Was das Skript pruft

- Je Stufe wird vorher jede Datei gesichert. Nach dem Lauf muss jede Datei vorhanden, nicht leer und ein JSON-Objekt sein, die Zahl der
  Eintraege darf nicht um mehr als 30 Prozent fallen, und ein Stand darf nicht aelter sein als vorher. Sonst kommt der alte Inhalt
  zurueck, die Stufe zaehlt als gescheitert und das Manifest sieht nichts davon.
- Endet ein Erzeuger mit Code 3 oder meldet HTTP 403 oder 429, bricht die Stufe ab: kein zweiter Versuch, keine weitere Stufe an
  denselben Hosts in diesem Lauf.
- Handpflege-Stufen (Katalog, Laenderdaten, Steuerwerte und andere) und Stufen mit manuell zu ladenden Eingabedateien erneuert das
  Skript nicht. `--trocken` nennt sie mit ihrer Frist.
- Die Erzeuger melden ihre Abrufe mit einer Zeile `Abrufe ...: N`; das Skript summiert sie je Quelle (ohne Zeile steht "unbekannt").

Der Bericht am Ende nennt: erneuert, unveraendert, nicht faellig, uebersprungen, gesperrt, gescheitert, Abrufe je Quelle. Ausgang:
0 gut, 1 Stufe gescheitert, 3 Stufe gesperrt. Mit `--bericht datei.txt` geht er auch in eine Datei.

Nach einem Lauf mit Aenderungen: Manifest signieren (falls ohne `--signieren` gelaufen), pruefen, einchecken und pushen macht der
Auftraggeber.

## Als geplante Aufgabe unter Windows (nur beschrieben, nichts eingerichtet)

Die Aufgabenplanung (`taskschd.msc`) kann einmal woechentlich einen Lauf starten, zum Beispiel sonntags um 03:00 Uhr:

- Aktion: Programm starten, Programm `python`, Argumente `-I tools\daten\alles_aktualisieren.py --bericht %TEMP%\daten-bericht.txt`,
  Starten in: der Repo-Ordner.
- Umgebungsvariable `SEC_KENNUNG` in den Benutzer-Umgebungsvariablen setzen, damit die SEC-Stufen laufen.
- Ohne `--signieren` und `--commit` bleibt alles lokal und unsigniert; am naechsten Tag den Bericht lesen und von Hand weitermachen.
- Zum Testen der Aufgabe zuerst mit `--trocken`.

Dieselbe Planung geht unter Linux mit cron: `0 3 * * 0 cd /pfad/zum/repo && python3 -I tools/daten/alles_aktualisieren.py`.

## Was die App selbst holt

- Bestaende der Investoren (13F): ist die Meldefrist eines Quartals vorbei (45 Tage nach Quartalsende) und der Stand eines Anlegers
  aelter, holt die App die juengste Meldung bei der SEC, wenn eine Kontaktadresse unter Zugaenge eingetragen ist. Gefolgte und
  geoeffnete Anleger sofort, die uebrigen gestaffelt (hoechstens zwei Abrufe je Sekunde, je Anleger hoechstens einmal am Tag).
  Dieselbe Auswertung wie `tools/sec/investoren_holen.py`; der Test `Fassung081DatenstandTest` und `tools/sec/test_investoren_holen.py`
  pruefen beide an einer Probe-Meldung.
- Insider (Form 4): Tagesverzeichnis der SEC seit dem Stand und die Meldungen der gefolgten und gehaltenen US-Aktien.
- Das signierte Datenbuendel: beim Start (nach 20 Sekunden) und danach hoechstens einmal am Tag. Es gilt immer der juengere Stand.
- Den Stand zeigt Profil > Erweitert > Datenstand.
