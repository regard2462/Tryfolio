package app.tryfolio.market

import app.tryfolio.engine.Alter
import app.tryfolio.engine.Datenstand
import app.tryfolio.engine.Datenbuendel
import app.tryfolio.engine.Uhr
import app.tryfolio.plattform.Plattform
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

// Shared access to maintained files (breakthroughs, structures, country data, catalog ...): text(name) and bytes(name)
// deliver the bundled file under assets. The app does not fetch data from the network afterwards (no data bundle from GitHub);
// new states come with a new version of the app that tools/aktualisieren.py refreshed during the build. The bundled
// manifest (assets/daten/manifest.json) names version and date per file.
object Daten {

    // Answer of a fetch: HTTP status (0 without a connection) and text.
    class Abruf(val code: Int, val text: String?)

    // Read built-in files (tests replace this).
    @Volatile internal var assetLeser: (String) -> ByteArray = { Plattform.asset(it) }

    private val gestartet = AtomicBoolean(false)

    @Volatile private var eingebautMerk: Map<String, Datenbuendel.Datei>? = null
    private val eingebaut: Map<String, Datenbuendel.Datei>
        get() = eingebautMerk ?: runCatching { Datenbuendel.parseManifest(assetLeser("daten/manifest.json").decodeToString())?.dateien }.getOrNull().orEmpty().also { eingebautMerk = it }

    // Trial read with the file's reader (check in the test: every bundled file must be understood by its reader).
    internal val PRUEFER: Map<String, (String) -> Boolean> = mapOf(
        "durchbrueche/inhalt.json" to { t -> app.tryfolio.engine.Durchbrueche.parseContent(t) != null },
        "globus/strukturen.json" to { t -> app.tryfolio.engine.LaenderStrukturen.readFrom(t) != null },
        "globus/politik.json" to { t -> app.tryfolio.engine.LaenderPolitik.readFrom(t) != null },
        "globus/institutionen.json" to { t -> app.tryfolio.engine.Institutionen.readFrom(t) != null },
        "globus/boersen.json" to { t -> app.tryfolio.engine.LaenderBoersen.readFrom(t) != null },
        "globus/parteien.json" to { t -> app.tryfolio.engine.LaenderParteien.readFrom(t) != null },
        "globus/laenderdaten.json" to { t -> app.tryfolio.engine.LaenderDaten.readFrom(t, true) != null },
        "globus/sanktionen.json" to { t -> app.tryfolio.engine.Sanktionen.parseSanctionList(t) != null },
        "globus/konflikte.json" to { t -> app.tryfolio.engine.Konflikte.readFrom(t) != null },
        "globus/firmen.json" to { t -> app.tryfolio.engine.LaenderFirmen.companyBundle(t).isNotEmpty() },
        "globus/firmen-privat.json" to { t -> app.tryfolio.engine.LaenderFirmen.privateCompanies(t).isNotEmpty() },
        "globus/ersatz.json" to { t -> app.tryfolio.engine.ImfErsatz.parseDataFile(t) != null },
        "globus/steckbrief.json" to { t -> app.tryfolio.engine.LaenderZusatz.parseCountryFacts(t).isNotEmpty() },
        "globus/taetigkeit.json" to { t -> app.tryfolio.engine.Taetigkeit.parseOriginFile(t).isNotEmpty() },
        "copytrading/investoren.json" to { t -> Investoren.readFrom(t).isNotEmpty() },
        "copytrading/gesamt13f.json" to { t -> Gesamt13f.readFrom(t) != null },
        "firmen/emissionen.json" to { t -> FirmaEmissionen.readFrom(t) != null },
        "firmen/emissionen-eu.json" to { t -> FirmaEmissionen.readFrom(t) != null },
        "firmen/staatsgeld-eu.json" to { t -> Staatsgeld.parseEuCases(t) != null },
        "copytrading/personen.json" to { t -> Personeninfo.readFrom(t) != null },
        "copytrading/amt.json" to { t -> RegierungOge.parseOfficeTerm(t) != null },
        "steuerwerte.json" to { t -> app.tryfolio.engine.Steuerwerte.readFrom(t) != null },
        "steuerlaender.json" to { t -> app.tryfolio.engine.Steuerland.readFrom(t) != null },
        "quellensteuer.json" to { t -> app.tryfolio.engine.Quellensteuer.readFrom(t) != null },
        "globus/hauspreise.json" to { t -> app.tryfolio.engine.Hauspreise.readFrom(t) != null },
        "indikatoren/lange_reihen.json" to { t -> app.tryfolio.engine.LangeReihen.readFrom(t) != null },
        "globus/waehrung.json" to { t -> app.tryfolio.engine.Waehrungsstaerke.readFrom(t) != null },
        "globus/bigmac.json" to { t -> app.tryfolio.engine.BigMac.readFrom(t) != null },
        "globus/ranglisten.json" to { t -> app.tryfolio.engine.Ranglisten.readFrom(t) != null },
        "globus/ranglisten-wipo.json" to { t -> app.tryfolio.engine.Ranglisten.readFrom(t) != null },
        "globus/laenderpraemie.json" to { t -> app.tryfolio.engine.LaenderPraemie.readFrom(t) != null },
        "globus/zoll-us.json" to { t -> app.tryfolio.engine.ZollUs.readFrom(t) != null },
        "globus/fatf.json" to { t -> app.tryfolio.engine.LaenderFatf.readFrom(t) != null },
        "indikatoren/rezession_nyfed.json" to { t -> app.tryfolio.engine.RezessionNyFed.readFrom(t) != null },
        "indikatoren/cot_archiv.json" to { t -> app.tryfolio.engine.Positionierung.parseArchive(t).isNotEmpty() },
        "indikatoren/krypto_fng.json" to { t -> app.tryfolio.engine.KryptoArchiv.readFrom(t).isNotEmpty() },
        "indikatoren/kursmuster.json" to { t -> app.tryfolio.engine.Kursmuster.readFrom(t) != null },
        "indikatoren/zeichen_rueckblick.json" to { t -> app.tryfolio.engine.ZeichenRueckblick.readFrom(t) != null },
        "welt/oel.json" to { t -> app.tryfolio.engine.OelWelt.readFrom(t) != null },
        "welt/energie.json" to { t -> app.tryfolio.engine.EnergieWelt.readFrom(t) != null },
        "welt/gold.json" to { t -> app.tryfolio.engine.GoldReserven.readFrom(t) != null },
        "globus/schulden.json" to { t -> app.tryfolio.engine.Schuldenlast.readFrom(t) != null },
        "indikatoren/btc_frueh.json" to { t -> app.tryfolio.engine.BtcFrueh.readFrom(t) != null },
        "indikatoren/lebensrenditen.json" to { t -> app.tryfolio.engine.Lebensrenditen.readFrom(t) != null },
        "globus/langreihen.json" to { t -> app.tryfolio.engine.Langreihen.readFrom(t) != null },
        "etf-abstand.json" to { t -> app.tryfolio.engine.IndexAbstand.readFrom(t) != null },
        "globus/leitzins.json" to { t -> app.tryfolio.engine.Leitzins.readFrom(t) != null },
        "indikatoren/fed_punkte.json" to { t -> app.tryfolio.engine.FedPunkte.readFrom(t) != null },
        "netz/kanten.json" to { t -> app.tryfolio.engine.Netz.readFrom(t) != null },
        "netz/zulieferer.json" to { t -> app.tryfolio.engine.NetzZulieferer.readFrom(t) != null },
        "indikatoren/gpr.json" to { t -> app.tryfolio.engine.Gpr.readFrom(t) != null },
        "indikatoren/epu.json" to { t -> app.tryfolio.engine.Epu.readFrom(t) != null },
        "welt/damodaran.json" to { t -> app.tryfolio.engine.Damodaran.readFrom(t) != null },
        "welt/damodaran-firmen.json" to { t -> app.tryfolio.engine.DamodaranFirmen.readFrom(t) != null },
        "globus/konflikte-reihe.json" to { t -> app.tryfolio.engine.KonfliktReihe.readFrom(t) != null },
        "copytrading/senat.json" to { t -> Politik.senatorHit(t) != null },
        "copytrading/haus.json" to { t -> HausDaten.readFrom(t) != null },
        "copytrading/regierung.json" to { t -> Politik.parseGovernment(t) != null },
        "copytrading/kongress.json" to { t -> app.tryfolio.engine.KongressBestand.readFrom(t) != null },
        "copytrading/vermoegen.json" to { t -> Vermoegen.readFrom(t) != null },
        "behoerden/entlassungen.json" to { t -> Behoerden.parseLayoffs(t) != null },
        "behoerden/lobbying.json" to { t -> Behoerden.parseLobbying(t) != null },
        "indikatoren/finder_top20.json" to { t -> app.tryfolio.engine.FinderTop20.readFrom(t) != null },
    )

