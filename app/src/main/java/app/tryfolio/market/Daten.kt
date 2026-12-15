package app.tryfolio.market

import app.tryfolio.engine.Alter
import app.tryfolio.engine.Datenstand
import app.tryfolio.engine.Datenbuendel
import app.tryfolio.engine.Uhr
import app.tryfolio.plattform.Plattform
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

// Gemeinsamer Zugriff auf gepflegte Dateien (Durchbrueche, Strukturen, Laenderdaten, Katalog ...): text(name) und bytes(name)
// liefern die mitgelieferte Datei unter assets. Die App holt keine Daten aus dem Netz nach (kein Datenbuendel von GitHub);
// neue Staende kommen mit einer neuen Fassung der App, die tools/aktualisieren.py beim Bauen erneuert hat. Das mitgelieferte
// Manifest (assets/daten/manifest.json) nennt Fassung und Stand je Datei.
object Daten {

    // Antwort eines Abrufs: HTTP-Status (0 ohne Verbindung) und Text.
    class Abruf(val code: Int, val text: String?)

    // Eingebaute Dateien lesen (Tests ersetzen das).
    @Volatile internal var assetLeser: (String) -> ByteArray = { Plattform.asset(it) }

    private val gestartet = AtomicBoolean(false)

    @Volatile private var eingebautMerk: Map<String, Datenbuendel.Datei>? = null
    private val eingebaut: Map<String, Datenbuendel.Datei>
        get() = eingebautMerk ?: runCatching { Datenbuendel.manifestLesen(assetLeser("daten/manifest.json").decodeToString())?.dateien }.getOrNull().orEmpty().also { eingebautMerk = it }

    // Probelesen mit dem Leser der Datei (Pruefung im Test: jede mitgelieferte Datei muss ihr Leser verstehen).
    internal val PRUEFER: Map<String, (String) -> Boolean> = mapOf(
        "durchbrueche/inhalt.json" to { t -> app.tryfolio.engine.Durchbrueche.lesenInhalt(t) != null },
        "globus/strukturen.json" to { t -> app.tryfolio.engine.LaenderStrukturen.lesen(t) != null },
        "globus/politik.json" to { t -> app.tryfolio.engine.LaenderPolitik.lesen(t) != null },
        "globus/institutionen.json" to { t -> app.tryfolio.engine.Institutionen.lesen(t) != null },
        "globus/boersen.json" to { t -> app.tryfolio.engine.LaenderBoersen.lesen(t) != null },
        "globus/parteien.json" to { t -> app.tryfolio.engine.LaenderParteien.lesen(t) != null },
        "globus/laenderdaten.json" to { t -> app.tryfolio.engine.LaenderDaten.lesen(t, true) != null },
        "globus/sanktionen.json" to { t -> app.tryfolio.engine.Sanktionen.listeLesen(t) != null },
        "globus/konflikte.json" to { t -> app.tryfolio.engine.Konflikte.lesen(t) != null },
        "globus/firmen.json" to { t -> app.tryfolio.engine.LaenderFirmen.buendel(t).isNotEmpty() },
        "globus/firmen-privat.json" to { t -> app.tryfolio.engine.LaenderFirmen.privat(t).isNotEmpty() },
        "globus/ersatz.json" to { t -> app.tryfolio.engine.ImfErsatz.dateiLesen(t) != null },
        "globus/steckbrief.json" to { t -> app.tryfolio.engine.LaenderZusatz.steckbriefLesen(t).isNotEmpty() },
        "globus/taetigkeit.json" to { t -> app.tryfolio.engine.Taetigkeit.lesenDatei(t).isNotEmpty() },
        "copytrading/investoren.json" to { t -> Investoren.lesen(t).isNotEmpty() },
        "copytrading/gesamt13f.json" to { t -> Gesamt13f.lesen(t) != null },
        "firmen/emissionen.json" to { t -> FirmaEmissionen.lesen(t) != null },
        "firmen/emissionen-eu.json" to { t -> FirmaEmissionen.lesen(t) != null },
        "firmen/staatsgeld-eu.json" to { t -> Staatsgeld.euLesen(t) != null },
        "copytrading/personen.json" to { t -> Personeninfo.lesen(t) != null },
        "copytrading/amt.json" to { t -> RegierungOge.amtLesen(t) != null },
        "steuerwerte.json" to { t -> app.tryfolio.engine.Steuerwerte.lesen(t) != null },
        "steuerlaender.json" to { t -> app.tryfolio.engine.Steuerland.lesen(t) != null },
        "quellensteuer.json" to { t -> app.tryfolio.engine.Quellensteuer.lesen(t) != null },
        "globus/hauspreise.json" to { t -> app.tryfolio.engine.Hauspreise.lesen(t) != null },
        "indikatoren/lange_reihen.json" to { t -> app.tryfolio.engine.LangeReihen.lesen(t) != null },
        "globus/waehrung.json" to { t -> app.tryfolio.engine.Waehrungsstaerke.lesen(t) != null },
        "globus/bigmac.json" to { t -> app.tryfolio.engine.BigMac.lesen(t) != null },
        "globus/ranglisten.json" to { t -> app.tryfolio.engine.Ranglisten.lesen(t) != null },
        "globus/ranglisten-wipo.json" to { t -> app.tryfolio.engine.Ranglisten.lesen(t) != null },
        "globus/laenderpraemie.json" to { t -> app.tryfolio.engine.LaenderPraemie.lesen(t) != null },
        "globus/zoll-us.json" to { t -> app.tryfolio.engine.ZollUs.lesen(t) != null },
        "globus/fatf.json" to { t -> app.tryfolio.engine.LaenderFatf.lesen(t) != null },
        "indikatoren/rezession_nyfed.json" to { t -> app.tryfolio.engine.RezessionNyFed.lesen(t) != null },
        "indikatoren/cot_archiv.json" to { t -> app.tryfolio.engine.Positionierung.archivLesen(t).isNotEmpty() },
        "indikatoren/krypto_fng.json" to { t -> app.tryfolio.engine.KryptoArchiv.lesen(t).isNotEmpty() },
        "indikatoren/kursmuster.json" to { t -> app.tryfolio.engine.Kursmuster.lesen(t) != null },
        "indikatoren/zeichen_rueckblick.json" to { t -> app.tryfolio.engine.ZeichenRueckblick.lesen(t) != null },
        "welt/oel.json" to { t -> app.tryfolio.engine.OelWelt.lesen(t) != null },
        "welt/energie.json" to { t -> app.tryfolio.engine.EnergieWelt.lesen(t) != null },
        "welt/gold.json" to { t -> app.tryfolio.engine.GoldReserven.lesen(t) != null },
        "globus/schulden.json" to { t -> app.tryfolio.engine.Schuldenlast.lesen(t) != null },
        "indikatoren/btc_frueh.json" to { t -> app.tryfolio.engine.BtcFrueh.lesen(t) != null },
        "indikatoren/lebensrenditen.json" to { t -> app.tryfolio.engine.Lebensrenditen.lesen(t) != null },
        "globus/langreihen.json" to { t -> app.tryfolio.engine.Langreihen.lesen(t) != null },
        "etf-abstand.json" to { t -> app.tryfolio.engine.IndexAbstand.lesen(t) != null },
        "globus/leitzins.json" to { t -> app.tryfolio.engine.Leitzins.lesen(t) != null },
        "indikatoren/fed_punkte.json" to { t -> app.tryfolio.engine.FedPunkte.lesen(t) != null },
        "netz/kanten.json" to { t -> app.tryfolio.engine.Netz.lesen(t) != null },
        "netz/zulieferer.json" to { t -> app.tryfolio.engine.NetzZulieferer.lesen(t) != null },
        "indikatoren/gpr.json" to { t -> app.tryfolio.engine.Gpr.lesen(t) != null },
        "indikatoren/epu.json" to { t -> app.tryfolio.engine.Epu.lesen(t) != null },
        "welt/damodaran.json" to { t -> app.tryfolio.engine.Damodaran.lesen(t) != null },
        "welt/damodaran-firmen.json" to { t -> app.tryfolio.engine.DamodaranFirmen.lesen(t) != null },
        "globus/konflikte-reihe.json" to { t -> app.tryfolio.engine.KonfliktReihe.lesen(t) != null },
        "copytrading/senat.json" to { t -> Politik.senat(t) != null },
        "copytrading/haus.json" to { t -> HausDaten.lesen(t) != null },
        "copytrading/regierung.json" to { t -> Politik.regierung(t) != null },
        "copytrading/kongress.json" to { t -> app.tryfolio.engine.KongressBestand.lesen(t) != null },
        "copytrading/vermoegen.json" to { t -> Vermoegen.lesen(t) != null },
        "behoerden/entlassungen.json" to { t -> Behoerden.entlassungenLesen(t) != null },
        "behoerden/lobbying.json" to { t -> Behoerden.lobbyingLesen(t) != null },
        "indikatoren/finder_top20.json" to { t -> app.tryfolio.engine.FinderTop20.lesen(t) != null },
    )