    // All other files: at least one JSON object
    private fun asObject(t: String): Boolean = runCatching { kotlinx.serialization.json.Json.parseToJsonElement(t) is kotlinx.serialization.json.JsonObject }.getOrDefault(false)

    internal fun isValidDataFile(name: String, text: String): Boolean = (PRUEFER[name] ?: ::asObject)(text) && asObject(text)

    // ------------------------------------------------------------ Reading for readers

    // The bundled file.
    fun bytes(name: String): ByteArray = assetLeser(name)

    fun text(name: String): String = bytes(name).decodeToString()

    // Structural problems, aged according to the date of the file (LaenderStrukturen.gealtert); null if unreadable.
    fun countryStructures(): app.tryfolio.engine.LaenderStrukturen.Stand? {
        val n = app.tryfolio.engine.LaenderStrukturen.DATEI
        return app.tryfolio.engine.LaenderStrukturen.readFrom(text(n))?.let { app.tryfolio.engine.LaenderStrukturen.agedContent(it, stateOf(n), Uhr.nowValue()) }
    }

    // Day of the data (YYYY-MM-DD) of the delivered file; empty if unknown.
    fun stateOf(name: String): String = eingebaut[name]?.stand.orEmpty()

    fun modelVariant(name: String): Int = eingebaut[name]?.fassung ?: 0

    // Age state of the file according to its profile.
    fun relativeAge(name: String, jetzt: Long = Uhr.nowValue()): Alter.Zustand = Alter.zustand(stateOf(name), Alter.ageProfileFor(name), jetzt)

    // Once per process: remove a data bundle on the device that was fetched from the network earlier (it overrode the bundled files).
    fun cleanUp(datenOrdner: File) {
        if (!gestartet.compareAndSet(false, true)) return
        runCatching { File(datenOrdner, "daten").deleteRecursively() }
        // State of the earlier fetches from GitHub (Senate mirror, Congress list) that the app no longer makes
        runCatching { for (n in listOf("senat-spiegel.json", "kongress-mitglieder.json")) File(datenOrdner, n).delete() }
    }

    // Maintained files with date and origin for the page Datenstand.
    fun listedFiles(): List<Datenstand.Datei> = eingebaut.keys.sorted().map { Datenstand.Datei(it, stateOf(it), false) }

    // Only for tests: forget the remembered state of the manifest file.
    internal fun resetForTest() {
        eingebautMerk = null
        gestartet.set(false)
    }

}