    // Alle uebrigen Dateien: wenigstens ein JSON-Objekt
    private fun objekt(t: String): Boolean = runCatching { kotlinx.serialization.json.Json.parseToJsonElement(t) is kotlinx.serialization.json.JsonObject }.getOrDefault(false)

    internal fun probeLesen(name: String, text: String): Boolean = (PRUEFER[name] ?: ::objekt)(text) && objekt(text)

    // ------------------------------------------------------------ Lesen fuer Leser

    // Die mitgelieferte Datei.
    fun bytes(name: String): ByteArray = assetLeser(name)

    fun text(name: String): String = bytes(name).decodeToString()

    // Strukturprobleme, nach dem Stand der Datei gealtert (LaenderStrukturen.gealtert); null, wenn unlesbar.
    fun strukturen(): app.tryfolio.engine.LaenderStrukturen.Stand? {
        val n = app.tryfolio.engine.LaenderStrukturen.DATEI
        return app.tryfolio.engine.LaenderStrukturen.lesen(text(n))?.let { app.tryfolio.engine.LaenderStrukturen.gealtert(it, stand(n), Uhr.jetzt()) }
    }

    // Tag der Daten (JJJJ-MM-TT) der gelieferten Datei; leer, wenn unbekannt.
    fun stand(name: String): String = eingebaut[name]?.stand.orEmpty()

    fun fassung(name: String): Int = eingebaut[name]?.fassung ?: 0

    // Alterszustand der Datei nach ihrem Profil.
    fun alter(name: String, jetzt: Long = Uhr.jetzt()): Alter.Zustand = Alter.zustand(stand(name), Alter.profilFuer(name), jetzt)

    // Einmal je Prozess: ein frueher aus dem Netz geholtes Datenbuendel auf dem Geraet entfernen (es ueberlagerte die mitgelieferten Dateien).
    fun aufraeumen(datenOrdner: File) {
        if (!gestartet.compareAndSet(false, true)) return
        runCatching { File(datenOrdner, "daten").deleteRecursively() }
        // Stand der frueheren Abrufe bei GitHub (Senatsspiegel, Kongressliste), die die App nicht mehr macht
        runCatching { for (n in listOf("senat-spiegel.json", "kongress-mitglieder.json")) File(datenOrdner, n).delete() }
    }

    // Gepflegte Dateien mit Stand und Herkunft fuer die Seite Datenstand.
    fun dateien(): List<Datenstand.Datei> = eingebaut.keys.sorted().map { Datenstand.Datei(it, stand(it), false) }

    // Nur fuer Tests: den gemerkten Stand der Manifest-Datei vergessen.
    internal fun fuerTest() {
        eingebautMerk = null
        gestartet.set(false)
    }

}
