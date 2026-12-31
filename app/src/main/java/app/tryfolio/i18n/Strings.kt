package app.tryfolio.i18n

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.tryfolio.data.AssetType
import app.tryfolio.data.Lang
import app.tryfolio.data.Metric
import app.tryfolio.data.OrderStatus
import app.tryfolio.data.OrderType
import app.tryfolio.data.PlanInterval
import app.tryfolio.data.Range
import app.tryfolio.data.TxType
import app.tryfolio.data.Validity
import app.tryfolio.data.WatchMetric
import java.time.DayOfWeek
import java.util.Locale

// Language layer: every visible string has a key here, De and En deliver the texts.
// I18n.lang is a Compose state so that the UI redraws on a language change.
// Code outside Compose such as notifications and booking texts reads the same source.
object I18n {
    var lang: Lang by mutableStateOf(Lang.DE)
    val strings: Strings get() = if (lang == Lang.DE) De else En
    val locale: Locale get() = if (lang == Lang.DE) Locale.GERMANY else Locale.UK
}

// Short form for the UI, for example S.deposit.
val S: Strings get() = I18n.strings

interface Strings {
    val locale: Locale

    // General
    val appName: String
    val back: String
    val cancel: String
    val save: String
    val ok: String
    val next: String
    val done: String
    val delete: String
    val close: String
    val apply: String
    val change: String
    val buy: String
    val sell: String
    val search: String
    val transfer: String
    val invest: String
    val all: String
    val none: String
    val today: String
    val tomorrow: String
    val pieces: String
    val perAnnum: String
    val openEnd: String
    val loading: String
    val open: String
    val closed: String
    val no: String
    val more: String
    val less: String
    val copied: String
    val error: String

    // Periods and metrics
    fun rangeLabel(r: Range): String
    fun rangeCaption(r: Range): String
    // Widgets
    val widgetWerte: String
    val widgetGesperrt: String
    val widgetLeer: String
    fun widgetAsOf(zeit: String): String
    val widgetsTitel: String
    val widgetsText: String
    val widgetsAuswahl: String
    val widgetsNurAndroid: String
    val screenshotsTitel: String
    fun screenshotsOption(modus: String): String
    fun screenshotsNote(modus: String): String
    val widgetBestand: String
    val widgetMover: String
    val widgetDividenden: String
    val widgetsAkku: String
    val widgetsAkkuOeffnen: String
    val widgetKeinePositionen: String
    val widgetMoverRuhig: String
    val widgetDivKeinBestand: String
    val widgetDivKeine: String
    fun widgetDivReceived(jahr: Int): String
    val widgetDivErwartet: String
    // Category widgets (0.73)
    val widgetGrundDafuer: String
    val widgetGrundDagegen: String
    val widgetFinderLeer: String
    val widgetCopyLeer: String
    val widgetOrdersLeer: String
    // Since 0.77: widgets for subpages and tools
    val widgetBlasenTitel: String
    fun widgetBubbleStage(stufe: Int): String
    fun widgetBubbleRed(rot: Int, gesamt: Int): String
    val widgetTermineTitel: String
    val widgetTermineLeer: String
    fun widgetEarlyWarningMain(rot: Int, gelb: Int, n: Int): String
    fun widgetPhase(art: String, korrektur: Boolean): String
    fun widgetSituationFlagged(n: Int): String
    val widgetEinJahr: String
    val widgetZinsfuss: String
    val widgetStufeKritisch: String
    val widgetStufeAchtung: String
    val widgetCheckGruen: String
    // Since 0.78: widgets for thematic baskets, sectors, Congress flow, cash-secured puts, signals and volatility
    val widgetKoerbePlus: String
    val widgetSektorenPlus: String
    fun widgetFlowCount(kaeufe: Int, verkaeufe: Int): String
    val widgetFlussNetto: String
    val widgetFlussLeer: String
    val widgetStillhalterLeer: String
    val widgetSignaleLeer: String
    val widgetVolaLeer: String
    val widgetWertWaehlen: String
    val widgetGroessteAbweichung: String
    val widgetPlaeneLeer: String
    val widgetWettenLeer: String
    val widgetCopyNiemand: String
    val widgetCopyRegierung: String
    val widgetSeite: String
    val widgetAktuellesUniversum: String
    val widgetDurchbruchLeer: String
    val widgetRendite: String
    val widgetRueckgang: String
    val widgetWissenFertig: String
    fun widgetKnowledgeMinutes(n: Int): String
    fun widgetKnowledgeModule(nr: Int, titel: String): String
    fun widgetKnowledgeProgress(fertig: Int, gesamt: Int): String
    fun widgetManual(name: String): String
    val widgetsHinzufuegen: String
    val widgetEinzelName: String
    val widgetEinstellung: String
    val widgetQuelle: String
    val widgetQuelleWatchlist: String
    val widgetQuelleDepot: String
    val widgetEinzelWahl: String
    val widgetEinstellungGesperrt: String
    val widgetEinstellungLeer: String
    // Widget settings and new widgets (since 5.4)
    val widgetZeitraum: String
    val widgetZeitJahr: String
    val widgetZeitKauf: String
    val widgetNurProzent: String
    val widgetUntertitel: String
    val widgetAnzeige: String
    val widgetBetrag: String
    val widgetBarometer: String
    val widgetAlle: String
    val widgetGlobusEinfaerbung: String
    val widgetGlobusMitte: String
    val widgetMitteEuropa: String
    val widgetMitteAmerika: String
    val widgetMitteAsien: String
    val widgetQuelleListe: String
    val widgetListenName: String
    val widgetListeWahl: String
    val widgetSortiert: String
    val widgetDarstellung: String
    val widgetGrund: String
    val widgetGrundVoll: String
    val widgetGrundHalb: String
    val widgetGrundLeer: String
    val widgetSchrift: String
    val widgetSchriftHell: String
    val widgetSchriftDunkel: String
    val widgetStimmung: String
    val widgetNewsTitel: String
    val widgetNewsKeine: String
    val sperreTitel: String
    fun lockStatus(art: String?): String
    val sperreText: String
    val sperreHinweisPin: String
    val sperreVergessenHinweis: String
    val sperrePinFestlegen: String
    val sperrePasswortFestlegen: String
    val sperreAendern: String
    val sperreAusschalten: String
    val sperreAlt: String
    fun lockNew(pin: Boolean): String
    val sperreWiederholen: String
    val sperreUngleich: String
    fun lockTooShort(pin: Boolean): String
    val sperreEingerichtet: String
    val sperreGeaendert: String
    val sperreAusgeschaltet: String
    val sperreGesperrt: String
    val sperreEntsperren: String
    fun lockWrong(versuch: Int): String
    fun lockWait(sekunden: Long): String
    val sperreVergessen: String
    val sperreSchreibFehler: String
    val sperreZuruecksetzenTitel: String
    val sperreZuruecksetzenText: String
    val sperreZuruecksetzen: String
    val sperreDatenFehlen: String
    val sperreNurApp: String
    val sperreSpeichern: String
    val ppExport: String                             // Export for Portfolio Performance
    fun ppExportSub(n: Int): String
    val ppHinweis: String
    val ppSeite: String
    fun ppDone(n: Int): String
    val chartProfi: String
    fun chartArt(art: String): String
    val chartHandelsplatzSuche: String
    val chartHandelsplatzLeer: String
    val chartVergleich: String
    val chartVergleichTitel: String
    val chartVergleichSuche: String
    val chartVergleichVoll: String
    val chartIndikatorenKurs: String
    val chartIndikatorenUnten: String
    fun chartIndicatorName(key: String): String
    fun chartIndicatorInfo(key: String): String
    fun chartToolName(key: String): String
    fun chartDeleteAll(name: String): String
    val chartKeineDaten: String
    val heatmap: String
    val heatmapDepot: String
    val heatmapMarkt: String
    val heatmapBranchen: String
    val heatmapRegionen: String
    fun heatmapRising(n: Int): String
    fun heatmapFalling(n: Int): String
    val heatmapLeer: String
    val globusTitel: String
    val globusGesamt: String // [Globus Gesamtbild 0.70]
    val ggTitel: String
    fun ggPointsOf(punkte: Int): String
    fun ggRank(platz: Int, von: Int): String
    fun ggArea(b: app.tryfolio.engine.GlobusGesamt.Bereich): String
    fun ggIngredient(z: app.tryfolio.engine.GlobusGesamt.Zutat): String
    fun ggOfGdp(wert: String): String
    fun ggAtMost(wert: String): String
    val ggInfo: String
    val globusBoerse: String
    val globusWachstum: String
    val globusAusblick: String
    val globusInflation: String
    val globusKeineDaten: String
    val globusFehlt: String
    val globusFehltTeil: String
    val globusNeuLaden: String
    val boerseMoskau: String
    fun globusGrowthYear(jahr: Int): String
    fun globusInflationYear(jahr: Int): String
    val globusArbeitslos: String
    val globusSchulden: String
    val globusLeistung: String
    fun globusNote(art: app.tryfolio.engine.Imf.Art, a: String, b: String): String
    val globusWelt: String
    // [Globus Gesten 0.70] World economy: bars, drivers, shares, climbers
    val wwBalkenTitel: String
    val wwPrognose: String
    fun wwAverageLabel(bis: Int): String
    fun wwTotalLabel(bis: Int): String
    fun wwAverageInfo(von: Int, bis: Int): String
    fun wwTotalInfo(von: Int, bis: Int): String
    val wwTreiberTitel: String
    val wwTreiber: List<String>
    val wwQuelle: String
    // [0.73] As-of date of the fixed IMF text, shown below its heading
    val wwStand: String
    val wwTragenTitel: String
    fun wwCarryInfo(von: Int, bis: Int, welt: String): String
    val wwUebrige: String
    fun wwAccelerating(raum: String, nun: String, frueher: String): String
    fun wwWeakening(raum: String, nun: String, frueher: String): String
    val wwAufsteigerTitel: String
    val wwRezTitel: String
    val wwAnteileTitel: String
    val wwAnteileInfo: String
    val wwEuroraum: String
    // [0.71] Short name of an economic area of the share chart; otherwise the full name from the map
    fun wwAreaName(code: String, sonst: String): String
    fun wwShift(gewinner: String, gewinn: String, verlierer: String?, verlust: String?, bis: Int): String
    fun wwFastestTitle(bis: Int): String
    fun wwRanksTitle(bis: Int): String
    fun wwRankChange(von: Int, bis: Int): String
    val globusAbschwaecher: String
    val globusRisiken: String
    fun globusHighInflation(n: Int, namen: String): String
    fun globusDebtWeak(n: Int, namen: String): String
    val globusFruehwarn: String
    // [Globus Wirtschaft]
    val globusWirtschaft: String
    val globusStruktur: String
    val globusMarkt: String
    val globusEtf: String
    val globusEtfHinweis: String
    val globusHeute: String
    val globusEinJahr: String
    fun globusMillions(zahl: String): String
    fun globusPriorYear(jahr: Int, wert: String): String
    fun globusExchangeRate(code: String, kurs: String): String
    fun globusCurrencyYearLabel(code: String): String
    fun globusEconomyLabel(k: app.tryfolio.engine.LaenderMarkt.Kennzahl): String
    fun globusEconomyInfo(k: app.tryfolio.engine.LaenderMarkt.Kennzahl): String
    // [Globe trend and layers]
    val globusPhase: String
    fun globusIndexEtf(name: String): String
    val globusLegBoerseHeute: String
    val globusBoerseZeit: String
    val globusDepot: String
    fun globusYearText(jahr: Int, prognose: Boolean): String
    val globusJahrRegler: String
    fun globusYearBack(jahr: Int): String
    fun trendPhase(p: app.tryfolio.engine.Fruehindikator.Phase): String
    val globusOffen: String
    val globusGeschlossen: String
    val globusLegArbeitslos: String
    val globusLegSchulden: String
    val globusLegLeistung: String
    val globusLegPhase: String
    val globusLegBoerse: String
    val globusLegDepot: String
    fun globusPortfolioUnassigned(anteil: String): String
    val globusDepotLeer: String
    fun globusCluster(land: String, anteil: String): String
    // [Globus Depot 0.70]
    val globusDepotEtfs: String
    val globusDepotEtfsInfo: String
    val globusBilanzTitel: String
    val globusBilanzLaender: String
    val globusBilanzGroesstes: String
    val globusBilanzHeim: String
    val globusBilanzIndustrie: String
    val globusBilanzSchwellen: String
    val globusBilanzKonz: String
    val globusBilanzWelt: String
    fun globusBalanceAssigned(anteil: String): String
    fun globusBalanceRegion(r: app.tryfolio.engine.DepotStreuung.Region): String
    fun globusBalanceLevel(k: app.tryfolio.engine.DepotStreuung.Konzentration): String
    fun globusBalanceEffective(n: String): String
    val globusHerkunftTitel: String
    val globusHerkunftInfo: String
    fun globusOrigin(sitz: String, taetig: String, boerse: String?): String
    val globusAlleAktien: String
    val kursquelleAntwortetNicht: String
    fun globusWorldwide(zentrale: String): String
    val globusWenigerAktien: String
    fun globusCountryFor(name: String): String
    val globusLandAutomatisch: String
    val globusLandGewaehlt: String
    val globusLandUnbekannt: String
    fun globusRanking(ebene: String): String
    val globusHoechste: String
    val globusNiedrigste: String
    val globusRangGesamt: String
    val globusRangGesamtInfo: String
    val globusRangGebiete: String
    fun globusRankAll(n: Int): String
    val rezTitel: String
    val rezTitelWachstum: String
    val rezAbschwung: String
    fun rezDownturnValue(n: Int, von: Int, anteil: String): String
    val rezZins: String
    val rezSahm: String
    val rezWahrsch: String
    val rezInfoWachstum: String
    val rezInfoAbschwung: String
    val rezInfoZins: String
    val trendTitel: String
    val trendFrueh: String
    val trendPhaseLabel: String
    val trendFruehInfo: String
    val trendPhaseInfo: String
    val trendEsi: String
    val trendEsiInfo: String
    val trendBoerse: String
    fun trendOpenUntil(zeit: String): String
    fun trendOpens(zeit: String): String
    val trendVerkuerzt: String
    fun trendExchangeInfo(name: String, zeiten: String, zone: String): String
    val trendVergleichen: String
    val trendLandWaehlen: String
    val trendSuche: String
    val trendVergleich: String
    fun trendPhaseCli(monat: String): String
    fun trendPhaseImf(jahr: Int): String
    val rezPhaseWelt: String
    fun rezWorldPhaseValue(n: Int, von: Int, anteil: String, bip: String?): String
    val rezInfoPhaseWelt: String
    // [Globus Risiken]
    val rkRegierung: String
    fun rkWgiName(k: String): String
    fun rkWgiInfo(k: String): String
    val rkReise: String
    val rkUsLabel: String
    fun rkUsLevel(n: Int): String
    val rkUsInfo: String
    val rkAaLabel: String
    val rkAaLink: String
    val rkAaWarnung: String
    val rkAaTeil: String
    val rkSanktionen: String
    val rkEuLabel: String
    fun rkRegimeCount(n: Int): String
    fun rkEuInfo(regime: List<String>, stand: String): String
    val rkUsProgrammLabel: String
    fun rkProgramCount(n: Int): String
    fun rkUsProgramInfo(programme: List<String>, stand: String): String
    val rkOsLabel: String
    val rkOsInfo: String
    val rkRatings: String
    fun rkOutlook(a: String): String
    val rkRatingInfo: String
    val rkKonflikte: String
    fun rkConflictKind(stufe: Int): String
    fun rkConflictInfo(stufe: Int, jahr: Int): String
    val rkKatastrophen: String
    fun rkDisasterKind(typ: String): String
    fun rkDisasterLevel(rot: Boolean, von: String): String
    val rkKatInfo: String
    val rkWahlen: String
    val rkWahlParlament: String
    val rkWahlPraesident: String
    val rkWahlBeide: String
    val rkWahlInfo: String
    fun rkStructureLabel(art: app.tryfolio.engine.Laenderrisiken.Art): String
    fun rkStructureValue(art: app.tryfolio.engine.Laenderrisiken.Art, zahl: String): String
    fun rkStructureInfo(art: app.tryfolio.engine.Laenderrisiken.Art, extra: String?): String
    fun rkCommoditySplit(brennstoff: String, erze: String): String
    val lsTitel: String
    val lsProgramme: String
    val lsKeinProgramm: String
    fun lsProgramName(name: String, jahr: Int): String
    // [Globus Unternehmen]
    // [Laenderblatt 0.70]
    val lbKopfArbeitslos: String
    val lbKopfSchulden: String
    val lbKopfBipKopf: String
    val lbKopfEinwohner: String
    val lbKopfLeben: String
    val lbKopfWaehrung: String
    fun lbHeaderToEuro(code: String): String
    val lbKopfLeitzins: String
    fun lbBillions(zahl: String): String
    fun lbYearsShort(zahl: String): String
    val lbVerlaufWachstum: String
    val lbVerlaufInflation: String
    val lbPrognose: String
    val lbUebrige: String
    val lbRezLaender: String
    fun lbShareOf(n: Int, von: Int, anteil: String): String
    val lbRezBip: String
    fun lbConflictLine(stufe: Int, a: String, b: String): String
    val lbRisikoWeitere: String
    val lbWirtWeitere: String
    fun lbIndexLabel(name: String): String
    fun lbEtfLabel(symbol: String): String
    fun lbIndexInfo(name: String): String
    fun lbCountryIndexLabel(name: String): String
    fun lbCountryIndexInfo(name: String): String
    val lbStandVom: String
    val lbIndexQuelleStumm: String
    val lbBoerseLabel: String
    val lbKeineBoerse: String
    val lbKeinIndexLabel: String
    val lbKeinIndex: String
    fun lbOwnIndexLabel(name: String): String
    fun lbOwnIndexInfo(name: String): String
    val lbIndexSelbstOeffnen: String
    val globusIndexSelbstFertig: String
    val globusIndexSelbstLeer: String
    val saIndexText: String
    val lbWgiHinweis: String
    val globusLandTitel: String
    val globusHauptstadt: String
    val globusWaehrung: String
    val globusOberhaupt: String
    val globusRegierungschef: String
    val globusOberhauptChef: String
    val globusRegierungsform: String
    val globusMitgliedschaften: String
    fun globusFormName(code: String, bundesstaat: Boolean): String
    fun globusOrganizationName(code: String): String
    val globusInfoOberhaupt: String
    val globusInfoRegierungschef: String
    val globusInfoOberhauptChef: String
    val globusInfoRegierungsform: String
    val globusInfoMitgliedschaften: String
    val globusWikiTitel: String
    val globusWeiterlesen: String
    fun globusCountryArticle(name: String): String
    val globusUnternehmenTitel: String
    val globusBoersennotiert: String
    val globusNichtBoersennotiert: String
    val globusStaatsfirma: String
    val globusFirmenOhneWerte: String
    val globusInfoGelistet: String
    val globusInfoNichtGelistet: String
    val globusFirmaBranche: String
    val globusFirmaSitz: String
    val globusFirmaBoerse: String
    val globusFirmaEigner: String
    val globusFirmaStaat: String
    val globusFirmaWert: String
    val globusFirmaMitarbeiter: String
    val globusFirmaGegruendet: String
    val globusFirmaMutter: String
    val globusFirmaWebsite: String
    val globusFirmaKeinVerlauf: String
    val globusBranchenTitel: String
    fun globusInfoSectors(n: Int): String
    val globusWeitereFirmen: String
    val globusInfoWeitere: String
    fun globusExchangePrices(name: String): String
    val globusSelbstHinweis: String
    fun globusSelfLoadDone(n: Int): String
    val globusSelbstLeer: String
    fun globusMarketCapTotal(wert: String, quelle: String): String
    fun globusMarketCapYear(jahr: Int): String
    val kkpDollar: String
    // [Globus Mehr]
    // [Engpaesse]
    val globusEngpaesse: String
    val globusLegEngpaesse: String
    val engOhneVergleich: String
    val engListe: String
    fun engAsOf(datum: String): String
    fun engName(id: String): String
    fun engSearch(id: String): String
    fun engVsPriorYear(prozent: String): String
    val engKeineDaten: String
    val engProTag: String
    val engVorjahr: String
    val engTanker: String
    val engContainer: String
    val engInfoProTag: String
    val engInfoVorjahr: String
    val engInfoSchiffsart: String
    val engVerlauf: String
    val engBedeutung: String
    val engWarenTitel: String
    fun engInfo(id: String): String
    fun engGoods(id: String): String
    val engSanktionen: String
    val engUsa: String
    fun engSanctionInfo(eu: String, us: String): String
    val engWerte: String
    val engSchlagzeilen: String
    // [Grosses Ganzes 0.73]
    val abhTitel: String
    fun abhSummary(land: Boolean, rohstoffe: Int, einfluesse: Int, politik: Boolean, empfindlichkeit: Boolean, mitZahlen: Boolean = true): String
    fun abhSection(key: String): String
    fun abhKind(key: String): String
    fun abhAsOf(monat: String): String
    val abhSitz: String
    val abhTaetigkeit: String
    val abhMutter: String
    val abhGesamtbild: String
    val abhLandrisiko: String
    fun abhOf100(punkte: String): String
    val abhKatastrophen: String
    fun abhDisasterValue(n: Int, rot: Int): String
    fun abhTop3(p: String): String
    val abhAnteileOffen: String
    val abhKritisch: String
    val abhBetroffen: String
    fun abhDirection(richtung: Int): String
    fun abhIncrease(richtung: Int): String
    val abhWegPraefix: String
    val abhStaerkeRoute: String
    val abhStaerkeGebiet: String
    fun abhAppliesTo(branche: String, gebiet: String?): String
    fun abhFactor(key: String): String
    fun abhStatement(key: String): String
    fun abhSensitivityNote(r2: String, jahre: Int): String
    val abhEmpfOhne: String
    val abhKeinBeleg: String
    val abhEmpfZuKurz: String
    val abhEtfErfasst: String
    fun abhEtfAffects(n: Int): String
    val abhWirkungUnter: String
    val abhInfo: String
    // [0.84] Explanation on tapping a price sensitivity row
    fun abhExplainEffect(faktor: String, eingabe: String, ausgabe: String, gleich: Boolean): String
    val abhErkNebenMarkt: String
    val abhErkMarktWeitere: String
    fun abhExplainInvestor(faktor: String, gleich: Boolean): String
    fun abhExplainChanges(faktor: String, erste: String, zweite: String): String
    fun abhExplainWithout(liste: String): String
    fun abhExplainR2(r2: String, anteil: String, rest: String): String
    fun abhExplainPeriod(jahre: Int, stand: String): String
    val abhErkGrenze: String
    val abhErkProzentpunkt: String
    // [0.76] Key statements and a calmer presentation of the card
    val abhKernTitel: String
    fun abhCoreSegment(name: String, anteil: String): String
    fun abhCoreRegion(name: String, anteil: String): String
    fun abhCoreCustomer(anteil: String): String
    fun abhCorePrice(liste: String): String
    fun abhCoreWith(name: String, wert: String): String
    fun abhCoreAgainst(name: String, wert: String): String
    fun abhCoreCommodities(land: String, liste: String): String
    fun abhCoreCritical(n: Int): String
    // [0.76] Raw materials per company
    fun abhUsage(key: String): String
    fun abhPath(key: String): String
    fun abhCommoditySource(key: String): String
    // Use that is customary in the industry (no knowledge about the individual company)
    fun abhSectorTypical(verwendung: String): String
    val abhRohSd: String
    val abhRohBericht: String
    fun abhCommodityWorld(jahr: Int): String
    fun abhCommodityValue(jahr: Int): String
    fun abhCommodityCompany(jahr: Int): String
    fun abhCommodityCapacity(jahr: Int): String
    val abhRohKapKopf: String
    val abhRohAnlagen: String
    fun abhCommodityPlantsValue(verwertbar: Int, gesamt: Int): String
    val abhRohLand: String
    val abhRohFoerderland: String
    val abhRohMenge: String
    val abhRohAnteil: String
    val abhRohWertKopf: String
    val abhRohUebrige: String
    fun abhCommodityUnit(key: String): String
    fun abhCoreCompanyCommodities(land: String, liste: String): String
    fun abhCoreExtracts(liste: String): String
    fun abhCoreProduces(liste: String): String
    fun abhCoreLicense(liste: String): String
    val abhRohGenannt: String
    val abhRohZuordnung: String
    fun abhCoreCriticalCompany(n: Int): String
    val wnUeberProfil: String
    fun abhCoreCountry(sitz: String, land: String, stufe: String): String
    fun abhLevel(key: String): String
    fun abhCoreNotable(liste: String): String
    fun abhCoreInfluences(liste: String): String
    fun abhMeasurement(text: String): String
    fun abhBuildingBlock(key: String): String
    fun wsGap(grund: String): String
    // [Grosses Ganzes 0.74] What it lives on: revenue by segment, region and major customer from the annual report
    val wsTitel: String
    fun wsGroup(key: String): String
    fun wsAsOf(jahr: Int): String
    val wsUebrige: String
    fun wsCustomer(nr: String): String
    fun wsCustomerGroup(n: String): String
    val wsSitzland: String
    val wsNichtUsa: String
    fun wsArea(name: String): String
    val wsLaedt: String
    val wsFehler: String
    val wsZuGross: String
    val wsNichtLesbar: String
    val wsNichtEindeutig: String
    val wsNichtVerfuegbar: String
    val wsOhneKontakt: String
    fun wsInfo(key: String): String
    val wnTitel: String
    val wnLeer: String
    fun wnAffects(depot: Int, watch: Int, anteil: String): String
    val wnWirkung: String
    val wnLaender: String
    val wnBranchen: String
    val wnDepot: String
    val wnWatchlist: String
    val wnBelege: String
    val wnOhneTreffer: String
    val wnUeberBranche: String
    val wnGenannt: String
    val wnLaedt: String
    fun wnType(key: String): String
    fun wnTo(key: String): String
    val wnInfo: String
    val lbTitel: String
    fun lbTopic(key: String): String
    fun lbName(key: String, zusatz: String): String
    fun lbSteps(n: String): String
    fun lbOfTotal(n: String, gesamt: String): String
    fun lbRed(n: String, rot: String): String
    fun lbPriorYear(wert: String): String
    fun lbElevatedFrom(wert: String): String
    fun lbPrevious(wert: String): String
    fun lbAsOf(datum: String): String
    val lbOffen: String
    val lbSeit: String
    fun lbTopicShort(key: String): String
    fun lbFlagged(n: String, gesamt: String): String
    fun lbChanges(n: Int): String
    fun lbTab(key: String): String
    fun lbExplain(key: String, zusatz: String): String
    fun lbPath(key: String): String
    fun lbVersus(a: String, b: String): String
    val lbUnd: String
    fun lbNegative(n: Int): String
    fun lbFromThreshold(n: Int, schwelle: String): String
    fun lbDisrupted(n: Int): String
    val mtWelt: String
    val mtWeltHinweis: String
    fun mtWorldText(was: String, werte: String): String
    fun mtWorldBottleneck(name: String, prozent: String): String
    fun mtWorldTension(name: String, faktor: String): String
    fun mtWorldValues(namen: List<String>, rest: Int): String
    val weltlageTitel: String
    val ensoTitel: String
    val ensoStatus: String
    val ensoIndex: String
    val ensoStaerke: String
    fun ensoStateText(z: String): String
    fun ensoStrengthText(n: Int): String
    val ensoStatusInfo: String
    val ensoIndexInfo: String
    val ensoStaerkeInfo: String
    val ensoFolgenNino: String
    val ensoFolgenNinoInfo: String
    val ensoFolgenNina: String
    val ensoFolgenNinaInfo: String
    val spTitel: String
    val spErklaerung: String
    fun spName(id: String): String
    fun spSearch(id: String): String
    fun spVsBefore(faktor: String): String
    val spFaktor: String
    val spFaktorInfo: String
    val spArtikel: String
    val spArtikelInfo: String
    fun spConflicts(jahr: Int): String
    fun spConflictLine(a: String, b: String, stufe: Int): String
    fun spConflictCount(n: Int): String
    val spKonfliktInfo: String
    // [Wirkungskette]
    val wkTitel: String
    fun wkSituation(thema: String, lage: String): String
    fun wkRateHeader(zentralbank: String, fall: String): String
    fun wkCaseHeader(fall: String): String
    fun wkKind(art: String): String
    fun wkValueInstead(art: String, ist: String, referenz: String): String
    fun wkValueEqual(art: String, ist: String): String
    val wkVorwertZusatz: String
    fun wkCentralBank(region: String): String
    fun wkCurrencyName(region: String): String
    fun wkRate(folge: String, zentralbank: String): String
    fun wkYield(r: String): String
    fun wkCurrency(r: String, name: String): String
    fun wkPressured(liste: String): String
    fun wkSupported(liste: String): String
    fun wkSectorText(sektor: String): String
    val wkUnd: String
    fun wkNoConsequence(fall: String): String
    val wkReaktion: String
    fun wkMarketText(schluessel: String): String
    fun wkVerdict(urteil: String): String
    fun wkRateFutures(vorher: String, nachher: String): String
    fun wkMeaning(folge: String): String
    fun wkReview(kopf: String, folge: String?): String
    val wkBlattMeldungen: String
    val wkBlattHerleitung: String
    val wkBlattReaktion: String
    val wkBlattSektoren: String
    val wkBlattGrenzen: String
    val wkBlattBelege: String
    fun wkWhyRate(folge: String): String
    fun wkWhyYield(r: String): String
    fun wkWhyCurrency(r: String): String
    fun wkWhySector(sektor: String): String
    val wkGrenzen: String
    val wkReaktionErklaerung: String
    val wkBelege: String
    val wkBp: String
    val globusMehrGesellschaft: String
    val globusMehrStaat: String
    val globusMehrEnergie: String
    val globusMehrHandel: String
    val globusMehrFeiertage: String
    val globusMehrSchlagzeilen: String
    fun globusMoreLabel(k: app.tryfolio.engine.LaenderZusatz.Kennzahl): String
    fun globusMoreInfo(k: app.tryfolio.engine.LaenderZusatz.Kennzahl): String
    val globusMehrFlaeche: String
    val globusMehrFlaecheInfo: String
    fun globusMoreLanguages(n: Int): String
    val globusMehrSprachenInfo: String
    fun globusMoreTimeZone(n: Int): String
    val globusMehrZeitzoneInfo: String
    val globusMehrBis: String
    fun globusMoreOthers(n: Int): String
    fun globusMoreExports(jahr: Int): String
    val globusMehrExporteInfo: String
    val globusMehrGueter: String
    val globusMehrPartner: String
    fun globusMoreGroup(g: app.tryfolio.engine.LaenderZusatz.Warengruppe): String
    fun globusMoreGroupInfo(g: app.tryfolio.engine.LaenderZusatz.Warengruppe, jahr: Int): String
    fun globusMorePartnerInfo(land: String, jahr: Int): String
    val globusMehrFeiertagInfo: String
    // [Durchbrueche]
    val dbTitel: String
    val dbInfo: String
    val dbNeu: String // [Durchbrueche 0.70]
    val dbErwartet: String
    val dbEntwicklung: String
    val dbRueckblick: String
    val dbBeschleunigt: String
    val dbKeineNeuen: String
    val dbLog: String
    fun dbNewCount(n: Int): String
    val dbZuletzt: String
    fun dbLastDate(jahr: Int, monat: Int, tag: Int, mitTag: Boolean): String
    val dbNichtGeladen: String
    fun dbKind(art: String): String
    fun dbUntil(jahr: Int): String
    fun dbAsOf(jahr: Int, monat: Int): String
    fun dbRate(faellt: Boolean, monate: Int): String
    fun dbAge(n: Long, einheit: app.tryfolio.engine.Durchbrueche.Einheit): String
    val heatmapOhneBranche: String
    val zeitraumEigener: String
    val zeitraumTitel: String
    val zeitraumStart: String
    val zeitraumEnde: String
    fun metricLabel(m: Metric): String
    fun metricShort(m: Metric): String
    fun watchMetricLabel(m: WatchMetric): String
    val metricTitle: String
    fun typeLabel(t: AssetType): String
    fun inDays(n: Long): String
    val inOneMonth: String
    fun inMonths(n: Long): String
    fun daysAgo(n: Long): String
    fun minutesAgo(n: Long): String
    fun hoursAgo(n: Long): String
    val justNow: String
    fun weekday(d: DayOfWeek): String

    // Trading hours
    fun closedOpensToday(time: String): String
    fun closedOpensOn(weekday: String, time: String): String
    fun shortTradingDay(time: String): String

    // Portfolio overview
    val portfolio: String
    val cash: String
    val openProfile: String
    val brokerage: String
    val securities: String
    val cashAccount: String
    val total: String
    val reloadPrices: String
    val switchMetric: String
    val watchlist: String
    val savingsPlans: String
    val orders: String
    val analytics: String
    val statistics: String
    val investments: String
    val groupStocksEtfs: String
    val noWatchlist: String
    val knockedOut: String
    val available: String
    fun reservedForOrders(amount: String): String
    val deposit: String
    val withdraw: String
    val interest: String
    val transactions: String
    val noTransactions: String
    val since: String

    // Statistics
    val year: String
    val allTime: String
    val categories: String
    fun statNode(id: String): String                 // id like INCOME or EXPENSES
    val netCashflow: String
    val investRate: String
    val noStatistics: String
    fun bookingsCount(n: Int): String
    val averagePerMonth: String

    // Watchlist
    fun entriesCount(n: Int): String
    val sortByName: String
    val sortByChange: String
    val sortByPrice: String
    val add: String
    fun addedOn(date: String): String
    val removeFromWatchlist: String
    val alsWidget: String
    val addToWatchlist: String
    val wllNeu: String
    val wllName: String
    val wllUmbenennen: String
    val wllLoeschenTitel: String
    fun wllDeleteText(name: String): String
    val wllWaehlen: String

    // Search
    val searchPlaceholder: String
    val topMovers: String
    val popular: String
    val stocks: String
    val etfs: String
    val crypto: String
    val indices: String
    val results: String
    val otherVenues: String
    val searching: String
    val searchUnavailable: String
    val noResults: String
    val isinPruefziffer: String
    val isinUnvollstaendig: String
    val clear: String

    // Security page
    val security: String
    val yourPosition: String
    val quantity: String
    val avgPrice: String
    val value: String
    val result: String
    val information: String
    val uebersetzen: String
    val uebersetzenOriginal: String
    val uebersetzenFehler: String
    val rohstoffTitel: String
    val etfTitel: String
    val etfTop: String
    val etfBranchen: String
    fun etfAssetClasses(aktien: String, anleihen: String, bar: String): String
    val etfHinweis: String
    val etfDepotTitel: String
    val etfDepotHinweis: String
    fun commoditySections(schluessel: String, termin: Boolean): List<Pair<String, String>>
    val keyStats: String
    val bid: String
    val ask: String
    val spread: String
    val openPrice: String
    val dayHigh: String
    val dayLow: String
    val prevClose: String
    val high52: String
    val low52: String
    val marketCap: String
    val enterpriseValue: String
    val peRatio: String
    val forwardPe: String
    val eps: String
    val epsZwoelf: String
    val dividendYield: String
    val volume: String
    fun priceIn(ccy: String): String
    val volatility1y: String
    val beta: String
    val isin: String
    val isinCopied: String
    // Explanation of a metric in simple words (tap on the line), null for lines without explanation (since 5.9)
    fun metricExplanation(label: String): String?
    val isinKopieren: String
    val kind: String
    val sector: String
    val industry: String
    val country: String
    val employees: String
    val website: String
    val exchange: String
    val priceAlerts: String
    val derivatives: String
    val news: String
    val events: String
    val financials: String
    val yearly: String
    val quarterly: String
    val insights: String
    val analysts: String
    fun fromEstimates(n: Int): String
    fun targetPrice(price: String): String
    fun toTargetPosition(prozent: String, richtung: Int): String
    val revenue: String
    val ebitda: String
    val netIncome: String
    val grossProfit: String
    val operatingIncome: String
    val savingsPlan: String
    val eventEarnings: String
    val eventExDividend: String
    val eventDividendPayment: String
    val pastEvents: String
    val upcomingEvents: String
    val noEvents: String
    fun epsActualVsEstimate(actual: String, estimate: String): String
    fun epsInsteadOf(actual: String, estimate: String): String
    val description: String
    fun recommendation(key: String): String
    val knockedOutBanner: String
    fun knockedOutSince(date: String, residual: String): String

    // Financials (detail)
    val income: String
    val balance: String
    val cashflow: String
    val margins: String
    val grossMargin: String
    val operatingMargin: String
    val profitMargin: String
    val totalCash: String
    val totalDebt: String
    val freeCashflow: String
    val operatingCashflow: String
    val returnOnEquity: String
    val totalAssets: String
    val totalLiabilities: String
    val equity: String
    val revenueGrowth: String
    val earningsGrowth: String
    val payoutRatio: String
    val dividendPerShare: String
    val priceToBook: String
    val noFinancials: String
    fun reportingCurrency(ccy: String): String
    val epsHistory: String
    val estimate: String
    val actual: String

    // News
    fun newsSource(source: String): String
    val openInBrowser: String
    val showOriginal: String
    val showText: String
    val articleLoading: String
    val articleNoText: String

    // Trading calendar
    val calToggle: String
    fun calRealizedIn(month: String): String
    val calPrevMonth: String
    val calNextMonth: String
    val calWeekdays: List<String>
    val calRealized: String
    val calTrades: String
    fun calWins(n: Int): String
    fun calLosses(n: Int): String
    fun calExpectedAmount(amount: String): String
    val calLegendReceived: String
    val calLegendExpected: String
    val calClosedTrades: String
    val calDayResult: String
    val calFees: String
    val calAfterCosts: String
    val calPositions: String
    val calLegendReview: String
    val calReviewLaedt: String
    val calReviewKeineKurse: String
    val calTradeExpiry: String
    fun calTradeSell(qty: String, price: String): String
    val calDivExpected: String
    fun calDivReceived(qty: String, perShare: String): String

    // Order form
    val overview: String
    val amount: String
    val shares: String
    val everything: String
    val market: String
    val limit: String
    val stop: String
    val trailingStop: String
    val limitPrice: String
    val stopPrice: String
    val trailDistance: String
    val setValue: String
    val validity: String
    fun validityLabel(v: Validity): String
    val enterLimit: String
    val enterStop: String
    val enterTrail: String
    fun corresponds(qty: String): String
    fun correspondsAmount(amount: String): String
    val askPrice: String
    val bidPrice: String
    val inDepot: String
    val notEnoughCash: String
    val notEnoughShares: String
    val notEnoughForFee: String
    val tradeType: String
    fun tradeTypeValue(side: String, type: OrderType): String
    val piecesLabel: String
    val counterValue: String
    val estCounterValue: String
    val fee: String
    val venue: String
    val bestPrice: String
    val productCosts: String
    val derivativeRisk: String
    val cashAfter: String
    val notePlaceholder: String
    val placeOrder: String
    val orderNotExecuted: String
    val initialStop: String

    // Orders
    val noOpenOrders: String
    val doneOrders: String
    val cancelOrder: String
    fun validUntil(ts: String): String
    fun orderStatus(s: OrderStatus): String
    fun trailingInfo(pct: String, stop: String): String
    fun reason(code: String): String

    // Savings plans
    val plan: String
    val plans: String
    fun planCount(n: Int): String
    val interval: String
    fun intervalLabel(i: PlanInterval): String
    val intervalBiweeklyDays: String
    val execution: String
    val startOfMonth: String
    val midOfMonth: String
    fun onDay(d: Int): String
    val savingsRate: String
    val executionDay: String
    val executionDays: String
    val firstExecution: String
    val paymentMethod: String
    val planNote: String
    val create: String
    val managePlan: String
    val status: String
    val paused: String
    val active: String
    val nextExecution: String
    val executions: String
    val investedSoFar: String
    val lastFailure: String
    val changeRate: String
    val changeInterval: String
    val planUhrzeit: String
    val planUhrzeitAendern: String
    val planUhrzeitAuto: String
    val planUhrzeitAutoText: String
    val planUhrzeitHinweis: String
    fun planTimeValue(uhr: String): String
    val resume: String
    val pause: String
    val deletePlanTitle: String
    val noPlans: String
    fun perMonthPlans(amount: String, n: Int): String
    val createPlan: String
    fun nextOn(date: String): String
    fun investedAmount(amount: String): String

    // Price alerts
    val enterTargetPrice: String
    fun alertRises(price: String, pct: String): String
    fun alertFalls(price: String, pct: String): String
    val targetEqualsPrice: String
    val setAlert: String
    val whenRises: String
    val whenFalls: String
    fun setAt(price: String): String
    // Bull or bear market (since 5.9)
    val mpTitel: String
    fun mpGesamt(bullen: Int, alle: Int): String
    fun mpAboveLow(wert: String): String
    fun mpIndex(schluessel: String): String
    fun mpPhase(art: String, korrektur: Boolean, seit: String): String
    fun mp200(wert: String): String
    fun mpDetail(art: String, vomTief: String, golden: Boolean?, kreuzSeit: String?): String
    val mpHinweis: String
    val mpBranchenUsa: String
    val mpBranchenEuropa: String
    val mpBranchenGlobal: String
    val mpBranchenJapan: String
    val mpBranchenKanada: String
    fun mpSectorsBelow(baer: Int, korrektur: Int, alle: Int): String
    // Positioning on the futures markets (CFTC, since 5.8)
    val cotTitel: String
    fun cotMarket(schluessel: String): String
    // AMF short positions (since 5.8)
    val lpTitel: String
    fun lpSum(anteil: String, anzahl: Int): String
    fun lpChange(aenderung: String): String
    val lpKeine: String
    fun lpSince(tag: String): String
    fun lpNote(land: String, stand: String): String
    fun lpHint(land: String): String
    fun lpTotal(anteil: String): String
    // FDA (since 5.9)
    val fdaTitel: String
    val fdaZulassungen: String
    val fdaRueckrufe: String
    fun fdaArt(art: String, vorrang: Boolean): String
    fun fdaApprovalCount(n: Int): String
    fun fdaRecallCount(n: Int): String
    fun fdaMultiple(n: Int): String
    fun fdaPackages(n: Int): String
    val fdaVorrang: String
    fun fdaClassShort(klasse: Int): String?
    fun fdaType(geraet: Boolean): String
    val fdaLaeuft: String
    val fdaBeschreibung: String
    val fdaGrund: String
    val fdaHinweis: String
    // Insiders Sweden (since 5.8)
    fun insiderNote(land: String, stand: String): String
    val euSedi: String
    val euSediLink: String
    fun euArt(art: String): String
    fun euRole(r: String): String
    // Bull and bear case (since 5.7)
    val bbDafuer: String
    val bbDagegen: String
    val bbHinweis: String
    val bbWaage: String
    fun bbLevel(stufe: Int): String
    fun bbBalanceSentence(stufe: Int): String
    val bbGewichtKopf: Pair<String, String>
    val bbGewichte: List<Pair<String, String>>
    val bbMehrfach: String
    fun bbWhy(schluessel: String): String
    fun bbAll(n: Int): String
    val bbAlleAnzeigen: String
    fun bbTopic(thema: String): String
    fun bbMetric(kennzahl: String, w: List<String>): String
    // US insiders (SEC Form 4, since 5.6)
    val vdKaeufe1: String
    val usHinweis: String
    val usOhneKontakt: String
    fun usRole(r: String): String
    fun usHoldingAfter(stueck: String, aenderung: String?): String
    val usBestaendeTitel: String
    fun usShares(stueck: String): String
    fun usHoldingsTotal(wert: String, personen: Int): String
    val usBestaendeHinweis: String
    val zgSecTitel: String
    val zgSecFeld: String
    val zgSecUngueltig: String
    // [0.77] Explainer assistant
    val erkTitel: String
    val erkZweck: String
    val erkPunkte: List<String>
    val erkOpenai: String
    val erkAdresse: String
    val erkAdresseUngueltig: String
    val erkModellname: String
    val erkKnopf: String
    val erkBlatt: String
    val erkNachfrage: String
    val erkSenden: String
    val erkNochmal: String
    val erkSchluessel: String
    val erkLimit: String
    val erkUeberlastet: String
    val erkNetz: String
    val erkLeer: String
    fun explainProviderSays(m: String): String
    // Insider trend (since 5.6)
    val itTitel: String
    fun itLevel(stufe: Int): String
    // One sentence on the level for beginners (since 5.9)
    fun itSentence(stufe: Int): String
    fun itCount(kaeufer: Int, verkaeufer: Int): String
    fun itRole(rolle: Int): String
    fun itRoleLine(rolle: String, kaeufer: Int, verkaeufer: Int): String
    val itCluster: String
    val itClusterKurz: String
    val itHinweis: String
    // Own-account transactions of management and major shareholders from the BaFin databases (since 5.5)
    val copyExecutives: String
    val vdMeistgekauft: String
    val vdMeistverkauft: String
    val vdNeueste: String
    val vdKaeufe: String
    val vdVerkaeufe: String
    val vdLeer: String
    val vdKarteTitel: String
    val kernMeldungen: String
    fun coreBuys(n: Int): String
    fun coreSales(n: Int): String
    fun coreNet(betrag: String): String
    fun coreLargeTrades(n: Int, groesster: String): String
    fun coreHolders(anteil: String): String
    fun coreHoldersBelow(insider: String, anzahl: Int): String
    fun coreBuyRatings(n: Int): String
    fun coreSellRatings(n: Int): String
    fun coreHoldRatings(n: Int): String
    fun coreTrend(prozent: String, einheit: Int): String
    fun coreTrendSources(n: Int): String
    fun corePositions(n: Int): String
    fun corePersons(n: Int): String
    val lpLeerverkaeufer: String
    fun trMetricExpected(n: Int): String
    fun trMetricPosts(n: Int): String
    val trYahooKurz: String
    fun insAsOf(bis: String): String
    fun insGap(von: String, bis: String): String
    val grTitel: String
    val grHinweis: String
    fun vdCount(kaeufe: Int, verkaeufe: Int): String
    fun vdWithoutPrice(n: Int): String
    fun vdSummary(kaeufe: Int, kaufBetrag: String, verkaeufe: Int, verkaufBetrag: String): String
    fun vdKind(art: String): String
    fun vdRole(rolle: String): String
    // Price alerts on the daily movement and notes per security (since 5.4)
    val alertMoveUngueltig: String
    fun notifAlertMoveText(pct: String, price: String): String
    val notiz: String
    val notizHinzufuegen: String
    val exportNotizen: String
    val notizLoeschen: String

    // Transfer
    fun availableAmount(amount: String): String
    val withdrawToReference: String
    val enterAmount: String
    fun availableForWithdrawal(amount: String): String
    val moreThanAvailable: String
    val process: String
    val from: String
    val to: String
    val virtualFunds: String
    val referenceAccount: String
    val arrival: String
    val bankDays: String
    val availableAfter: String
    val feeLabel: String
    val free: String
    val send: String
    val withdrawFailed: String
    val depositBooked: String
    val withdrawalSent: String
    fun depositAvailableNow(amount: String): String
    fun withdrawalArrives(amount: String): String

    // Profile
    val yourProfile: String
    fun practiceSince(date: String): String
    val totalWealth: String
    val activity: String
    val documents: String
    val notSet: String
    val interestOnCash: String
    val interestAuto: String
    fun ecbRate(rate: String, since: String): String
    val ecbNotLoaded: String
    val customRate: String
    val enterRate: String
    val accruedThisMonth: String
    val deposited: String
    val withdrawn: String
    val taxes: String
    val taxOverview: String
    fun allowanceSet(amount: String): String
    val allowanceNotSet: String
    val hideBalances: String
    val shakeToHide: String
    val trading: String
    val spreadStocks: String
    val spreadDerivatives: String
    val spreadHint: String
    val appearance: String
    val appearanceSystem: String
    val appearanceLight: String
    val appearanceDark: String
    val appearanceSepia: String
    val logos: String
    val logosFarbig: String
    val logosSchwarzWeiss: String
    val logoForm: String
    val logoRund: String
    val logoEckig: String
    val logoHintergrund: String
    val hintergrundBehalten: String
    val hintergrundEntfernen: String
    val trennlinien: String
    val trennAn: String
    val trennAus: String
    fun sampleName(k: Int): String
    val language: String
    val languageGerman: String
    val languageEnglish: String
    val coloredChart: String
    val esDesign: String
    val esNeutral: String
    val esWichtigKategorie: String
    fun esSubtitle(design: String, logosFarbig: Boolean, rund: Boolean): String
    val notifications: String
    val refreshEvery: String
    fun everySeconds(n: Int): String
    val statusLimited: String
    val statusConnected: String
    val refreshNow: String
    val exportPortfolio: String
    val importPortfolio: String
    val aboutTitle: String
    val kaffeeTitel: String
    val aboutText: String
    val version: String
    val resetDepot: String
    val resetTitle: String
    fun resetText(amount: String): String
    val reset: String
    val personalData: String
    val firstName: String
    val exportTitle: String
    fun exportDone(kb: Int): String
    val exportFailed: String
    val importFailedTitle: String
    val importNotReadable: String
    fun importError(code: String, extra: Int): String
    val importTitle: String
    fun exportedAt(ts: String): String
    val knowledge: String
    // Windows and Linux: finance knowledge opens in the browser.
    val knowledgeInBrowser: String
    val knowledgeOpenAgain: String
    fun knowledgeBrowserFailed(url: String): String
    val knowledgeOeffnenIn: String
    val knowledgeImBrowser: String
    val knowledgeInApp: String
    val knowledgeInAppOffen: String
    val knowledgeInAppNochmal: String
    fun knowledgeBausteinAngebot(mb: Int): String

    // Taxes
    val allowanceTitle: String
    val allowanceSingle: String
    val allowanceJoint: String
    val allowanceNotSetTitle: String
    fun allowanceUsed(used: String, year: Int, free: String): String
    val activate: String
    val manage: String
    fun taxOverviewYear(year: Int): String
    val taxRate: String
    fun taxRateValue(pct: String): String
    fun taxValuesEstimated(jahr: Int, mit: Int): String
    val taxWithheld: String
    val realizedStockGains: String
    val otherIncome: String
    val lossPotStocks: String
    val lossPotGeneral: String
    val privateGains: String
    val taxNote: String
    val taxData: String
    val taxId: String
    val editTaxId: String
    val churchTax: String
    val notModelled: String
    fun taxCertificate(year: Int): String

    // Activity and bookings
    val filterTrade: String
    val filterIncome: String
    val noActivity: String
    fun txLabel(t: TxType): String
    val toSecurity: String
    val showDocument: String
    fun txTitle(tag: String, storedTitle: String): String
    fun txSubtitle(tag: String, via: String, qty: String, price: String, realized: String, extra: String, stored: String): String

    // Documents
    val taxSection: String
    val statements: String
    val settlements: String
    fun taxCertificateTitle(year: Int): String
    fun statementTitle(month: String): String
    val noBookings: String
    fun docTitle(t: TxType): String
    val docCustomer: String
    val docDate: String
    val docNumber: String
    val docTradeType: String
    val docSymbol: String
    val docExecutionPrice: String
    val docMarketValue: String
    val docRealized: String
    val docTax: String
    val docVenueValue: String
    val docDebit: String
    val docCredit: String
    val docDividendPerShare: String
    val docGross: String
    fun docUntil(date: String): String
    val docInterestGross: String
    val docRefundPerPiece: String
    val docRecipient: String
    val docOpening: String
    val docClosing: String
    val docTaxYear: String
    val docRealizedGains: String
    val docDividendsGross: String
    val docAllowanceUsed: String
    val docLossPotStocks: String
    val docLossPotGeneral: String
    val docTaxWithheld: String
    val docDisclaimer: String
    val docPracticeLine: String
    val docNoTaxEffect: String

    // Setup and PIN
    fun stepOf(n: Int, total: Int): String
    val welcome: String
    val welcomeText: String
    val startCapital: String
    val startCapitalText: String
    val letsGo: String

    // Tools on the security page
    val toolsTitle: String
    fun toolTitle(key: String): String
    fun toolSubtitle(key: String): String
    fun toolYears(n: Int): String
    // After prepositions with the dative (nach 10 Jahren); in English the same as toolYears
    fun toolYearsDative(n: Int): String
    // Short form for period bars („10J“), so that every choice fits in one line
    fun toolYearsShort(n: Int): String
    val toolMax: String
    val toolMonthly: String
    val toolLoading: String
    val toolNoData: String
    fun toolBoughtOn(date: String, price: String): String
    val toolPerYear: String
    val toolWorldEtfShort: String
    val toolNoCosts: String
    val toolWorldNote: String
    val toolInvested: String
    val toolExecutions: String
    val toolAverageCost: String
    val toolPerYearMoneyWeighted: String
    val toolVolatility: String
    val toolDrawdownPeriod: String
    fun toolDrawdownRange(from: String, to: String): String
    val toolRecovered: String
    val toolNotRecovered: String
    val toolWorstDay: String
    val toolBestDay: String
    val toolUpDays: String
    val toolRiskNote: String
    val toolDividendGrowth: String
    val toolShares: String
    val toolGrowth: String
    val toolExitPe: String
    val toolRequired: String
    val toolEpsNow: String
    val toolPeNow: String
    fun toolEpsIn(n: Int): String
    fun toolPriceIn(n: Int): String
    val toolFairToday: String
    val toolCurrentPrice: String
    fun toolAbove(pct: String): String
    fun toolBelow(pct: String): String
    val toolImpliedReturn: String
    val toolFairNote: String
    val toolRiskPerTrade: String
    val toolStopDistance: String
    val toolDepotValue: String
    val toolStopPrice: String
    val toolLossPerUnit: String
    val toolMaxLoss: String
    val toolCapital: String
    val toolDepotShare: String
    val toolPositionNote: String
    val toolSellShare: String
    val toolSellPrice: String
    val toolProceeds: String
    val toolRealized: String
    val toolSellNote: String

    // Import position
    val importPosition: String
    val importIntro: String
    val importSearchHint: String
    val importDate: String
    val importPrice: String
    fun importCloseOn(date: String, price: String): String
    val importUseClose: String
    val importNoClose: String
    val importCostBasis: String
    val importValueToday: String
    val importResult: String
    val importConfirm: String
    fun importDone(qty: String, name: String): String
    val importDividendNote: String
    val transferredIn: String
    val docTransferIn: String
    val docNoCashFlow: String
    val noHistory: String

    // Analytics
    val assets: String
    val positions: String
    val breakdown: String
    val sortTotal: String
    val sortName: String
    val keyFigures: String
    val resultSinceBuy: String
    val maxDrawdown: String
    fun maxDrawdownAb(datum: String): String
    val largestPosition: String
    val assetClasses: String
    fun assetClass(key: String): String

    // Tools in Analytics
    fun ptTitle(key: String): String
    fun ptSubtitle(key: String): String
    val wzGruppeDepot: String
    val wzGruppePlanen: String
    val wzGruppeFinden: String
    val ptCheckRules: String
    val ptCheckRulesSub: String
    fun ptBenchName(key: String): String
    val ptYourDepot: String
    val ptTimeWeightedHint: String
    val ptInvested: String
    val ptDepotToday: String
    val ptDepotTodayHint: String
    fun ptWith(name: String): String
    val ptDifference: String
    val ptPerYear: String
    fun ptNoPricesBefore(name: String, date: String): String
    val ptSameMoneyNote: String
    fun ptCashNote(rate: String): String
    fun ptSingleTitle(name: String): String
    val ptNoPurchases: String
    val ptNoPositions: String
    val ptStartValue: String
    fun ptStartSecurities(v: String): String
    fun ptStartTotal(v: String): String
    val ptStartZero: String
    val ptStartEigen: String
    val ptMonthlySaving: String
    val ptHorizon: String
    val ptRaise: String
    fun ptRealTerms(infl: String): String
    val ptTarget: String
    val ptMedian: String
    val ptWeak: String
    val ptStrong: String
    val ptPaidIn: String
    val ptGrowth: String
    fun ptTargetChance(pct: String): String
    fun ptTargetReached(amount: String): String
    val ptTargetMedian: String
    fun ptTargetWhen(years: Int): String
    val ptTargetNever: String
    fun ptInYears(n: Int): String
    val ptBandLabel: String
    val ptWealthNote: String
    val ptNoStart: String
    fun ptCrashName(key: String): String
    val ptReference: String
    fun ptDuration(days: Long): String
    fun ptDurationShort(days: Long): String
    val ptCrashVerlust: String
    val ptCrashAmStaerksten: String
    val ptCrashErholung: String
    val ptCrashErholungOffen: String
    fun ptEstimated(n: Int, total: Int): String
    val ptCustomScenario: String
    val ptMarketFalls: String
    val ptEstimatedDepot: String
    val ptCrashNote: String
    val ptCrashMein: String
    val ptCrashTest: String
    val ptTestSuche: String
    val ptTestUebernehmen: String
    val ptTestLeer: String
    val ptTestBetrag: String
    val ptTestEntfernen: String
    val ptTestSumme: String

    // [0.75] Tools: connection, beta guide value, other people's portfolios, position size, finder, dependencies
    val ohneVerbindung: String
    val erneutVersuchen: String
    fun ptBetaEstimate(n: Int, total: Int): String
    fun ptVarNoteHoldings(anzahl: Int, schwankung: String): String
    val ptDivBrutto: String
    val ptDivPerMonthBrutto: String
    val ptDivNoteBrutto: String
    fun toolOneShareTooMany(jeStueck: String, erlaubt: String): String
    val afOhneAntwort: String
    val abhAbgelaufen: String
    fun abhExpiredNote(datum: String): String
    val ptCrashInfoTitel: String
    val ptCrashInfo: String
    val ptFxTitel: String
    val ptFxInfo: String
    fun ptFxRises(waehrung: String): String
    fun ptFxFalls(waehrung: String): String
    val ptFxUm: String
    val ptFxFremd: String
    fun ptFxLine(anteil: String): String
    fun ptFxNone(waehrung: String): String
    val szTitel: String
    val szInfo: String
    fun szName(key: String, schock: String): String
    fun szPoints(n: Int): String
    val szEreignisse: String
    val szEigenerWert: String
    fun szEvent(key: String): String
    fun szRange(a: String, b: String): String
    fun szEvidenced(anteil: String): String
    val szKeinBeleg: String
    val szNichtBerechenbar: String
    fun szAffects(anteil: String): String
    val szKeinTreffer: String
    val szKeineBelegten: String
    val szGroessteBeitraege: String
    val szBetroffenePositionen: String
    fun szShare(anteil: String): String
    fun szNeeds(rohstoffe: String): String
    fun szProgress(erledigt: Int, gesamt: Int): String
    fun szDerivatives(anteil: String): String
    fun szDirection(richtung: Int): String
    fun szDollarShare(anteil: String): String
    val ptDivExpected: String
    val ptDivPerMonth: String
    val ptDivYield: String
    val ptDivYieldOnCost: String
    val ptDivReceived: String
    val ptDivNext: String
    val ptDivTop: String
    fun ptDivTimes(n: Int): String
    val ptDivNone: String
    val ptDivNote: String
    val ptTop3: String
    val ptEffective: String
    fun ptEffectiveValue(n: String): String
    // [0.72] Cluster risk, countries against world GDP, volatility risk, savings plan review
    val ptTop10: String
    val ptHhi: String
    val ptHhiHint: String
    val ptCountriesBip: String
    val ptCountriesBipNote: String
    val ptOhneLand: String
    val ptOhneBip: String
    val ptVarTitle: String
    fun ptVar(niveau: String): String
    fun ptEs(niveau: String): String
    val ptVarHint: String
    val ptEsHint: String
    fun ptVarNote(anzahl: Int, schwankung: String?): String
    val ptSparAnlage: String
    val ptSparSeit: String
    val ptSparValue: String
    fun ptSparMonths(n: Int, name: String, seit: String): String
    val ptSparIrr: String
    val ptSparLump: String
    val ptSparLumpHint: String
    fun ptSavingsVsLumpPlan(euro: String): String
    fun ptSavingsVsLumpOnce(euro: String): String
    val ptSparKeineDaten: String
    val ptSparNote: String
    val ptCurrencies: String
    fun ptGroup(key: String): String
    val ptCorrelation: String
    val ptAverage: String
    val ptCorrelationNote: String
    val ptEtfCosts: String
    val ptDiversificationNote: String
    val ptModeRebalance: String
    val ptModeBuyOnly: String
    val ptNewMoney: String
    fun ptCash(v: String): String
    val ptEqualWeights: String
    val ptCurrentWeights: String
    val katJeWert: String
    val katJeKategorie: String
    val katOhne: String
    val katEine: String
    val katTitel: String
    val katBearbeiten: String
    val katNeu: String
    val katName: String
    val katZiel: String
    val katSumme: String
    val katPositionen: String
    val ptSaveTargets: String
    val ptSavedTargets: String
    val divTitel: String
    val divGleich: String
    val divRisiko: String
    val divLaenderBip: String
    val divBranchen: String
    fun divAtMost(prozent: Int): String
    val divLaedt: String
    val divKeineDaten: String
    val ptTargetWeights: String
    fun ptBuyAmount(v: String): String
    fun ptSellAmount(v: String): String
    val ptOnTarget: String
    val ptBuys: String
    val ptSells: String
    fun ptOrdersFees(n: Int, fee: String): String
    val ptTaxEstimate: String
    val ptDeviation: String
    val ptNeedTwo: String
    val ptOthers: String
    fun ptFromTo(a: String, b: String): String

    // Derivatives
    val knockOuts: String
    val warrants: String
    val factors: String
    val call: String
    val put: String
    val long: String
    val short: String
    val strikePrice: String
    val maturity: String
    val issuer: String
    val ecbAbbrev: String
    val leverage: String
    val factor: String
    val delta: String
    val knockOut: String
    val ratio: String
    val product: String
    val allLeverages: String
    val allFactors: String
    val customLeverage: String
    val leverageOwn: String
    val noProductForFilter: String
    val noPriceForProduct: String
    fun productKind(kind: String): String        // TURBO, WARRANT or FACTOR
    fun distance(pct: String): String
    fun resultsCount(n: Int): String
    val minStrike: String
    val maxStrike: String
    val startDateFilter: String
    val endDateFilter: String
    val strategy: String
    val productInfo: String
    val underlying: String
    val underlyingPrice: String
    val distanceToBarrier: String
    val remainingDays: String
    fun days(n: Long): String
    val impliedVol: String
    val intrinsicValue: String
    val timeValue: String
    val premium: String
    val breakEven: String
    val sensitivities: String
    val gamma: String
    val vega: String
    val theta: String
    val currency: String
    val referencePrice: String
    val riskKnockout: String
    val riskFactor: String
    val riskWarrant: String
    val modelledHistory: String
    val noFactorHistory: String
    val productUnavailable: String
    fun leverageValue(v: String): String
    val derivative: String
    val deltaFilter: String

    // Errors and messages
    fun error(code: String, extra: String): String
    fun buyDone(qty: String, price: String): String
    fun sellDone(qty: String, price: String): String
    val refreshFirst: String
    val marketClosedOrders: String
    val limitPlaced: String
    val stopPlaced: String
    val trailingPlaced: String
    val orderCancelled: String
    fun depositedToast(amount: String): String
    fun withdrawnToast(amount: String): String
    val invalidAmount: String
    val invalidPlan: String
    val planCreated: String
    val planPaused: String
    val planResumed: String
    val planChanged: String
    val planDeleted: String
    val invalidPrice: String
    val alertSet: String
    val accountReset: String
    val depotImported: String
    val watchAdded: String
    val watchRemoved: String

    // Notifications
    fun notifDividendText(name: String, amount: String): String
    val notifInterest: String
    fun notifInterestText(amount: String): String
    fun notifKnockoutText(name: String): String
    val notifKnockoutSettled: String
    fun notifKnockoutSettledText(name: String, amount: String): String
    fun notifExpiryText(name: String, amount: String): String
    fun notifAlert(name: String): String
    fun notifAlertText(price: String, target: String): String
    val notifPlanFailed: String
    fun notifPlanFailedText(name: String): String
    val notifPlanDone: String
    fun notifPlanDoneText(name: String, amount: String): String
    val notifOrder: String
    fun notifOrderText(side: String, qty: String, name: String, price: String): String
    val channelTrades: String
    val channelCash: String
    val channelUpdates: String
    val profilEinstellungen: String
    val profilSicherheit: String
    val profilDaten: String
    val profilErweitert: String
    // Daily review
    val rbTitel: String
    fun rbProfil(anzahl: Int, an: Boolean): String
    val rbSchalter: String
    val rbLeer: String
    val rbJetzt: String
    val rbJetztLaeuft: String
    val rbJetztFehler: String
    fun rbWoche(von: String, bis: String): String
    val rbWocheUeberblick: String
    val rbMarkt: String
    val rbBewegungen: String
    val rbNachrichten: String
    fun rbWahrscheinlich(titel: String, quelle: String): String
    fun rbWahrscheinlichKurz(titel: String): String
    fun rbMitMarkt(markt: String, aenderung: String): String
    val rbOhneGrund: String
    val rbKeinDepot: String
    val rbKeineBewegung: String
    val rbKeineNachrichten: String
    val rbVorlaeufig: String
    val rbVorlaeufigAlt: String
    val rbNachtraeglich: String
    val rbHinweis: String
    fun rbMitteilungTitel(datum: String): String
    fun rbWochenTitel(von: String, bis: String): String
    fun rbFazitTon(stufe: Int, woche: Boolean): String
    fun rbFazitDepot(ton: String, hoch: Boolean, prozent: String, betrag: String): String
    fun rbFazitVergleich(markt: String, punkte: String, lage: Int): String
    fun rbFazitBeweger(name: String, prozent: String): String
    fun rbFazitMarkt(markt: String, prozent: String, lage: Int, woche: Boolean): String
    fun rbFazitBranchen(beste: String, bp: String, schwaechste: String, sp: String): String
    val rbStaerkste: String
    val rbSchwaechste: String
    val rbGewinner: String
    val rbVerlierer: String
    val rbMerkliste: String
    val rbAufgeklappt: String
    val rbZugeklappt: String
    fun newsNotifMany(n: Int): String
    fun newsNotifyOption(stufe: String): String
    fun newsNotifyOptionHint(stufe: String): String
    val awTitle: String
    val awLoading: String
    val awNone: String
    fun awHorizon(tage: Int): String
    val awFrequency: String
    val awPerMonth: String
    val awTypical: String
    val awBuyShare: String
    val awUnusual: String
    val awBeforeMoves: String
    fun dcSummary(gut: Int, von: Int): String
    fun dcTitle(regel: String): String
    fun dcValue(regel: String, anteil: String, name: String, anzahl: Int): String
    fun dcExplain(regel: String): String
    val terTeurerTitel: String
    val etfTdHinweis: String
    val etfTdLink: String
    fun terPricierText(name: String, alt: String, neu: String): String
    fun dcSingleStocks(anzahl: Int): String
    val dcTeuersten: String
    val dcNote: String
    fun copyPaperRead(meldungen: Int, unlesbar: Int): String
    val derivInvestorIntro: String
    val derivStructured: String
    val derivOther: String
    // Strike price in US dollars; preis only the number.
    fun derivStrike(preis: String): String
    fun derivExpiry(datum: String): String
    fun derivContracts(anzahl: String): String
    val ctcDays: String
    fun ctcApprox(betrag: String): String
    fun ctcCountApprox(anzahl: String, betrag: String): String
    fun ctcReported(datum: String): String
    val ctcEmpty: String
    val ctcHint: String
    val updNotifTitle: String
    fun updNotifText(fassung: String): String
    fun updRowTitle(fassung: String): String
    fun staleTitle(monate: Int): String
    val altText: String
    fun staleLine(monate: Int): String

    // Quick guide
    val guideTitle: String
    // Portfolio Performance as a tool
    fun ppfPeriod(key: String): String
    val ppfTtwror: String
    fun ppfFromTo(von: String, bis: String): String
    val ppfTtwrorJahr: String
    val ppfUnterJahr: String
    val ppfIzf: String
    val ppfIzfZeitraum: String
    val ppfIzfHinweis: String
    val ppfAbsolut: String
    val ppfMaxRueckgang: String
    val ppfNurWertpapiere: String
    val ppfNurWertpapiereHinweis: String
    val ppfBilanz: String
    val ppfLetzterTag: String
    val ppfRisiko: String
    val ppfRueckgangDauer: String
    val ppfRueckgangDauerHinweis: String
    fun ppfDays(n: Long): String
    val ppfSemivolatilitaet: String
    val ppfSemivolatilitaetHinweis: String
    val ppfHoch: String
    val rdUnterwasser: String
    val rdUnterwasserInfo: String
    val rdLeerUnterwasser: String
    val rdVerteilung: String
    val rdVerteilungInfo: String
    val rdLeerVerteilung: String
    fun rdDays(n: Int): String
    fun rdClass(von: String, bis: String, n: Int, anteil: String): String
    fun rdClassUpTo(bis: String, n: Int, anteil: String): String
    fun rdClassFrom(von: String, n: Int, anteil: String): String
    val rdRollierend: String
    val rdRollierendInfo: String
    val rdRoll12: String
    val rdRoll60: String
    val rdLeerRoll12: String
    val rdLeerRoll60: String
    fun ppfValueOn(datum: String): String
    val ppfEinlagen: String
    val ppfEntnahmen: String
    val ppfKursgewinne: String
    fun ppfRealized(betrag: String): String
    val ppfDividenden: String
    val ppfZinsen: String
    val ppfMonate: String
    val wbTitel: String
    val wbInfo: String
    val wbUnrealisiert: String
    val wbOhneWertpapier: String
    val wbIzf: String
    val wbTtwror: String
    val ppfHinweis: String
    val guideAllesTitel: String
    val guideAllesText: String
    // What the app can do, by area (title to text); widgets, bildschutz: they exist on this platform.
    fun guideFeatures(widgets: Boolean, bildschutz: Boolean): List<Pair<String, String>>
    val guideSkip: String
    val guideMeldungenTitel: String
    val guideMeldungenText: String
    val guideMeldungenLaden: String
    fun guideFilingsLoading(gelesen: Int, gesamt: Int): String
    fun guideFilingsDone(gesamt: Int): String
    // Transcripts via file import (instructions and sheet of a quarter): sizes come preformatted
    val transkriptKopf: String
    val transkriptText: String
    val transkriptLink: String
    val transkriptImportieren: String
    val transkriptAbbrechen: String
    val transkriptDateiLoeschbar: String
    fun transcriptLoading(gelesen: String, gesamt: String): String
    fun transcriptAvailable(stand: String, groesse: String): String
    val transkriptLoeschen: String
    val transkriptFehlerKompression: String
    val transkriptLaeuft: String
    val transkriptFalscheDatei: String
    fun transcriptDone(werte: Int, transkripte: Int): String
    val transkriptFehlerPaket: String
    val transkriptFehlerSpeicher: String
    // Per page title and text, in the order of the images.
    val guidePages: List<Pair<String, String>>
    // Windows and Linux: operation with mouse and keyboard instead of swiping.
    val guidePagesDesktop: List<Pair<String, String>>

    // Discover (search)
    val bestPerformers: String
    val worstPerformers: String
    val ipos: String
    val upcoming: String
    val completed: String
    fun ipoCardTitle(name: String): String
    fun ipoListed(date: String): String
    fun ipoSinceIssue(pct: String): String
    fun ipoAsOf(date: String): String
    val filterTitle: String
    fun resultCount(n: Int): String
    val industries: String
    val countries: String
    val regions: String
    val assetClass: String
    val resetFilters: String
    val filterSearchPlaceholder: String
    val noFilterResults: String
    fun industryName(key: String): String
    fun industryShort(key: String): String           // short form for the heatmap
    fun regionShort(key: String): String
    fun regionName(key: String): String
    fun assetClassName(key: String): String          // INDEX, AKTIE, ROHSTOFF, WAEHRUNG, KRYPTO or ANDERE
    fun countryLabel(iso: String): String

    fun koRefundOn(date: String): String              // Portfolio list, below the loss
    fun koAutoSettle(date: String): String            // Automatic removal from the books after two days
    val settleNow: String
    fun settledNow(amount: String): String
    fun firstAddedOn(date: String): String

    // News
    fun newsCategory(k: app.tryfolio.market.Rss.Kategorie): String
    fun newsProvider(a: app.tryfolio.market.Rss.Anbieter): String
    val newsLoading: String
    val newsEmpty: String
    val newsDepotLeer: String
    val newsDepotStufen: String
    val newsEmptySearch: String
    val newsYesterday: String
    val newsSearchHint: String
    val newsSearch: String
    val newsSources: String
    val newsSourcesHint: String
    val newsOwnFeeds: String
    val newsFeedUrl: String
    val newsFeedChecking: String
    val newsRemove: String
    val newsSave: String
    val newsUnsave: String
    val newsEmptySaved: String

    // Translation tables
    fun sectorName(key: String): String
    fun countryName(key: String): String

    // Copytrading
    val copyMillion: String
    val copyTitle: String
    val copyCongress: String
    val copySenate: String
    val copyGovernment: String
    val copySenators: String
    val copySenateNote: String
    val copySenatorOf: String
    val copyGovIntro: String
    fun copyGovNote(stand: String): String
    val copyPresident: String
    val copyVicePresident: String
    fun copyAmtBis(amt: String, bis: String): String
    fun copyVanceNote(stichtag: String): String
    val copyFilingsAll: String
    val copyTypeMuniBond: String
    fun copyTradesCount(n: Int): String
    fun copyHoldingsAsOf(date: String): String
    val copyWhoTitle: String
    val copyWhoNone: String
    val copyTendBuy: String
    val copyTendSell: String
    val copyTendMixed: String
    fun copyWhoHouseOpen(offen: Int, gesamt: Int): String
    val copyWhoHouseLoad: String
    fun copyWhoHouseReading(fertig: Int, gesamt: Int): String
    fun copyWhoShare(pct: String): String
    fun copyWhoTrades(kaeufe: Int, verkaeufe: Int): String
    val copyWhoMixed: String
    fun copyWhoShares(stichtag: String, veraenderung: String, bestand: String, wert: String): String
    fun copyWhoSharesNew(stichtag: String, bestand: String, wert: String): String
    fun copyWhoSharesGone(stichtag: String, vorher: String): String
    fun copyWhoAll(n: Int): String
    val copyWhoWeniger: String
    val copyWhoHolds: String
    val copyWhoNewPos: String
    val copyWhoIncreased: String
    val copyWhoReduced: String
    val copyWhoSoldOut: String
    val copyWhoUnchanged: String
    val copyPhotoCongress: String
    val copyBellOn: String
    val copyBellOff: String
    fun copyBellOnToast(name: String): String
    fun copyBellOffToast(name: String): String
    val copyBellNotificationsOff: String
    val copyBellsTitle: String
    fun copyBellsSubtitle(n: Int): String
    val copyBellsAdd: String
    val copyBellHouse: String
    val copyBellSenate: String
    val copyBellGovernment: String
    val copyBellInvestor: String
    // Import of register data (since 5.9)
    val imTitel: String
    val imUntertitel: String
    fun imInsider(n: Int, land: String): String
    fun imShort(n: Int, land: String): String
    val imPdf: String
    val imUnbekannt: String
    // Lobbying in Europe (since 5.9)
    val lwTitel: String
    val lwHinweis: String
    fun lwRegister(l: String): String
    fun lwRange(von: String, bis: String): String
    fun lwFrom(von: String): String
    fun lwYearRange(von: String, bis: String): String
    fun lwFte(n: String): String
    fun lwActivities(n: Int): String
    fun lwTopics(t: String): String
    val lwEintrag: String
    // New filings at the OGE (since 5.9): notification, note on the person's page and link
    fun copyNotifOge(n: Int): String
    val importPortfolioJson: String
    val exportPortfolioJson: String
    val importChoice: String
    val importMerge: String
    val importReplace: String
    val depotMerged: String
    fun copyPhotoCredit(autor: String, lizenz: String): String
    val copyPhotosCommons: String
    val copyInvestors: String
    val copyStrategies: String
    val copyCongressIntro: String
    val copySearchMember: String
    val copyLoading: String
    val copyUnavailable: String
    fun copyBundled(day: String): String
    val copyLatestTrades: String
    val copyMembers: String
    fun copyFilings(n: Int): String
    fun copyLast(date: String): String
    val copyCongressNote: String
    val copyFollowing: String
    val copySell: String
    val copyPartialSale: String
    val copyExchange: String
    val copyTypeOption: String
    val copyTypeGovBond: String
    val copyTypeCorpBond: String
    val copyTypeFund: String
    fun copyOver(v: String): String
    fun copyHouseOf(district: String): String
    val copyFilings12m: String
    val copyBuysEst: String
    val copySalesEst: String
    val copyReplicate: String
    val copyMostTraded: String
    fun copyBuySellEst(buy: String, sell: String, n: Int): String
    val copyAllTrades: String
    fun copyFiledOn(date: String): String
    fun copyPaper(n: Int, dates: String): String
    val copyNoFilings: String
    fun copyNote(name: String): String
    val copyFollow: String
    val copyUnfollow: String
    val copyInvestorsIntro: String
    fun copyInvestorLine(date: String, n: String, value: String): String
    val copyInvestorsNote: String
    val copy13fSuche: String
    val copy13fEigene: String
    val copy13fNichts: String
    val copy13fFehler: String
    val copy13fOhneKontakt: String
    fun copyNewer13f(asOf: String, filed: String, shown: String): String
    val copyAsOf: String
    val copyFiled: String
    val copyHoldings: String
    val copySoldOut: String
    val copyCall: String
    val copyPut: String
    val copyNew: String
    fun copyIncreased(pct: String): String
    fun copyReduced(pct: String): String
    val copySold: String
    val copyStrategiesIntro: String
    val copyDefensive: String
    val copyBalanced: String
    val copyOffensive: String
    val copyStrategiesNote: String
    val copyAllocation: String
    val copyHistory: String
    val copyNoHistory: String
    fun copyRange(from: String, to: String): String
    val copyMaxDrawdown: String
    val copyYears: String
    val copyAsPlans: String
    fun copyReplicateTitle(name: String): String
    val copyReplicateHint: String
    fun copyCash(v: String): String
    val copyCount: String
    val copyNothingToCopy: String
    fun copyFees(n: Int, v: String): String
    val copyWorking: String
    val copyReplicateNow: String
    fun copyPlansTitle(name: String): String
    val copyPlansHint: String
    fun copyPlansMin(betrag: String): String
    val copyMonthly: String
    val copyPlanDay: String
    val copyPlansCreate: String
    fun copyDone(bought: Int, orders: Int): String
    fun copyPlansDone(n: Int): String
    fun copyNotifTitle(name: String): String
    fun copyNotifTrades(n: Int, list: String): String
    val copyNotifPaper: String
    fun copyNotif13f(asOf: String, filed: String): String

    // Display in US dollars
    val switchCurrency: String
    val usdUnavailable: String
    val regLandTitel: String
    val regLandText: String
    val regVorschlag: String
    val regAndere: String
    val regWaehrungTitel: String
    val regWaehrungText: String
    fun currencyDisplayName(code: String): String
    val regZeitenTitel: String
    val regZeitenText: String
    fun regHoursCountry(land: String): String
    fun regHoursCountryHint(boerse: String, zeiten: String, deutschland: Boolean): String
    val regZeitenEigene: String
    val regZeitenImmer: String
    fun regFromTo(von: String, bis: String): String
    val regionTitel: String
    val regAnzeige: String
    val regAnzeigeHint: String
    fun regKnowledgeUs(n: Int): String
    fun fxRate(von: String, nach: String, kurs: String): String
    fun tradingHoursFor(aktien: String?, derivate: String?, wochenende: Boolean, ortszeit: Boolean): String
    val rrTitel: String
    val rrLaedt: String
    val rrKeine: String
    val rrLaengster: String
    fun rrDuration(tage: Long): String
    val rrLaeuft: String
    fun rrBeta(index: String): String
    fun rrCorrelation(index: String): String
    fun rrNote(ab: String, index: String?, beta: String?): String
    val trendsTitel: String
    val trBranchenHinweis: String
    val trReddit: String
    val trRedditHinweis: String
    val trFilterDeutsch: String
    val sbTitel: String
    val sbKrypto: String
    val sbCnn: String
    val sbAaii: String
    fun sbAaiiMore(bullen: String, neutral: String, baeren: String, datum: String): String
    val sbPutCall: String
    fun sbPutCallMore(wert: String): String
    fun wqPcLine(gesamt: String?, index: String?, tag: String): String
    val sbWsb: String
    fun sbLevel(stufe: Int): String
    fun sbPart(schluessel: String): String
    val sbVortag: String
    val sbWoche: String
    val sbMonat: String
    val sbWsbSteigend: String
    val sbWsbFallend: String
    val sbHinweis: String
    fun sbTile(schluessel: String): String
    fun sbProvider(schluessel: String): String
    val fwTitel: String
    fun fwSummary(rot: Int, gelb: Int, n: Int): String
    fun fwName(schluessel: String): String
    fun fwSituation(schluessel: String, ampel: Int): String
    fun fwExplanation(schluessel: String): String
    fun blsNote(datum: String): String
    val b13107Titel: String
    val b13107Text: String
    val b13107Ok: String
    val b13107Zurueck: String
    val fwPunkte: String
    val fwHinweis: String
    val wrTitel: String
    val wrUntertitel: String
    val wrInfo: String
    val wrFest: String
    fun wrIndex(id: String): String
    fun wrSign(id: String): String
    val wrZeitleiste: String
    val wrRueckgaenge: String
    val wrLegende: String
    fun wrEvent(hoch: String, tief: String, tiefe: String, monate: Int): String
    val wrKetteTitel: String
    val wrKeineKette: String
    val wrTabelle: String
    fun wrLine(treffer: Int, von: Int, fehl: Int, vorlauf: Int?): String
    fun wrToday(stand: Int): String
    val wrKurve: String
    val wrFolgen: String
    val wrHalten: String
    val wrBefolgen: String
    val wrWechsel: String
    val wrKosten: String
    val wrKurveOffen: String
    fun wrSentence(treffer: Int, von: Int, fehl: Int, phasen: Int, spanneVon: Int, spanneBis: Int, zeit: Int): String
    val wrFehlendTitel: String
    fun wrMissing(ids: String): String
    fun wrShortLine(treffer: Int, von: Int, fehl: Int): String
    fun wrSignNote(id: String, ersatz: Boolean, revidiert: Boolean, eigeneRegel: Boolean): String
    fun wrAsOf(stand: String, bis: String): String
    val wrBeleg: String
    fun redditAlertTitle(name: String): String
    fun redditAlertText(jetzt: Int, vorher: Int): String
    val trRedditDeHinweis: String
    fun trRedditDeCoverage(stunden: Int): String
    fun trRedditDeMissing(subs: String): String
    val trRedditBeitraege: String
    fun trRedditCount(n: Int): String
    fun trRedditCountAtLeast(n: Int): String
    fun trRedditSentiment(steigend: Int, fallend: Int, offen: Int): String
    fun trRedditScore(punkte: Int, kommentare: Int): String
    val trRedditKeine: String
    val trLaedt: String
    val trMehr: String
    fun trRank(rang: Int, ticker: String): String
    fun trMentions(n: Int): String
    val trYahoo: String
    val trWiki: String
    fun trWikiPerDay(n: String): String
    fun trRedditPeriod(tage: Int): String
    fun trPeak(datum: String): String
    fun trPeakWeek(datum: String): String
    fun trHistorySince(datum: String?): String
    val trErwaehnungenKurz: String
    val trWertHeuteNicht: String
    val trWertYahooText: String
    // Orders and import
    val orderGeaendert: String
    val orderAendern: String
    val orderAendernSpeichern: String
    fun trImportTitle(quelle: String): String
    val trImportLaedt: String
    fun trImportPeriod(von: String, bis: String, zeilen: Int): String
    fun trImportWithoutPrice(liste: String): String
    fun trImportWithoutBuy(liste: String): String
    fun trImportUnparsed(n: Int, beispiele: String): String
    fun trImportPdfPending(n: Int): String
    fun trImportExchangeRate(n: Int): String
    fun trImportKnown(bekannt: Int, gesamt: Int): String
    fun trImportOverLimit(n: Int, max: Int): String
    fun trImportUnchecked(quelle: String): String
    fun trImportNegativeBalance(betrag: String, degiro: Boolean): String
    fun trImportReplaceBlocked(betrag: String): String
    val taxImportOhneSteuer: String
    val trImportHinweis: String
    val brokerImportHinweis: String
    fun trImported(quelle: String, n: Int): String
    val importWahlSicherung: String
    val importWahlSicherungText: String
    val importWahlBroker: String
    fun importChoiceBrokerText(namen: String): String
    val importWahlAnleitung: String
    fun importUnknown(namen: String): String

    // Prediction Markets
    val pmTitle: String
    val pmMyBets: String
    val pmSearchHint: String
    val pmLoading: String
    val pmUnreachable: String
    val pmNoResults: String
    val pmMore: String
    fun pmDataNote(quelle: String): String
    fun pmVolume(v: String): String
    fun pmEnds(d: String): String
    val pmIn24h: String
    val pmYes: String
    val pmBet: String
    val pmOutcomes: String
    val pmPlaceBet: String
    val pmAmount: String
    fun pmSideAt(seite: String, kurs: String): String
    fun pmChanceOf(seite: String): String
    val pmSharesLabel: String
    val pmPayoutIf: String
    val pmProfitIf: String
    val pmPracticeNote: String
    fun pmBought(betrag: String, seite: String): String
    fun pmSold(betrag: String): String
    fun pmError(code: String): String
    val pmSellTitle: String
    val pmSellErloes: String
    val pmSellGeldkurs: String
    val pmSellWert: String
    val pmSellAbschlag: String
    val pmSellLaedt: String
    val pmClosed: String
    val pmOpenBets: String
    val pmValue: String
    val pmResultOpen: String
    val pmResultClosed: String
    val pmResultTotal: String
    fun pmClosedCount(n: Int): String
    fun pmStatus(status: String): String
    fun pmSharesAt(n: String, einstand: String, kurs: String): String
    val pmNoBets: String
    val pmYourBets: String
    val pmRules: String
    fun pmOpenAt(quelle: String): String
    val pmNoHistory: String
    fun pmRange(b: app.tryfolio.market.Prognose.Bereich): String
    fun pmResolvedCount(n: Int): String
    fun pmNotifTitle(tag: String): String
    fun pmNotifText(titel: String, betrag: String): String

    // Portfolio history in copytrading
    val pvTitle: String
    fun pvRange(jahre: Int): String
    val pvCompare: String
    val pvCompareTitle: String
    val pvGroupIndex: String
    val pvGroupMembers: String
    val pvLoading: String
    val pvNone: String
    fun pvCurrencyNote(waehrung: String): String
    fun pvNoteInvestor(quartale: Int, abdeckung: Double = 1.0): String
    val pvMoreStats: String
    val pvNoInvestorHistory: String
    val pvLessStats: String
    val ptClosedSales: String
    fun ptClosedSalesLine(anzahl: Int, gewinne: Int, quote: String, faktor: String?, mittelGewinn: String?, mittelVerlust: String?, erwartung: String): String
    // President: precomputed history, numbers already formatted, the last three parts null at 0.
    fun pvNotePresident(geschaefte: String, jahr: String, einzel: String, eingerechnet: String, werte: String, anleihen: String, anteil: String,
        ohneKuerzel: String?, ohneKurs: String?, ohneBestand: String?, stichtag: String): String
    // Truth Social via the Trump's Truth archive
    val truthTitle: String
    val truthHinweis: String
    val truthRemoved: String
    val truthRepost: String
    val truthQuote: String
    fun truthImages(n: Int): String
    val truthVideo: String
    val truthNone: String
    val truthMore: String
    val pvNoteStrategy: String
    val pvNoteCompare: String
    val pvCongressNoBuys: String
    fun pvMarkBuys(datum: String, werte: String): String
    fun pvMarkSells(datum: String, werte: String): String
    fun pvMarkPartial(datum: String, werte: String): String
    val ppfKetteWarnung: String
    val ppfKetteHinweis: String
    fun ppfReturnFrom(datum: String): String
    fun pvMarkQBuys(quartal: String, werte: String): String
    fun pvMarkQSells(quartal: String, werte: String): String
    val pvMoveOut: String
    fun pvQuarter(q: Int, jahr: Int): String
    val pvMoves: String
    fun pvQuarterHead(quartal: String, gemeldet: String): String
    fun pvAllQuarters(n: Int): String
    val pvFewerQuarters: String
    val pvCompareStrategies: String
    val pvCompareInvestors: String
    val pvCompareScreen: String

    // Portfolio history
    val dvSubtitle: String
    val dvNone: String
    val dvMoves: String
    fun dvGrid(name: String): String
    val dvRises: String
    val dvDrops: String
    val dvNoMoves: String
    fun dvWeek(datum: String): String
    fun dvBy(werte: String): String
    val dvContrib: String
    val dvHeld: String
    val dvEstimated: String
    val dvTrades: String
    fun dvQtyAt(qty: String, price: String): String
    fun dvAll(n: Int): String
    val dvFewer: String
    // When dragging through the portfolio history, the day's trades with names only
    fun dvDayBuy(werte: String): String
    fun dvDaySell(werte: String): String
    fun dvAndMore(n: Int): String
    val dvNote: String
    val languageSystem: String
    // Access credentials and services with your own key
    val zgTitle: String
    val importFileSection: String
    val pvDepotSub: String
    val newsImportantTitle: String
    val newsImportantExplain: String
    val newsWichtigEnglisch: String
    val newsWichtigEnglischHinweis: String
    val newsWichtigFarbig: String
    val ptIndexTitle: String
    fun zgTerms(dienst: String): String
    val zgKey: String
    val zgShow: String
    val zgHide: String
    fun zgUsage(dienst: String, verbraucht: String, erlaubt: String): String
    val zgLimit: String
    val zgKeyRejected: String
    fun zgProviderSays(meldung: String): String
    fun zgGetKey(name: String): String
    fun zgProfileSubtitle(n: Int): String
    val zgRedditId: String
    val zgRedditSecret: String
    val zgRedditHolen: String
    fun newsKeyMissing(name: String): String
    val newsKeyEnter: String
    val newsGuardianNote: String
    val newsGuardianNoText: String
    val pmTranslateHint: String
    // History under Meine Wetten
    val pmHistory: String
    val pmHistoryLoading: String
    val pmHistoryNone: String
    val pmHistoryNote: String
    fun pmHistoryRange(tage: Int): String
    fun pmHistoryMark(tag: String, datum: String, betrag: String, seite: String, titel: String): String
    val indButton: String
    fun indName(art: String): String
    // 0.76 Overall direction and candlestick patterns in the extended chart
    val gsrTitel: String
    fun gsrWord(wort: String): String
    fun gsrCount(steigend: Int, fallend: Int, neutral: Int): String
    val gsrHinweis: String
    fun gsrFamily(key: String): String
    val gsrEinSignal: String
    fun kzInChart(name: String, datum: String): String
    fun kzName(muster: String): String
    fun indSituation(art: String, lage: String): String
    fun indTendency(tendenz: String): String
    fun indReason(art: String, lage: String, prozent: String, zahl: String, kreuz: String?, kreuzAuf: Boolean, eng: Boolean): String
    fun indExplanation(art: String): String
    val indFuss: String
    val copyPolitics: String
    fun truthRelevant(themen: List<String>): String
    fun truthTopic(k: String): String
    val newsOhneLesemodus: String
    fun newsSiteRejected(code: Int): String
    fun newsSiteGone(code: Int): String
    fun newsSiteTooOften(code: Int): String
    fun newsSiteUnreachable(code: Int): String
    val newsSeiteVpn: String
    val newsBrowserOnly: String
    val copyPositionsTitle: String
    fun copyPositionShare(anteil: String): String
    val copyPositionsNote: String
    fun copyPositionsAll(n: Int): String
    val copyPositionsFewer: String
    val copyPartShares: String
    fun copyPartOption(call: Boolean, basispreis: String, verfall: String, verfallen: Boolean): String
    fun copyPartShare(anteil: String): String
    fun copyPartsToggle(offen: Boolean): String
    val copyToolsRow: String
    fun copyToolsFor(name: String): String
    fun pvMetric(k: String): String
    fun pvMetricExplain(k: String): String
    fun copyLogoCredit(domain: String): String
    val copyNameUnreadable: String
    fun webModuleOffer(mb: Int): String
    val webBausteinLaden: String
    fun webModuleLoading(prozent: String): String
    val webBausteinFehler: String
    val webBausteinImFenster: String
    val webBausteinLeer: String
    val webBausteinFenster: String
    val webBausteinNurAnfang: String
    fun dfUniverseName(k: String): String
    val opTitel: String
    val opPcr: String
    val opPcrOffen: String
    val opHvLabel: String
    fun opMovement(tag: String): String
    fun opMaxPain(tag: String): String
    val opAuffaellig: String
    val opStand: String
    // Option calculator (0.78)
    val orKarte: String
    val orSymbol: String
    val orLaden: String
    val orVerfall: String
    fun orTemplate(key: String): String
    val orKauf: String
    val orVerkauf: String
    fun orKind(key: String): String
    val orBasispreis: String
    val orMenge: String
    val orBeinNeu: String
    fun orLegOption(preis: String, iv: String, berechnet: Boolean): String
    fun orLegStock(menge: Int, preis: String): String
    val orBreakEven: String
    val orMaxGewinn: String
    val orMaxVerlust: String
    val orUnbegrenzt: String
    val orChance: String
    val orKosten: String
    val orErloes: String
    val orHeute: String
    fun orOnDate(datum: String): String
    fun orGreekName(key: String): String
    val orBewegungTitel: String
    val orKeine: String
    val orNichtMoeglich: String
    fun orReading(kurs: String, verfall: String, tag: String, datum: String): String
    fun opExplanation(k: String): String
    val opStillhalter: String
    fun opDays(tage: Int): String
    val opStillCalls: String
    val opStillPuts: String
    val opBasis: String
    val opPraemie: String
    val opRenditeJahr: String
    // call: strike, premium, return, return on exercise, threshold; put: strike, premium, return, cost basis
    fun opStillExample(call: List<String>?, put: List<String>?): String
    val opEbenen: String
    val opLegendeCalls: String
    val opLegendePuts: String
    val opCallWand: String
    val opPutWand: String
    val opNettoGex: String
    val opNullpunkt: String
    val opNaeherung: String
    val opKurs: String
    val opVola: String
    val opIv30: String
    val opRv30: String
    val opIvZuRv: String
    val opPutAufschlag: String
    val opLaufzeit: String
    val opIvRang: String
    val opIvPerzentil: String
    fun opIvSince(tag: String): String
    val slLaufzeit: String
    val slCall: String
    val slPut: String
    val slPraemie: String
    val slRenditeJahr: String
    val slAusserhalb: String
    val slSpread: String
    fun slNumbers(tag: String): String
    val slLeer: String
    val slLaedt: String
    fun slProgress(n: Int, m: Int): String
    val kaTitel: String
    val kaNav: String
    val kaLaedt: String
    val kaVergleich: String
    val kaFenster: String
    fun kaWindowShort(tage: Int): String
    fun kaMonths(n: Int): String
    val kaFensterEigen: String
    val kaFensterMonate: String
    val kaHinweisVerlauf: String
    val kaJetzt: String
    val cuTitel: String
    val cuNavUnter: String
    fun cuSide(k: String): String
    fun cuExplanation(k: String): String
    fun cuShort(k: String): String
    fun cuPersons(n: Int): String
    fun cuBuyCount(n: Int): String
    fun cuSaleCount(n: Int): String
    val cuNachAnzahl: String
    val cuNachVolumen: String
    fun cuBuyers(n: Int): String
    fun cuBuyOn(datum: String, betrag: String): String
    fun cuQuarterUpTo(datum: String, betrag: String): String
    val cuLeer: String
    val cuLeerZeitraum: String
    val cuKeineUnter: String
    fun ieCore(unter: Int, alle: Int): String
    fun ieNobody(alle: Int): String
    fun ieEntry(preis: String): String
    fun ieReduced(anteil: String): String
    val ieVerkauft: String
    fun ieSoldOn(datum: String): String
    fun ieSalePrice(preis: String): String
    fun ieSales(betrag: String): String
    fun ieSecurities(n: Int): String
    fun cuAsOf(wann: String): String
    val cuKeineKurse: String
    val rgTitel: String
    val rgNav: String
    fun rgOrder(k: String): String
    fun rgWealth(s: String): String
    fun vmRangeText(von: String, bis: String): String
    fun vmTitle(jahr: Int): String
    val vmHinweis: String
    val bhTitel: String
    val bhLobbying: String
    fun bhPerQuarter(betrag: String): String
    fun bhQuarter(q: Int, j: Int, betrag: String, firmen: Int): String
    fun bhTopics(liste: String): String
    fun bhLobbyingNote(stand: String): String
    fun bhBillsValue(gesetze: Int, personen: Int): String
    fun bhBill(g: String, n: Int): String
    fun bhQuote(text: String): String
    val bhSpenden: String
    fun bhDonationsValue(betrag: String, zyklus: Int): String
    val bhKeinPac: String
    fun bhPacTotals(zyklus: Int, einnahmen: String, kandidaten: String): String
    fun bhDonationsNote(demo: Boolean): String
    val bhLeer: String
    fun bhShortShare(tage: Int): String
    val bhLeerAnteilHinweis: String
    fun bhShortOpen(stichtag: String): String
    val bhLeerAenderung: String
    val bhLeerEindecken: String
    val dpPlattformen: String
    val bhLeerErklaerung: String
    val bhFinraOhne: String
    val bhFinraLeerLink: String
    val bhFinraAtsLink: String
    val dpTitel: String
    fun dpWeek(woche: String, aktien: String, anteil: String?, schnitt: String?, wochen: Int): String
    fun dpDelay(stufe: String?): String
    val dpErklaerung: String
    val zgFinraSecret: String
    val zgFinraHolen: String
    fun bhShortHistory(seit: String, tief: String, hoch: String): String
    // Valuation against one's own history, short sale history, fail-to-deliver, histories, CSV
    val hqTitel: String
    fun hqKind(art: Int): String
    fun hqSentence(art: String, heute: String, median: String, abstand: String, ueber: Boolean): String
    fun hqBand(unten: String, oben: String): String
    fun hqArea(seit: String, n: Int): String
    val hqLeerTitel: String
    fun hqShortAsOf(datum: String, aktien: String, anteil: String?): String
    fun hqShortDays(tage: String, vorher: String?): String
    val hqLeerAnteil: String
    val hqLeerAktien: String
    val hqLeerTageReihe: String
    val hqKurs: String
    val hqFtdTitel: String
    fun hqFtdAsOf(datum: String, menge: String): String
    fun hqFtdHigh(menge: String, datum: String): String
    val hqFtdKeine: String
    fun hqEmployees(seit: Int): String
    val hqFtdReihe: String
    fun hqRegSho(ja: Boolean): String
    val hqVerlaeufe: String
    val hqUmsatzTtm: String
    val hqMarktwert: String
    val hqExportFinanzen: String
    val hqExportKurse: String
    fun hqExportDone(n: Int): String
    fun bhTopic(code: String): String
    val pmGross: String
    val pmEchtTitel: String
    val pmEchtKeine: String
    val pmEchtHinweis: String
    val pmUebungTitel: String
    fun pmRealLine(ausgang: String, anteile: String, einstand: String, kurs: String): String
    val pmEchtEinloesbar: String
    val zgPolyAdresse: String
    val zgPolyGeheim: String
    val zgPolyUngueltig: String
    val pmGrossKeine: String
    fun pmLargeLine(ausgang: String, preis: String, wann: String): String
    val bhSpendenLimit: String

    // 5.91 Price chart and market curves
    fun kcLine(art: String): String
    fun kcMarker(art: String, stueck: String, betrag: String, kurs: String): String
    fun kcRangeSource(implizit: Boolean, sigma: String): String
    val mkTitel: String
    val mkUntertitel: String
    val mkZins: String
    val mkUsa: String
    val mkEuro: String
    val mkDeutschland: String
    fun mkReferenceDate(k: Int, datum: String): String
    fun mkTerm(tage: Int): String
    fun mkForm(form: String): String
    fun mkInverted(kurz: String, zins: String, zehn: String): String
    fun mkGap(kurz: String, wert: String): String
    val mkZinsMehr: String
    val mkVix: String
    fun mkVixForm(form: String): String
    val mkVixMehr: String
    val mkKeineDaten: String

    // 5.91 Strategy lab, backtest lottery, investment thesis, own rules, monthly deposit
    val slTitel: String
    val slUntertitel: String
    val slErklaerung: String
    val slZuWenig: String
    fun slCosts(spread: String, dividenden: Boolean, start: String, gebuehr: String): String
    val slRegeln: String
    fun slRule(art: String, a: Int, b: Int, n: Int): String
    val slDieRegel: String
    val slHalten: String
    val slEndwert: String
    val slTreffer: String
    val slImMarkt: String
    val slLernText: String
    val slLotterie: String
    val slLotterieText: String
    fun slFamily(key: String): String
    val slLotterieLaeuft: String
    val slVarianten: String
    val slBeste: String
    val slDsr: String
    val slDsrText: String
    val slAussage: String
    val slAussagePruef: String
    fun slStatementLevel(key: String): String
    fun slStatementText(trades: Int, jahre: String): String
    val slParam: String
    val slParamText: String
    val slParamKurz: String
    val slParamLang: String
    val slParamLaenge: String
    fun slParamDays(n: Int): String
    val slParamKauf: String
    val slParamVerkauf: String
    val slParamLern: String
    val slParamPruef: String
    val slNachbarnLern: String
    val slNachbarnPruef: String
    val slZufall: String
    val slZufallText: String
    val slZufallAnteil: String
    fun slRandomResult(besserAls: Int): String
    val slZufallRegelWaehlen: String
    val slHaltenKurz: String
    val slWf: String
    val slWfText: String
    val slWfStart: String
    fun slWfRunning(prozent: String): String
    val slWfZuWenig: String
    val slWfFenster: String
    val slWfZusammen: String
    val slWfBesser: String
    fun slWfBetterValue(besser: Int, gesamt: Int): String
    val slWfAbfall: String
    fun slWfRule(art: String, a: Int, b: Int, n: Int): String
    val slWfKopfBeginn: String
    val slWfKopfRegel: String
    val slWfKopfLern: String
    val slWfKopfPruef: String
    val slWfKopfHalten: String
    val thTitel: String
    val thHinzufuegen: String
    val thGrund: String
    val thAusstieg: String
    val thObergrenze: String
    val thPruefen: String
    val thKeinTermin: String
    fun thMonths(m: Int): String
    fun thCheckOn(datum: String): String
    val thRegelWarnung: String
    fun thViolation(art: String, ist: String, grenze: String, name: String): String
    fun thSince(datum: String): String
    val thAusstiegLabel: String
    fun thCeilingValue(grenze: String, ist: String): String
    val thFrage: String
    val thVerkaufenErwaegen: String
    val thEntfernen: String
    fun thNotification(name: String): String
    val thBestaetigtToast: String
    val thRegelnTitel: String
    val thRegelnText: String
    val thRegelPosition: String
    val thRegelHebel: String
    val thRegelBargeld: String
    val thAus: String
    val thRegelnOk: String
    val thAuswertung: String
    val thMitThese: String
    fun thCountParts(bestaetigt: Int, erwogen: Int, regelbrueche: Int, offen: Int): List<String>
    val thAuswertungText: String
    val ezTitel: String
    fun ezActive(betrag: String, tag: String): String
    fun ezDayValue(tag: Int): String
    val ezText: String
    val ezTag: String
    fun ezNext(datum: String): String
    val ezBisher: String
    val ezAnzahl: String
    val ezLoeschen: String
    val ezGespeichert: String
    val ezMitteilung: String
    fun ezNotificationText(betrag: String): String

    // 5.91 Risk contribution, balance sheet quality, purchasing power, metric comparison, reverse DCF
    val rskTitel: String
    fun rskPortfolioVolatility(pct: String): String
    val rskGewicht: String
    val rskRisiko: String
    fun rskSentence(name: String, gewicht: String, risiko: String): String
    val rskAusgeglichen: String
    val rskOhneDaten: String
    fun rskNotIncluded(n: Int): String
    val rskHinweis: String
    val rsTitel: String
    fun rsInfo(index: String): String
    val rsLeer: String
    val rsRendite: String
    fun rsWithoutHistory(n: Int): String
    val rskParitaetTitel: String
    val rskParitaetText: String
    val rskUebernehmen: String
    val rskWarnung: String
    val rskLaden: String
    val qsTitel: String
    val qsPiotroski: String
    fun qsScore(score: Int, von: Int): String
    fun qsLevel(stufe: String): String
    fun qsYears(jahr: String, vorjahr: String): String
    fun qsPoint(punkt: String): String
    fun qsReason(punkt: String, jetzt: String, vorher: String?): String
    val qsAktienSpielraum: String
    val qsNichtPruefbar: String
    val qsAltman: String
    fun qsZone(zone: String): String
    val qsZonen: String
    val qsZonenAndere: String
    fun qsAltmanYearOther(jahr: String): String
    fun qsBuildingBlock(k: String): String
    fun qsAltmanYear(jahr: String): String
    val qsHinweis: String
    val qsLaden: String
    val qsKeineDaten: String
    val kvTitel: String
    val kvEinstieg: String
    val kvAehnlich: String
    val kvBranche: String
    val kvSuche: String
    val kvSucheHinweis: String
    fun kvLine(k: String): String
    val kvHinweis: String
    val kvLaden: String
    val rdTitel: String
    fun rdSentence(x: String): String
    fun rdSentenceEdge(x: String, mehr: Boolean): String
    val rdRendite: String
    val rdZielKgv: String
    fun rdSector(kgv: String): String
    fun rdPeNow(kgv: String): String
    fun rdSoFar(x: String, jahre: Int): String
    fun rdAnalysts(x: String): String
    val rdHinweis: String

    // 5.91 Cleanup
    val auStornierenTitel: String
    val auBehalten: String
    val auIndikatorenAbMonat: String

    // 5.91 Insiders worldwide and US government
    val ogeTitel: String
    val ogeLeer: String
    fun ogeFilings(n: Int): String
    val ogeHinweis: String
    fun ogeUnparsed(n: Int): String
    fun ogePdf(datum: String): String
    fun ogeTraded(n: Int): String
    val f144Titel: String
    val f144Hinweis: String
    fun f144Shares(n: String): String
    fun f144Planned(tag: String): String
    val f13Titel: String
    val f13Hinweis: String
    val f13Aktiv: String
    val f13Passiv: String
    val omTitel: String
    val omHinweis: String
    fun omShare(p: String): String
    val saTitel: String
    val saUntertitel: String
    val saEinleitung: String
    fun saName(id: String): String
    fun saContent(id: String): String
    fun saSteps(id: String): List<String>
    val saOeffnen: String
    fun saRegion(code: String): String
    fun saType(typ: String): String

    // 5.91 Profile
    val erwUntertitel: String
    val erwHandel: String
    val erwKurse: String
    val erwZinsAuto: String
    val erwRegister: String
    val erwPp: String

    // 5.91 Security page
    val bwAlleKennzahlen: String
    val bwTer: String
    val bwPreisalarm: String
    fun bwPriceAlertCount(n: Int): String
    val bwOffeneOrders: String
    val bwFuerUndWider: String
    val bwHintergrund: String
    fun bwBackgroundSubtitle(themen: List<String>): String
    fun bwTopic(key: String): String
    val bwGesetze: String

    // 5.91 Start page
    val maerkteTitel: String
    val maerkteBewegungen: String
    val handeln: String

    // 5.92 Data sources
    val dqTitel: String
    fun bkFairValueShort(preis: String, abstand: String, darueber: Boolean): String
    fun awFrequencyParts(monat: String?, anzahl: String, ueberMillion: String): List<String>
    val chartBeschreibung: String
    val dqEinleitung: String
    fun dqName(id: String): String
    val dqQuellen: String
    // Directory per source: license in short form, links to the terms, fallback on outage
    val dqLizenzLabel: String
    val dqBedingungenLabel: String
    val dqAusfallLabel: String
    fun dqLicense(l: app.tryfolio.engine.Quellenbuendel.Lizenz): String
    fun dqOutage(ersatz: List<String>, schluessel: Boolean): String
    // Collapsible source area at the end of the page (0.70)
    val quellenAnhang: String
    val quelleCboe: String
    val quelleVixYahoo: String
    val quelleIwfPortWatch: String
    val quelleWeltbank: String
    val dqAus: String
    val dqNie: String
    fun dqResponding(seit: String): String
    fun dqDetour(seit: String): String
    fun dqError(art: String, letzterErfolg: String?): String
    fun dqKind(art: app.tryfolio.engine.Quellenbuendel.Fehler?, code: Int): String
    val dqInhalteKopf: String
    fun dqContent(name: String): String
    val dqZuruecksetzen: String
    val dqHinweisLink: String
    val dqAusblenden: String
    val dqVerstanden: String
    fun dqNoteTitle(h: app.tryfolio.engine.Quellenbuendel.Hinweis): String
    fun dqNoteText(h: app.tryfolio.engine.Quellenbuendel.Hinweis): String

    // 5.92 P3 start page, profile, settings
    val wfTitel: String
    val wfReihenfolge: String
    fun wfFull(n: Int): String
    val wfOriginal: String
    val wfOriginalKurz: String
    val wfOriginalHinweis: String
    val wfVorgabe: String
    val wlZeile: String
    val wlWieEinstellung: String
    val wlEigeneWahl: String
    val wlGlobal: String
    val wlGlobalHinweis: String
    val wlZinssatz: String
    val wlSortSeit: String
    val wlSortDatum: String
    val zgKostenpflichtig: String
    val zgZustandNein: String
    val zgZustandJa: String
    val zgZustandFehler: String
    fun zgPurpose(dienst: String): String
    fun zgPoints(dienst: String): List<String>
    val saAnsehenText: String
    fun saViewName(id: String): String
    fun saViewContent(id: String): String

    // 5.92 P1 security page top
    val p1BilanzLaedt: String
    val p1BilanzWenig: String
    fun p1RecordLine(stufe: String, treffer: String, vergleich: String, unruhe: Boolean): String
    fun p1RecordSince(jahr: Int, signale: Int): String
    fun indResearch(art: String): String
    val indForschungAllgemein: String
    fun p1RecordGeneral(treffer: String, vergleich: String, werte: Int, ab: Int): String
    fun p1RecordDetail(art: String, jahr: Int, signale: Int, richtig: Int, treffer: String?, vergleich: String?, tage: Int): String
    fun p1Range(unten: String, oben: String, tage: Int): String
    val p1SpanneMehr: String
    val p1SeitKauf: String
    fun p1HoldingPeriod(datum: String, tage: Long): String
    val pcDarstellung: String
    val pcEinblenden: String
    val pcZeichnen: String
    val pcOhlc: List<String>
    val pcEinstieg: String
    fun pcTool(key: String): String

    // 5.92 P2 security page analysis
    val bkTitel: String
    val bkBewertung: String
    val bkWachstum: String
    fun bkValuationSentence(noetig: String, art: Int, bisher: String?): String
    val bkBewertungVerlust: String
    fun bkBalanceSentence(ampel: Int, gruende: List<String>): String
    fun bkReason(key: String): String
    val bkGewinn: String
    val bkFairSelbst: String
    fun bkGroup(key: String): String
    fun bkFromTo(von: String, bis: String): String
    val bkKuv: String
    val bkEvEbitda: String
    val bkPeg: String
    val bkFcfRendite: String
    val bkGesamtkapitalRendite: String
    val bkEbitdaMarge: String
    val bkVerschuldung: String
    val bkLiquiditaet: String
    val bkDividendeFuenf: String
    val bkDividendenWachstum: String
    val bkLeerQuote: String
    val bkLeerTage: String
    val bkInsider: String
    val bkInstitutionen: String
    val bkAktien: String
    val bkAktienVeraenderung: String
    val bkZielSpanne: String
    val bkZielMedian: String
    val bkGewinnErwartet: String
    val bkGewinnWachstumJahr: String
    val bkGewinnWachstumFolge: String
    val bkUmsatzWachstumFolge: String
    val bkNaechsteZahlen: String
    val bkJahresVeraenderung: String
    val anLaedt: String
    val anKeineDaten: String
    val anVerteilung: String
    fun anComparison(diff: Double): String
    val anNurUs: String
    val anBereinigt: String
    fun anAllFirms(n: Int): String
    val anSpalteGewichtet: String
    val anStufeZeile: String
    val anMittelwert: String
    val anTrefferZeile: String
    val anZiel: String
    fun anHitSentence(quote: String, n: Int, monate: Int, index: String?, wenig: Boolean): String
    fun anNote(herde: String): String
    val anHaeuser: String
    fun anLevel(s: Int): String
    fun anPriceTarget(preis: String): String
    val anVeraltet: String
    fun anTooFew(n: Int): String
    fun anHits(je: List<String>, bereinigt: String): String
    val anWiderspruch: String
    fun crShort(anteil: String, trend: Int?, us: Boolean): String
    val crOptionen: String
    fun crOptionsValue(long: String): String
    fun evExpected(eps: String?, umsatz: String?): String
    val evLetzteZahlen: String
    fun evQuarter(ende: String): String
    val rrErholung: String
    val rrNochNicht: String
    fun rrFromTo(von: String, bis: String): String
    val wzRueckblick: String
    val rvKnopf: String
    val wzRueckblickUnter: String
    val wzEinmal: String

    // 5.92 Markets
    val maerkteAusblick: String
    val infoErklaerung: String
    val mpVomHochKurz: String
    val cotInfo: String
    fun cotCore(markt: String?, index: Int?): String
    fun cotSentence(index: Int): String
    fun cotDetail(anteil: String, aenderung: String, index: Int): String
    val sbSorgen: String
    val sbSorgenMehr: String
    val trZumEtf: String
    val trZumWert: String
    fun trPriceReading(zeit: String, kurs: String, erwaehnungen: Int): String
    val rotTitel: String
    val rotInfo: String
    val rotKeine: String
    fun redReason(grund: String): String
    val rotAus: String
    val rotNach: String
    val meTitel: String
    val meInfo: String
    fun meTopic(schluessel: String): String
    val zeTitel: String
    fun zeSentence(schritte: Double?): String
    val zeHeute: String
    fun zeIn(monate: Int): String
    val blTitel: String
    val blInfo: String
    fun blLevel(stufe: Int): String
    fun blSentence(rot: Int, alle: Int, heiss: String?): String
    val blDafuer: String
    val blDagegen: String
    val blBranchen: String
    fun blColors(rot: Int, gelb: Int, gruen: Int): String
    fun blCounted(n: Int): String
    fun blGroup(titel: String, rot: Int, n: Int): String
    val engUebersichtTitel: String
    fun engOverviewSubtitle(datum: String): String
    val engAlleGlobus: String
    fun blSector(jahr: String, zu200: String): String
    fun blName(schluessel: String): String
    fun blSituation(schluessel: String, ampel: Int): String
    // Card per bubble sign (ui/BlasenKarte.kt): what it measures, why it warns, its weakness; empty for an unknown key
    fun blkCore(schluessel: String): String
    fun blkWhy(schluessel: String): String
    fun blkWeakness(schluessel: String): String
    // Thresholds with unit; faellt: low values warn, rotUeber: red only above the threshold
    fun blkThresholds(gelb: String, rot: String, faellt: Boolean, rotUeber: Boolean): String
    val blkSchnitt: String
    val blkVerlauf: String
    fun blkAsOf(datum: String): String
    val blkStaerke: String
    fun blkStrengthValue(stufe: Int, gemessen: Boolean): String
    fun blkRank(anteil: String): String
    val blkKredite: String
    val blkBip: String
    // Term in the glossary of the finance knowledge section, null without a matching entry
    fun blkTerm(schluessel: String): String?

    // 5.92 Copytrading and politics
    fun copyOgeNewFilings(n: Int, datum: String): String
    val pdfLaden: String
    val pdfKurz: String
    val pdfGestartet: String
    val pdfFehler: String
    fun partyShort(p: String): String
    fun partyLong(p: String): String
    fun usStateName(code: String, name: String): String
    fun districtOfState(staat: String, nr: Int): String
    fun chamberSince(senat: Boolean, jahr: Int): String
    val ausschuesse: String
    fun committeeRole(f: String): String?
    val vmHinweisOge: String
    fun rgExplanation(k: String): String
    val rgText2: String
    fun rgPoints(p: String): String
    fun rgFromBuys(n: Int): String
    fun rgHits(besser: Int, von: Int): String
    fun rgBuyTotal(betrag: String): String
    val kaText2: String
    fun awBuysAfter(n: Int): String
    fun awSalesAfter(n: Int): String
    val awImPlus: String
    val awBesserAlsMarkt: String
    val awGefallen: String
    val awSchwaecherAlsMarkt: String
    val awMitte: String
    fun awUnusualShort(anzahl: String, schnitt: String): String
    fun awBeforeRise(n: Int): String
    fun awBeforeDecline(n: Int): String
    fun awVsChance(anteil: String, zufall: String): String
    fun awNotes(bewertet: Int, werte: Int): String
    fun ifFilterCount(n: Int): String
    fun ifResults(n: Int): String
    val ifKeine: String
    val ifRolle: String
    val ifGroesse: String
    val ifMehr: String
    val ifOhnePlan: String
    val ifHinweis: String
    fun ifFrom(betrag: String): String
    fun ifDays(t: Int): String
    val pmGrossGroesste: String
    val pmProfis: String
    val pmProfisLaedt: String
    val pmProfisKeine: String
    val pmProfisText: String
    val pmOhneSport: String
    val pmGrossText2: String
    fun pmLargePeriod(key: String): String
    fun pmProRank(rang: Int, kategorie: String, monat: Boolean): String
    fun pmProReason(g: String): String

    // 5.92 Stock finder and radar
    val afTitel: String
    val afStart: String
    val afLaedt: String
    val afDetailsLaedt: String
    fun afDetailsMore(n: Int): String
    val afKeine: String
    fun afArea(b: String): String
    fun afClassification(e: String): String
    fun afReason(k: String, gut: Boolean, wert: String, vergleich: String?): String
    val afGewichte: String
    val afGewichteHinweis: String
    val afStandard: String
    fun afSorting(name: String): String
    val afPunktzahl: String
    val afDividende: String
    val afBoersenwert: String
    val afAlleBranchen: String
    val afAlleRegionen: String
    val afAlleLaender: String
    val afAlleGroessen: String
    val afJedeDividende: String
    fun afDividendFrom(p: String): String
    val afJedeBewertung: String
    fun afSize(g: String): String
    fun afMinimum(p: Int): String
    fun afResults(n: Int, gesamt: Int): String
    fun afDataCoverage(p: String): String
    val afZurAktie: String
    val afSoRechnet: String
    val afErklaerung: String
    val afHinweis: String
    fun afReplicate(n: Int): String
    fun afAsOf(zeit: String): String
    val wdTitel: String
    val wdNav: String
    val wdKeineDaten: String
    val wdClusterTitel: String
    fun wdClusterReturn(halten: Int): String
    val wdClusterIndex: String
    val wdClusterTreffer: String
    val wdClusterMedian: String
    val wdClusterSchlechtester: String
    val wdClusterZahl: String
    fun wdClusterRule(mindest: Int, fenster: Int, halten: Int, ab: String): String
    val wdClusterName: String
    val wdClusterIndexName: String
    fun wdClusterAxis(halten: Int): String
    val wdKopfJahr: String
    val wdKopfCluster: String
    val wdKopfClusterRendite: String
    val wdKopfIndexRendite: String
    val wdKopfBesser: String
    fun wdClusterExcluded(ohne: Int, offen: Int): String
    val wdPutTitel: String
    val wdPutLaedt: String
    val wdPutLeer: String
    val wdPutProtokoll: String
    val wdPutAbgeschlossen: String
    val wdPutNominal: String
    val wdPutRealisiert: String
    val wdPutVerlust: String
    val wdPutSchlechtester: String
    val wdPutNominalKurz: String
    val wdPutRealisiertKurz: String
    fun wdPutSince(datum: String, offen: Int): String
    val wdKopfAktie: String
    val wdKopfVerfall: String
    val wdKopfStrike: String
    val wdKopfNominal: String
    val wdKopfRealisiert: String
    val wdPutOffen: String
    val wdKongressTitel: String
    val wdKongressAbstand: String
    val wdIpoTitel: String
    val wdIpoTag1: String
    val wdIpoMinus: String
    val wdIpoDrei: String
    val wdIpoUnterMarkt: String
    fun wdIpoRule(n: Int, von: Int, bis: Int): String
    val wdKopfIpos: String
    val wdKopfTag1: String
    val wdKopfMinus: String
    val wdKopfDrei: String
    val wdAlleJahre: String
    val wdWenigerJahre: String
    val afWeniger: String
    val afCsv: String
    val afCsvSpalten: List<String>
    fun afCsvDone(n: Int): String
    fun afCsvFile(name: String): String
    fun afShowMore(n: Int): String
    val radStart: String
    val radNeu: String
    val radLaedt: String
    val radKeine: String
    fun radKind(art: String): String
    fun radSignal(art: String, n: Int, a: String, b: String, text: String): String
    val radBekannt: String
    fun radKinds(n: Int): String
    val radSoRechnet: String
    val radErklaerung: String
    fun radAsOf(zeit: String): String
    val radHeute: String

    // 5.92 Leading indicators
    val fiTitel: String
    val fiInfo: String
    fun fiName(schluessel: String): String
    fun fiInventorySentence(lage: Int, abweichung: String, unter: Boolean, jahre: Int): String
    fun fiDroughtSentence(punkte: String, mehr: Boolean, rekord: Boolean, jahre: Int): String
    fun fiClaimsSentence(anstieg: String, ampel: Int): String
    fun fiFlightSentence(veraenderung: String, mehr: Boolean): String
    fun fiExplanation(schluessel: String): String
    fun fiAsOf(datum: String): String
    fun fiWeek(aenderung: String): String
    fun fiRangeText(von: String, bis: String, jahre: Int): String
    fun fiMillionBarrels(wert: String): String
    fun fiBillionCubicFeet(wert: String): String
    fun fiMillionsPerDay(wert: String): String
    val fiPunkte: String
    fun fiSpr(wert: String, woche: String?): String
    val fiOhneZugang: String
    val zgAgsiName: String
    val zgAgsiZweck: String
    val zgAgsiPunkte: List<String>
    val zgAgsiHolen: String
    val fiAntraegeTief: String
    val fiBrancheTitel: String

    // 5.92 Government wealth
    fun ogeVmTitle(art: String, jahr: Int): String
    val ogeVmHinweis: String
    fun ogeVmPdf(datum: String): String
    // 5.92 Stock finder balance sheet
    val afNurSolide: String
    fun afBalanceProgress(n: Int, gesamt: Int): String
    val afNeuOrdnen: String
    val afBilanzWeiter: String
    val afBilanzFolgt: String
    fun afBalanceFigures(f: String?, zone: String?): String
    // 5.92 Fallback sources
    fun ersSenatIntro(stand: String): String
    val ersSenatGlocke: String
    fun ersBlName(schluessel: String): String?
    fun ersBlSituation(schluessel: String, ampel: Int): String?
    val ersTitel: String
    val ersInfo: String
    fun ersName(schluessel: String): String
    fun ersSentence(schluessel: String, ampel: Int): String
    fun ersExplanation(schluessel: String): String
    fun ersAsOf(monat: String): String
    fun ersPriorYear(wert: String): String
    val ersHnTitel: String
    fun ersHnLine(woche: Int, schnitt: String): String
    fun ersMastodonTitle(tag: String): String
    val ersNetzHinweis: String
    fun ersBillionDollars(wert: String): String
    fun ersQuarter(q: Int, jahr: Int): String
    // 5.92 Priced in
    val epTitel: String
    // richtung +1 rather long, -1 rather short, 0 no clear direction; was: on what, if not clear from the page
    fun epTendency(richtung: Int, was: String?): String
    val epWasAnleihen: String
    val epWasZyklisch: String
    val epWasAirlines: String
    fun epGrainName(symbol: String): String
    val epInfo: String
    fun epRisks(mass: String): String
    // urteil: 0 fits, 1 market higher, 2 market lower; lage: -1 scarce, 0 usual, 1 plentiful
    fun epInventorySentence(urteil: Int, lage: Int, gas: Boolean, kurve: Boolean): String
    fun epDroughtSentence(urteil: Int, viel: Boolean): String
    fun epFlightSentence(urteil: Int): String
    fun epClaimsSentence(urteil: Int): String
    fun epCyclicalSentence(urteil: Int): String
    val epKeine: String
    val epUnsicher: String
    fun epCurve(spanne: String, teurer: Boolean): String
    fun epPrice(abstand: String, ueber: Boolean, name: String): String
    fun epAirlines(abstand: String, besser: Boolean): String
    fun epRate(abstand: String): String
    fun epCyclical(abstand: String, besser: Boolean): String
    fun epToday(wert: String): String
    fun epUsual(wert: String): String
    fun epRare(anteil: String, hoeher: Boolean): String
    fun epStrength(staerke: Int, anteil: String): String
    fun epPeriod(wochen: Int, von: String, bis: String): String
    val epKurveTitel: String
    val epZusatzTitel: String
    fun epGrain(symbol: String): String
    // Dated signals
    fun epSince(art: String, mehr: String, index: String?): String
    fun epRun(lauf: Int): String
    fun epEarlier(schnitt: String, n: Int): String
    fun epBenchmarkValue(wert: String): String
    fun epTradingDays(n: Int): String
    val epSeitInfo: String
    val epKaeufeTitel: String
    val epKaeufeHinweis: String
    fun epBuyLine(datum: String, mehr: String, index: String): String
    val epAnalystenTitel: String
    val epInsiderTitel: String
    // 5.92 Finder test
    val afRueckblickTitel: String
    val afRueckblickAlt: String
    fun afReviewText(von: String, bis: String, werte: Int, top20: String, msci: String, spx: String, treffer: String): String
    fun afReviewLimits(bilanzAb: String?, ganz: Boolean, ic: Double, icSe: Double, bewertung: Pair<Double, Double>?, abdeckung: String?): String
    // 5.92 More sources
    fun wqName(k: String): String
    fun wqSentence(k: String, ampel: Int, steigt: Boolean): String
    fun wqExplanation(k: String): String
    fun wqWeek(wert: String): String
    fun wqRailParts(wagen: String?, container: String?): String
    fun wqWeekUpTo(tag: String): String
    fun wqAsOfDay(tag: String): String
    fun wqUnits(n: String): String
    val wqFbxLink: String
    val wqBalticLink: String
    val wqComexLink: String
    val lmeTitel: String
    fun lmeAsOf(tag: String): String
    fun lmeTonnes(zahl: String): String
    val lmeVormonat: String
    fun lmeName(kuerzel: String): String
    fun lmeHistory(monate: Int): String
    val lmeBrowser: String
    val lmeEinlesen: String
    val lmeUnbekannt: String
    val comexTitel: String
    fun comexName(schluessel: String): String
    fun comexQuantity(zahl: String, einheit: String): String
    val comexVorigerTag: String
    val comexLieferbar: String
    val comexEingelagert: String
    fun comexHistory(tage: Int): String
    val wqFinraLink: String
    fun wqBrowserText(land: String): String
    fun wqBrowserLink(land: String): String
    val wqRichterTitel: String
    val wqRichterIntro: String
    val wqRichterOhneZugang: String
    val wqRichterLeer: String
    val wqRichterLaedt: String
    val wqRichterName: String
    fun wqRichterLine(jahr: Int, tag: String): String
    fun wqRange(von: String, bis: String?): String
    val wqJefsLink: String
    val wqRegisterBrowser: String
    val wqEuLink: String
    val wqAusHausLink: String
    val wqAusSenatLink: String
    val wqBskyTitel: String
    fun wqBskyLine(woche: Int, vorwoche: Int, gekappt: Boolean): String
    val wqXLink: String
    val wqStocktwitsLink: String
    val wqClName: String
    val wqClZweck: String
    val wqClPunkte: List<String>
    val wqClFeld: String
    val wqClHolen: String
    val wqBskyZweck: String
    val wqBskyPunkte: List<String>
    val wqBskyHandle: String
    val wqBskyPasswort: String
    val wqBskyUngueltig: String
    val wqBskyHandleUngueltig: String
    val wqBskyHolen: String
    fun wqNotice(m: String): String
    // 5.92 Trend review
    fun trEarlier(rot: Boolean, treffer: String, grund: String, wochen: Int, mittel: String, faelle: Int): String
    val trOhneVorteil: String
    fun trNotChecked(zuKurz: Boolean): String
    fun trAfter(wochen: Int): String
    val trDetailTitel: String
    fun trDetailLine(wochen: Int, treffer: String, grund: String, mittel: String, faelle: Int, belegt: Boolean): String
    fun trChecked(von: String, bis: String): String
    fun trPointsText(wert: String): String
    fun trIdeaTitle(call: Boolean, name: String): String
    fun trIdeaData(basis: String, verfall: String, hebel: String): String
    fun trIdeaRisk(zeitwert: String): String
    val trIdeeHinweis: String
    fun trUnderlyingName(symbol: String): String
    val trInfo: String

    // 5.92 Investor letters
    val ibTitel: String
    fun ibDirection(r: Int): String
    fun ibDirectionShort(r: Int): String
    fun ibKind(art: String): String
    val ibSecBericht: String
    fun ibEvidence(beleg: String, stand: String): String
    fun ibMatches(passt: String): String
    val ibWerbung: String
    fun ibSource(wo: String): String
    val ibLeer: String
    val ibSuchen: String
    val ibSecHinweis: String

    // 5.92 Text round
    val indFussTitel: String

    // 5.93 depotverlauf
    val pvYtd: String
    fun ptGapBeats(v: String): String
    fun ptGapTrails(v: String): String
    // 5.93 briefe
    // 5.93 Investor letters: short info text, more from the letter
    val ibInfoKurz: String
    val ibMehrBrief: String

    // 5.93 nachrichten2
    val rbMitteilung: String
    val rbMitteilungHinweis: String
    // 5.93 strategielabor
    val slEigen: String
    val slEigenHinweis: String
    fun slLotteryResult(pruefBesser: Boolean, echt: Boolean, anzahl: Int, prozent: String): String
    // 5.93 hintergrund
    val lvKurz: String
    // 5.93 finder-radar
    val afAnsichtListe: String
    val afAnsichtRadar: String
    val afImGespraech: String
    val afRadarAlle: String
    val afRadarErwaehnungen: String
    val afRadarWikipedia: String
    fun afRadarStrength(n: String): String
    val afRadarHinweis: String
    // 5.93 sentiment
    fun sbWsbTrigger(ticker: String, aenderung: String): String
    val sbWsbOffen: String
    val sbVix: String
    fun tdText(richtung: Int, ziel: String): String

    // 5.93 ipo
    val secIpoTitel: String
    val secIpoKontakt: String
    val secIpoLeer: String
    val secIpoProspekt: String
    val secIpoAenderung: String
    val secIpoPreis: String

    // 5.93 finder-punkte
    // 5.93 Stock finder: buy and hold in the review
    val afHaltenTitel: String
    fun afHoldSince(von: String, jahre: String, top20: String, msci: String, spx: String): String
    fun afHoldLine(jahre: String, top20: String, msci: String, spx: String): String
    fun afHoldNote(fehlt: String): String

    // 5.93 kennzahlen
    val bkKursCashflow: String
    val bkZinsdeckung: String
    val bkRoic: String
    val bkOwnerEarnings: String
    val bkZauberGewinn: String
    val bkZauberKapital: String

    // 5.93 halter-gewinne
    val hlTitel: String
    val hlGroesste: String
    fun hlAsOf(datum: String): String
    fun erTitle(n: Int): String
    fun erLabel(tiefe: Int, datum: String): String
    val hlHinweis: String
    fun nextClose(datum: String): String
    // 5.93 maerkte
    // Markets (0.76)
    val korbTitel: String
    fun basketName(i: Int): String
    fun basketRising(n: Int, m: Int): String
    val indexBeitragTitel: String
    fun indexPoints(zahl: String): String
    val moverRvolFilter: String
    fun moverRvol(v: String): String
    fun moverReason(i: Int): String
    fun moverTime(i: Int): String
    fun nwKind(i: Int): String
    fun nwPriceFrom(x: Int): String
    val stTitel: String
    val stKgv: String
    val stRendite: String
    val stMarktwert: String
    fun ipoFirstDay(p: String): String
    // [Ausblick 0.70] Overall outlook
    val agTitel: String
    val agInfo: String
    fun agSourceLine(name: String, gewicht: String, woechentlich: Boolean): String
    fun agInfoRest(standard: String): String
    val agBlasenTitel: String
    fun agBubbleCount(rot: Int, gesamt: Int): String
    fun agState(schluessel: String, positiv: Boolean): String
    val agStaerkeInfo: String
    fun agDirection(urteil: Int): String
    fun agLine(monate: Boolean): String
    fun agStrength(staerke: Int): String
    fun agMarket(markt: Int): String
    fun agWord(urteil: Int): String
    val agWochen: String
    val agMonate: String
    val agWeitere: String
    val agZuWenig: String
    val agWaageTitel: String
    fun agPositive(n: Int): String
    fun agNeutral(n: Int): String
    fun agNegative(n: Int): String
    val agDafuer: String
    val agDagegen: String
    val agHinweis: String
    val agEinzelTitel: String
    val meKernTitel: String
    fun meCore(zins: Int?, rezession: Int?): String
    fun meIf(schluessel: String): String
    fun meReached(schwellen: String): String
    fun fiInterpretation(schluessel: String): String

    // 5.93 stimmung2
    val sbSicher: String
    fun sbSafeMore(unterschied: String): String

    // 5.93 selbstabruf
    fun saWaiting(ordner: String): String
    val saSeiteUebernehmen: String
    val saFehler: String

    // 5.93 nacharbeit
    fun trRankChange(plaetze: Int, hoeher: Boolean): String

    // 5.94
    val anHochgestuft: String
    val anAbgestuft: String
    fun lvLevel(stufe: Int): String
    fun trTodayShort(rang: Int, veraenderung: String?): String
    fun trTotalsShort(woche: String, monat: String?, jahr: String, seit: String?, spitze: Pair<String, String>?): String
    fun ersMastodonShort(beitraege: Int): String
    val nwEinordnung: String
    val nwZurAktie: String
    val nwErwaehnt: String
    val ampelGut: String
    val ampelAchtung: String
    val ampelKritisch: String
    val ampelHinweis: String
    val wlSortMarktwert: String
    fun epSectorName(markt: String): String
    fun epSector(markt: String, abstand: String, besser: Boolean): String
    fun epFallbackSentence(schluessel: String, markt: String, urteil: Int): String
    fun ipoTab(reiter: Int): String
    fun ipoStatusTag(status: Int, datum: String): String
    val ipoReiterLeer: String
    val ipoEckdaten: String
    val ipoAktien: String
    val ipoVolumen: String
    val ipoEinschaetzung: String
    val ipoBrancheTitel: String
    fun ipoSector(b: Int): String
    fun ipoSectorText(b: Int): String
    val ipoUeber: String
    val ipoDiskussion: String
    val ipoKeineSchlagzeilen: String
    val ipoDokumente: String
    fun ipoForm(f: String): String
    val ipoEdgarLink: String
    val ipoKeineEckdaten: String
    val ipoEdgarSuche: String
    fun ipoCatalogPlanned(stand: String): String
    fun bkBankSentence(kbv: String, roe: String, angemessen: String?): String
    fun bkBankSubtitle(kapitalkosten: String, wachstum: String): String
    fun bkBankBalanceSentence(roa: String?, ekQuote: String?): String
    val bkBankBilanzUnter: String
    val heatmapAlle: String
    val heatmapZoomZurueck: String
    fun skNode(id: String): String
    val skGeldfluss: String
    val skVerkaeufe: String
    fun skIncomeTitle(jahr: String): String
    fun afTemplate(id: String): String
    fun afTemplateIdea(id: String): String
    fun afTemplateMissing(id: String): String?
    fun afField(id: String): String
    // [0.72] Scale and indicators in the row of a security
    fun afBalance(wert: Int): String
    fun afRsi(wert: String): String
    fun afLineShort(tage: Int, abstand: String): String
    val afVorlageKeine: String
    val afVorlageNurUs: String
    val afVorlageHinweis: String
    fun afTemplateAsOf(offen: Int): String
    val afVorlageWeiter: String
    val afAlarm: String
    val afAlarmHinweis: String
    fun afAlertTitle(vorlage: String): String
    fun afAlertText(namen: List<String>, weitere: Int): String
    fun afFieldFrom(feld: String, wert: String): String
    fun afFieldTo(feld: String, wert: String): String
    fun afFieldBetween(feld: String, von: String, bis: String): String
    fun afFieldPositive(feld: String): String
    fun afFieldNegative(feld: String): String
    fun afAboveLine(id: String): String
    fun afBelowLine(id: String): String
    fun afNewHigh(tage: Int): String
    fun afNearHigh52(abstand: String): String
    fun afEarningsIn(tage: Int): String
    val afKreuzung: String
    fun afSortField(feld: String, aufsteigend: Boolean): String
    val widgetNewsInhalt: String
    val widgetNewsDepot: String
    val widgetNewsWichtig: String
    val widgetNewsWichtigTitel: String
    val widgetNewsWichtigKeine: String
    val widgetNewsAlle: String
    val widgetNewsAlleTitel: String
    fun widgetNewsFeed(name: String): String
    val widgetNewsListeKeine: String
    val widgetSchnellWahl: String
    val widgetSchnellHinweis: String
    val widgetSchnellVerlauf: String
    val widgetEinzelSuche: String
    fun apTitel(id: String): String
    fun apValue(id: String, a: String, b: String, zahl: Int): String
    fun apExplanation(id: String): String
    val apUeberschrift: String
    val apZuWenig: String
    val apHinweis: String
    val scTitel: String
    val scFragen: List<String>
    fun scProgress(ja: Int, alle: Int): String
    fun anHolds(anteil: String, wert: String, stichtag: String, seit: String?): String
    val anHalterHinweis: String
    fun anNoHolders(n: Int): String
    val hrTitel: String
    val hrTrefferTitel: String
    val hrVorsprung: String
    val hrHausLabel: String
    val hrKeine: String
    fun hrSubtitle(n: Int, von: String, bis: String): String
    fun hrRatings(n: String): String
    fun hrAsOf(stand: String, von: String, bis: String, aktien: Int, urteile: Int): String
    fun hrInfo(min: Int): String
    fun hrSorting(name: String): String
    fun hrCount(n: Int): String
    fun hrRatingsHits(urteile: String, treffer: String): String
    val finJahreTitel: String
    val finLangfristSchulden: String
    val finInvestitionen: String
    val finForschung: String
    val finRueckkauf: String
    val finKurzSchulden: String
    val finZinsaufwand: String
    fun revenueEstimateText(quartal: String): String
    val qzTitel: String
    val qzBekannte: String
    val qzAlle: String
    val qzFehlt: String
    val qzTagFehlt: String
    val qzKeine: String
    fun qzNoneKnown(n: Int): String
    fun qzTime(zeit: Int): String
    val qzHeute: String
    fun qzOf(gezeigt: Int, gesamt: Int): String
    val qzEigen: String
    fun qzExpected(wert: String): String
    fun qzPriorYear(wert: String): String
    fun qzRevenue(wert: String): String
    // 5.95 Reading mode
    val lesemodusLeer: String
    // 5.95 Overall sentiment
    val sgTitel: String
    val sgKachel: String
    val sgAnbieter: String
    fun sgCount(n: Int, von: Int): String
    val sgLaedtNoch: String
    val sgGewichte: String
    fun sgGroup(schluessel: String): String
    fun sgGroupWhy(schluessel: String): String
    fun sgPart(schluessel: String): String
    fun sgMethod(schluessel: String): String
    fun sgRaw(schluessel: String, zahl: String): String
    fun sgHighLow(hochs: Int, tiefs: Int): String
    fun sgWeight(prozent: String): String
    fun sgAsOf(datum: String): String
    fun sgMissing(namen: String): String

    // 5.95 Licenses
    val lizenzenTitel: String
    val lizenzenHinweis: String
    val lizenzenFehlt: String
    // 5.95 Nasdaq
    val nkNichtVerfuegbar: String
    val nkIpoFehlt: String
    val nkQzHinweis: String
    val nkDivTitel: String
    fun nkPayDate(datum: String): String
    fun nkPerYear(wert: String): String
    val nkDivKeine: String
    fun nkDivNoneKnown(n: Int): String
    val nkDivHinweis: String
    val nkSplits: String
    val nkSplit: String
    val nkZusammenlegung: String
    fun nkSplitText(neu: Int, alt: Int): String
    val nkWiTitel: String
    val nkWichtige: String
    val nkGanztags: String
    fun nkPrevious(wert: String): String
    val nkEuroraum: String
    val nkWiKeine: String
    val nkWiHinweis: String

    // 5.95 Sources
    val q5Nicht: String
    val q5VxTitel: String
    fun q5VxRatio(q: String): String
    val q5VxMehr: String
    val q5IgPrivat: String
    val q5IgJa: String
    val q5IgNein: String
    val q5IgKeine: String
    val q5IgSeite: String
    fun q5IgSourceNotice(quelle: String): String
    val q5IgOeffnen: String
    val q5IgAlleTitel: String
    val q5IgAlleUnter: String
    val q5IgKategorie: String
    val q5NnKeine: String
    val q5NnLaden: String
    val q5MnbKeine: String
    val q5EodTitel: String
    val q5EodKeine: String
    val q5EodQuelle: String
    val q5EodLimit: String
    val q5IgQuelleOhne: String
    val q5StandardArtikel: String
    // 5.95 Long/Short
    fun opUsListing(kuerzel: String): String

    // 5.95 Voting rights GB
    val srTitel: String
    val srKeine: String
    val srOhne: String
    fun srAfter(p: String): String
    fun srBefore(p: String): String
    fun srBelow(p: String): String
    fun srStocks(p: String): String
    fun srInstruments(p: String): String
    fun srThresholdAbove(p: String): String
    fun srThresholdBelow(p: String): String
    fun srReferenceDate(d: String): String
    fun srPoints(z: String): String
    val srHinweis: String

    // 5.96 Lab
    val slRegelWaehlen: String
    val slKeineLinie: String
    fun slLineToggle(regel: String): String

    // 5.96 Data
    fun hlBelow(p: String): String
    val hlUnveraendert: String
    fun hlWithNames(n: Int, gesamt: Int): String
    val hlGemeldet: String
    val hlKeineNamen: String
    val hlFonds: String
    val hlFondsHinweis: String
    // 0.77 13F overview
    fun g13Header(quartal: String): String
    val g13Halter: String
    fun g13Net(kaeufer: Boolean): String
    val g13Stueck: String
    val g13Bestand: String
    val g13Groesste: String
    fun g13CoreHolders(n: String): String
    fun g13CoreNet(n: String, kaeufer: Boolean): String
    fun g13AsOf(melder: String, bis: String): String
    val g13Hinweis: String
    val g13Titel: String
    fun g13CoreFilers(n: String, quartal: String): String
    val g13Gekauft: String
    val g13Verkauft: String
    fun g13More(n: Int): String
    val g13Weniger: String
    fun g13Bottom(zufluss: Boolean, betrag: String, halter: String): String
    val vmWerte: String
    val vmSchulden: String
    val vmNetto: String
    val vmKeineSchulden: String
    fun vmNegative(spanne: String): String
    fun vmItems(werte: Int): String
    fun vmNetOpen(schlecht: String?, gut: String?): String
    val vmRangErklaerung: String

    // 5.96 Comparison
    fun vgMax(n: Int): String
    val vgSuche: String
    val vgAktienEtfs: String
    val vgPolitiker: String
    val vgPolitikerMehr: String
    val vgLabor: String
    fun vgLaborSubtitle(name: String): String
    val vgHaus: String
    val vgSenat: String
    val vgRegierung: String
    val vgKeineTreffer: String
    fun vgPeriod(von: String, bis: String): String
    val vgHeute: String
    fun vgShorter(name: String, ab: String): String
    val vgLaedt: String
    val vgKeineDaten: String
    val vgZuKurz: String
    fun vgTrades(n: Int): String
    val vgWaehrungHinweis: String
    val vgPlanNote: String
    val vgGleicheRaten: String
    val vgLaborHinweis: String
    fun vgWithoutData(namen: String): String
    fun vgFewTrades(namen: String): String

    // 5.96 Feed
    val feedErstellen: String
    val feedBearbeiten: String
    val feedName: String
    val feedZugaenge: String
    val feedQuellenApp: String
    val feedPruefen: String
    fun feedAccessOk(titel: String, n: Int): String
    val feedNichtErreichbar: String
    val feedKeinFeed: String
    fun feedError(f: app.tryfolio.engine.EigenerFeed.Fehler): String
    fun feedAlreadyInApp(name: String): String
    val feedSchonDrin: String
    val feedUmbenennen: String
    val feedZugangName: String
    val feedQuelleAus: String
    fun feedDisabled(namen: String): String
    val feedLeer: String
    val feedOhneQuelle: String
    val feedLoeschen: String
    fun feedDeleteQuestion(name: String): String
    val feedLoeschenText: String
    fun feedTooMany(n: Int): String
    fun feedNotifyOption(stufe: String): String
    fun feedNotifyOptionHint(stufe: String): String
    val feedMelden: String
    val feedMeldeQuellen: String
    val feedOhneFeeds: String
    val feedBuendel: String

    // 5.96 Congress
    val copyFormer: String
    val copyMitgliederNote: String
    fun chamberPeriod(senat: Boolean, von: Int, bis: Int): String
    fun officePeriod(von: Int, bis: Int): String

    // 5.97 Expanding
    val aufZahlenHerkunft: String

    // 5.97 Finances
    val finDivTitel: String
    val finDivJeAktie: String
    val finDivExTag: String
    val finDivZahltag: String
    val finDivBestand: String
    val finVerlust: String
    fun finChange(art: String): String
    val trErkReddit: String
    val trErkRedditDeutsch: String
    fun trExplainHistory(seit: String?): String
    val trErkBeitraege: String
    val trErkYahoo: String
    val trErkWiki: String
    val trErkHn: String
    fun trExplainMastodon(tag: String): String
    val trErkBluesky: String

    // 5.97 Quarterly results
    fun qzClockShort(art: Int, von: String?, bis: String?): String?
    fun qzClockLong(art: Int, von: String?, bis: String?): String
    fun qzTimeDay(zeit: String, versatz: Int): String
    val qzGeschaetzt: String
    fun qzTimeZone(zone: String): String
    val qzbZurAktie: String
    fun qzbCalendarListing(symbol: String): String
    val qzbKalenderNotierungText: String
    fun qzbQuarter(quartal: String): String
    val qzbTermin: String
    val qzbTag: String
    val qzbUhrzeit: String
    val qzbKonferenz: String
    fun qzbDateRange(von: String, bis: String): String
    val qzbGeschaetztText: String
    val qzbUhrText: String
    val qzbZahlen: String
    val qzbGewinn: String
    val qzbUmsatz: String
    fun qzbExpectedBy(quelle: Int, analysten: Int?): String
    val qzbErwartet: String
    val qzbSpanne: String
    fun qzbFromTo(von: String, bis: String): String
    val qzbVorjahr: String
    val qzbGemeldet: String
    val qzbAusblick: String
    val qzbAusblickText: String
    val qzbKeineErwartung: String
    val qzbBewertung: String
    fun qzbEarningsGrowth(a: String, b: String, p: String): String
    fun qzbEarningsDecline(a: String, b: String, p: String): String
    fun qzbProfitFromLoss(a: String, b: String): String
    fun qzbLossExpected(a: String, b: String?): String
    fun qzbRevenueChange(a: String, b: String, p: String): String
    fun qzbRangeWide(a: String, b: String, n: Int?): String
    fun qzbRangeNarrow(a: String, b: String, n: Int?): String
    fun qzbEstimateUp(a: String, b: String, p: String, n: Int?, m: Int?): String
    fun qzbEstimateDown(a: String, b: String, p: String, n: Int?, m: Int?): String
    fun qzbEstimateSame(a: String): String
    fun qzbHits(n: Int, m: Int, p: String): String
    fun qzbReportedAbove(a: String, b: String, p: String): String
    fun qzbReportedBelow(a: String, b: String, p: String): String
    fun qzbReportedInLine(a: String, b: String): String
    val qzbKeineBewertung: String
    val qzbVerlauf: String
    fun qzbQuarterUpTo(datum: String): String
    val qzbVonWem: String
    fun qzbCalendarLine(schaetzungen: Int?): String
    fun qzbAnalystLine(gewinn: Int?, umsatz: Int?): String
    fun qzbFirms(namen: String): String
    val qzbVonWemText: String
    val qzbYahooFehlt: String
    // 0.68 Finances
    fun finExplanation(label: String): String?
    val finUmsatzSchaetzungErklaerung: String
    val finQuartal: String
    val finJahr: String
    val finAbweichung: String
    // 0.68 Sentiment and stocks
    val sgKurz: String
    val sgRechnungTitel: String
    val sgRechnung: String
    val sgBarometerTitel: String
    val sgTeileTitel: String
    fun fiDirection(schluessel: String, mehr: Boolean): String
    fun fiLegendAverage(wert: String): String
    fun fiLegendAsOf(datum: String, wert: String): String
    fun smMarket(symbol: String): String
    fun smSince(datum: String, markt: String, bewegung: String): String
    fun smRun(lauf: Int): String
    val smNichtMessbar: String
    val smKeineKurse: String
    fun smNotYet(datum: String): String

    // 0.68 Strategy test
    fun slRuleShort(art: String, a: Int, b: Int, n: Int): String

    // 0.68 Search history
    val svLoeschen: String
    val svVerlauf: String
    val svAus: String
    val svAusEinstellung: String
    val kgvVerlust: String
    fun svRemove(name: String): String

    // 0.68 Daily review and notifications
    val rbUhrzeit: String
    fun rbIntroPortfolio(ton: String, hoch: Boolean, prozent: String): String
    val rbVeraenderung: String
    val rbWert: String
    val mtAlle: String
    fun mtProfile(an: Boolean, aktiv: Int, gesamt: Int): String
    val mtAlleAus: String
    val mtDepot: String
    val mtDepotHinweis: String
    val mtAlarme: String
    val mtAlarmeHinweis: String
    val mtCopy: String

    // 0.68 ipo
    fun ipoStep(i: Int): String
    val ipoSchrittZurueck: String
    val ipoSpanneMitte: String
    fun ipoPointShort(merkmal: Int): String
    fun ipoPointExplanation(merkmal: Int): String
    val ipoSchlagzeilen: String
    fun ipoHeaderLabel(i: Int): String
    val ipoKopfTage: String
    val ipoGrosse: String
    val ipoBericht: String
    val ipoLautProspektKurz: String
    val ipoVolumenProspekt: String
    fun ipoMore(n: Int): String
    fun ipoOfWhichSpac(n: Int): String
    // 0.76: further alert types, movement on the results, dividend streak
    fun alertKindText(tag: String, extra: String, price: String): String
    val zrTitel: String
    fun zrExpected(straddle: Boolean): String
    val zrKursNach: String
    fun zrTypicalLine(pct: String): String
    val zrUeblichBand: String
    val zrEingepreistBand: String
    val zrInfo: String
    val zrEpsReihe: String
    val zrEpsUeberraschung: String
    val zrUmsatzUeberraschung: String
    fun zrEpsInsteadOf(ist: String, schaetzung: String): String
    fun zrColumn(ist: String, schaetzung: String): String
    val finDivJahreErhoeht: String
    val finDivKauftag: String
    val finDiv5J: String
    fun nkRaised(pct: String): String

    // 0.76: signals, reporting delay, Congress flow, insider list, POTUS
    val sigTitel: String
    val sigKeine: String
    val sgInsider: String
    val sgKongress: String
    val sgStufungen: String
    val sgStufungenKurz: String
    val sgTrends: String
    fun sgTrendValue(rang: Int, aenderung: String?): String
    val sgOptionen: String
    fun sgInsiderValue(kaeufer: Int, verkaeufer: Int): String
    fun sgBuysSales(kaeufe: Int, verkaeufe: Int): String
    fun sgHighsLows(hoch: Int, ab: Int): String
    fun sgHighsLowsShort(hoch: Int, ab: Int): String
    fun sgOptionsValue(anzahl: Int, calls: Int, puts: Int): String
    fun sgNet(betrag: String): String
    fun sgPremium(betrag: String): String
    val mvMedian: String
    val mvSpaet: String
    val mvGeschaefte90: String
    val mvVolumen90: String
    fun mvDays(n: Int): String
    fun mvSubtitle(spaet: String, geschaefte: Int, volumen: String): String
    val flTitel: String
    val flNav: String
    val flSektoren: String
    val flKammern: String
    val flEigeneFamilie: String
    val flHaus: String
    val flSenat: String
    val flEigene: String
    val flFamilie: String
    fun flBuys(n: Int): String
    fun flSales(n: Int): String
    fun flWithoutSector(n: Int): String
    fun usSinceBuy(p: String): String
    fun usOfMarketValue(p: String): String
    val usPlanLabel: String
    fun poHours(h: Int): String
    val vbKomponenten: String
    val vbKursziele: String
    val vbTief: String
    val vbMedian: String
    val vbHoch: String
    val vbKurs: String
    fun vbGrades(tage: Int, hoch: Int, ab: Int): String
    fun vbDeviation(wert: String): String
    // richtung: -1 price below the median, 0 at the median, 1 above it
    fun vbPriceMedian(prozent: String, richtung: Int): String
    fun vbPositive(n: Int): String
    fun vbNegative(n: Int): String
    val vbPaare: String
    val ifNurFuehrung: String
    // 0.78
    val akMinVolumen: String
    val akVolumen: String
    val akOffen: String
    val akVerhaeltnis: String
    val akLeer: String
    val stErst: String
    val opNasdaqGamma: String
    fun opGexMix(echt: Int, naeher: Int): String
    val zmTitel: String
    val zmInhalt: String
    val zmOhneKontakt: String
    val zmKeine: String
    val zmOriginal: String
    val zmAusblick: String
    fun zmFrom(tag: String): String
    fun zmPriorQuarter(wert: String): String
    fun zmKind(key: String): String
    val bhLeihgebuehr: String
    val kgvSchnitt: String
    fun kgvAverageNote(jahr: Int, prozent: String, jahre: Int, ueber: Boolean): String
    fun kgvAverageCalculated(jahr: Int, prozent: String, jahre: Int): String
    // Market power, industries, suggested portfolio (0.77)
    val mmTitel: String
    fun mmLevel(s: String): String
    val mmErklaerung: String
    fun mmReason(k: String, gut: Boolean, wert: String, vergleich: String, jahre: String): String
    fun mmYears(ueber: Int, alle: Int): String
    fun mmShort(stufe: String): String
    val afAnsichtBranchen: String
    val afAnsichtDepot: String
    fun fbrCount(n: Int): String
    val fbrSammel: String
    fun fbrSecurities(n: Int): String
    val fbrAlle: String
    val vsdTitel: String
    fun vsdSecurities(n: Int): String
    fun vsdSectors(n: Int): String
    fun vsdCountries(n: Int): String
    fun vsdSelection(punkte: Int, bereich: Int, jeBranche: Int, jeSektor: Int, jeLand: Int, deckel: Int): List<String>
    val vsdAuswahlKopf: String
    val vsdPositionen: String
    val vsdGewicht: String
    val vsdLeer: String
    fun vsdSectorName(key: String): String
    val vsdSektorKopf: String
    val vsdLandKopf: String
    val vsdNachbilden: String
    val vgTitel: String
    fun vgCeo(jahr: Int): String
    val vgZugeflossen: String
    fun vgOthers(jahr: Int): String
    val vgRendite: String
    fun vgMillions(zahl: String): String
    fun vgBillions(zahl: String): String
    fun vgThousands(zahl: String): String
    val vgInfo: String
    val pdTitel: String
    fun pdKind(art: String): String
    fun pdTopic(id: String): String
    fun pdInTitle(was: String): String
    fun pdNew(anzahl: Int): String
    fun pdLast(datum: String): String
    fun pdCount(n: Int): String
    // Open US registers: studies, vehicle and product recalls (0.77)
    val rgStudienTitel: String
    fun rgTrialsRunning(n: Int): String
    fun rgPhase(n: Int): String
    val rgStudienBald: String
    fun rgTrialsSoonCore(datum: String): String
    val rgStudienFertig: String
    fun rgTrialsDoneCore(fertig: Int, abgebrochen: Int): String
    fun rgTrialEnd(phase: Int, datum: String): String
    fun rgTrialEnded(abgebrochen: Boolean, phase: Int, datum: String): String
    val rgStudienInfo: String
    val rgFahrzeugTitel: String
    val rgRueckrufeTitel: String
    fun rgRecallsCore(n: Int): String
    fun rgVehicles(zahl: String): String
    val rgUntersuchungenTitel: String
    fun rgProbesCore(n: Int): String
    fun rgProbeSince(art: String, datum: String): String
    val rgFahrzeugInfo: String
    val rgProdukteTitel: String
    fun rgProductsCore(n: Int): String
    val rgProdukteInfo: String
    val rgBeschwerdenTitel: String
    // 0.77: terms, rare purchases, convergence, insider simulator
    val wdClusterMedianInfo: String
    val wdPutErklaerung: String
    val skTitel: String
    fun skStatement(art: Int, monate: Int, beginn: Boolean, zahl: Int, faktor: String, jahr: Int): String
    fun skHeader(bis: String, seit: String): String
    val konTitel: String
    val kvNav: String
    fun kvExplanation(bis: String, quartal: String): String
    val kvDrei: String
    val kvZwei: String
    val kvInsider: String
    val kvKongress: String
    val kvFonds: String
    fun skCore(n: Int): String
    val kvLeer: String
    fun wsMinimum(n: Int): String
    fun wsWindow(tage: Int): String
    fun wsAmount(je: Int, dollar: String): String
    fun wsRole(nurFuehrung: Boolean): String
    fun wsHolding(tage: Int): String
    fun wsCosts(prozent: String): String
    val wsStandard: String
    val wsKeine: String
    fun wsNote(seit: String, kosten: Boolean): String

    // 0.77 Warning signs and takeovers from the 8-K filings
    val achtInfoWarn: String
    val achtInfoDeal: String
    fun achtWarnTitle(n: Int): String
    fun achtDealTitle(n: Int): String
    fun achtKind(key: String): String
    fun achtExplanation(key: String): String
    fun achtRole(rolle: String): String
    fun achtInsider(n: Int): String
    fun achtCounterparty(name: String): String
    fun achtPrice(preis: String): String
    val achtKursTag: String
    val achtKurs5: String
    fun achtReason(key: String, zusatz: String): String
    fun achtReport(form: String, zeitraum: String): String
    fun achtDeadlineDate(datum: String): String
    fun achtDeadlineDays(tage: Int): String
    fun achtManagementDetail(person: String, ereignis: String, sofort: Boolean, wirksam: String, nachfolge: Boolean?): String
    fun achtAuditorDetail(pruefer: String, neu: String, ereignis: String, streit: Boolean, maengel: Boolean): String
    fun achtRestatementDetail(von: Int, bis: Int): String
    fun achtInsolvencyDetail(kapitel: Int): String
    fun achtImpairmentDetail(betrag: String): String
    // Since 0.77: widgets most bought (13F) and House ranking
    fun widgetInflow(betrag: String): String
    fun widgetBoughtAsOf(quartal: String): String
    val widgetGekauftLeer: String
    val widgetTrefferanteil: String
    // Since 0.77: widgets for convergence, rare purchases, insider simulator, suggested portfolio, industries, warning signs, presidential documents
    fun widgetConvergenceAsOf(bis: String): String
    fun widgetRareAsOf(bis: String): String
    val widgetSeltenLeer: String
    fun widgetSimAsOf(n: String, jahr: String): String
    val widgetSimLeer: String
    val widgetFinderUngeladen: String
    val widgetVorschlagLeer: String
    val widgetBrancheLeer: String
    val widgetWarnTitel: String
    val widgetWarnUnter: String
    val widgetWarnKeine: String
    val widgetWarnOhneKennung: String
    val widgetWarnNurUs: String
    val widgetWarnFehler: String
    val widgetPraesidialLeer: String
    val widgetBrancheBeste: String
    fun widgetFunds(n: String): String
    fun widgetPoints(wert: String): String
    val widgetSimVorsprung: String
    val widgetSimFaelle: String
    fun widgetSimSince(jahr: String): String
    val widgetSimSchlechtester: String

    // Option calculator: expectation, key statement, purchase
    val orErwartung: String
    fun orExpectation(key: String): String
    val orAnpassen: String
    val orGekauft: String
    val orWertAm: String
    val orDatumWahl: String
    fun orBuyHint(stueck: String, preis: String, tag: String): String
    fun orPlain(key: String, a: String, b: String, c: String): String
    fun orCoreCost(b: String): String
    fun orCoreIncome(b: String): String
    fun orCoreProfitAbove(name: String, tag: String, a: String, pct: String): String
    fun orCoreProfitBelow(name: String, tag: String, a: String, pct: String): String
    fun orCoreProfitBetween(name: String, tag: String, a: String, b: String): String
    fun orCoreProfitOutside(name: String, tag: String, a: String, b: String): String
    val orKernGewinnImmer: String
    val orKernGewinnNie: String
    fun orCoreMaxProfit(b: String): String
    fun orCoreMaxLoss(b: String): String
    val orKernVerlustUnbegrenzt: String
    fun orExplanationText(key: String): String

    // Bell per security (0.77)
    fun bellGroup(gruppe: String): String
    fun bellKind(art: String): String
    fun bellKindShort(art: String): String
    val glockeAlle: String
    val glockePreismarken: String
    val glockeNeueMarke: String
    fun bellMovement(pct: String?): String
    fun bellMarkShort(preis: String): String
    fun bellMarksShort(n: Int): String
    fun bellMovementShort(pct: String): String
    val glockeListe: String
    val glockeLeer: String
    val glockeAus: String
    fun alertNewText(tag: String, extra: String, price: String): String
    fun bellMore(n: Int): String
    // Fixed, short labels of the widgets (lines never wrap there)
    fun widgetReasonName(schluessel: String, name: String): String
    fun widgetSituationName(key: String, zusatz: String): String
    fun widgetCheckName(regel: String): String
    fun widgetBubbleName(schluessel: String, name: String): String
    val widgetStufeGut: String
    val widgetKeineDaten: String
    val widgetZuWenigPositionen: String
    // Sold options (0.77)
    val shVerkauft: String
    fun shTrade(eroeffnung: Boolean): String
    val shAusgleichJeStueck: String
    val shStillhalterErtraege: String
    fun shBuybackDone(qty: String, price: String): String
    val shGruppeGeschlossen: String
    fun shSharesTiedUp(n: String): String
    fun shExpiryText(name: String, betrag: String, wertlos: Boolean): String
    fun shTiedUpLine(betrag: String): String
    fun shFreeLine(betrag: String): String
    val shPraemie: String
    fun shPerShare(preis: String): String
    val shRueckkaufpreis: String
    val shBindung: String
    val shGebundeneAktien: String
    val shStrategie: String
    val shGruppeSchliessen: String
    val shZurueckkaufen: String
    fun shOnlyTiedUp(n: String): String
    val orAusfuehren: String
    // Trigger it yourself (profile, access credentials)
    val anTitel: String
    val anUntertitel: String
    val anGruppeLaden: String
    val anGruppeDateien: String
    val anGruppeBrowser: String
    val anMeldungen: String
    val anKongress: String
    val anFinder: String
    val anRadar: String
    val anNie: String
    val anKeineDatei: String
    val anAlle: String
    val anHeute: String
    val anHeuteNie: String
    fun anRunning(prozent: Int?): String
    fun anOn(datum: String): String
    fun anUntil(datum: String): String
    fun anMonths(n: Int): String
    fun anOpen(n: Int): String
    // Finder review: coverage of the members at that time (jahre: year to share, first and last year)
    fun afReviewCoverage(schnitt: String, jahre: List<Pair<String, String>>, voll: Boolean): String
    // [Laender Historie 0.78]
    val histTitel: String
    val histLaedt: String
    val histAktien: String
    val histAnleihen: String
    val histImmobilien: String
    val histZins: String
    fun histReal(titel: String): String
    fun histPerYearFrom(jahr: Int): String
    val histKernInfo: String
    val histOhneRenditen: String
    fun histGapInfo(von: Int, bis: Int): String
    val histVermoegen: String
    fun histCrises(n: Int): String
    val histKrisenInfo: String
    val histSchlecht: String
    val histSchlechtInfo: String
    fun histPeriod(von: Int, bis: Int): String
    fun histPer(wert: String): String
    val histInflation: String
    fun histInflationExplain(ab: Int): String
    fun histCredit(jahr: Int): String
    val histKreditInfo: String
    val histZitatKopf: String
    val histLizenzJst: String
    fun histFetched(datum: String): String
    fun hpTitle(ab: Int): String
    val hpPreise: String
    val hpVerhaeltnis: String
    fun hpSince(ab: Int): String
    fun hpAverage(abweichung: Int, ab: Int): String
    fun hpInfo(bis: String): String
    fun hpQuarter(jahr: Int, quartal: Int): String
    fun hpHistory(ab: Int): String
    val hpPreisLinie: String
    val hpEinkommenLinie: String
    val hpZitatKopf: String
    val hpNutzung: String
    val globusHaus: String
    val globusAktien1870: String
    val globusAktien1950: String
    val globusLegHaus: String
    val globusLegAktien1870: String
    val globusLegAktien1950: String
    // Recession probability of the New York Fed (early signals in the outlook)
    val nyName: String
    fun nySentence(stufe: Int, monat: String): String
    fun nyRecord(schwelle: String, treffer: Int, von: Int, fehlalarme: Int, abJahr: Int): String
    fun nyAsOf(monat: String): String
    val nyErklaerung: String
    val ensoKernNeutral: String
    fun ensoCore(hoch: String, tief: String): String
    val ensoKurz: String
    val ensoBeiNino: String
    val ensoBeiNina: String
    val ensoMuster: String
    val ensoBullish: String
    val ensoBearish: String
    fun ensoEffectName(k: String): String
    fun ensoEffectReason(phase: Int, k: String): String
    val tlTitel: String
    val tlMedian: String
    val tlBeispiele: String
    fun tlStocks(n: Int): String
    fun tlNew(n: Int): String
    // Futures markets against the whole CFTC archive
    fun cotSince(hoch: Boolean, long: Boolean, seit: String, rekord: Boolean): String
    fun cotRank(rang: Int, abJahr: Int): String
    fun cotMore(n: Int): String
    fun cotMoreSubtitle(auffaellig: Int): String
    // Highest or lowest level since (all long series)
    fun levelSince(hoch: Boolean, seit: String, rekord: Boolean): String
    // Patterns of the past in the outlook
    val vmTitel: String
    fun vmIndex(id: String): String
    fun vmCycleName(jahr: Int): String
    fun vmCycleSentence(positiv: Int, anzahl: Int, jahre: Int, von: Int): String
    fun vmBarHeader(name: String, mittel: String, positiv: Int, anzahl: Int): String
    fun vmBasis(id: String, von: Int, bis: Int): String
    fun vmMonth(monat: Int): String
    fun vmSeasonName(index: String, monat: String): String
    fun vmSeasonSentence(positiv: Int, anzahl: Int, von: Int): String
    val vmBaerName: String
    fun vmBearSentence(n: Int, von: Int, tiefe: String, monate: Int): String
    val vmBaerBeginn: String
    val vmBaerTiefe: String
    val vmBaerTief: String
    val vmBaerErholt: String
    val vmBaerJetzt: String
    val vmBaerOffen: String
    val vmBaerEinheit: String

    // [0.78] Historical assumptions of the calculators, measurement of the recession signal and the credit growth
    val hrAnnahmen: String
    val hrEigene: String
    val hrWelt: String
    fun hrCountry(name: String): String
    val hrWeltName: String
    val hrRendite: String
    fun hrRange(name: String, von: Int, bis: Int): String
    fun hrWorst(jahre: Int): String
    fun hrBest(jahre: Int): String
    fun hrPeriodReal(von: Int, bis: Int): String
    val hrVerlaeufe: String
    val hrZufall: String
    val hrFolgen: String
    val hrStartjahre: String
    fun hrWorstStart(jahr: Int): String
    fun hrBestStart(jahr: Int): String
    fun hrOf(n: Int, von: Int): String
    fun hrEmptyAfter(jahre: Int): String
    fun hrNoteRandom(name: String, von: Int, bis: Int): String
    fun hrNoteSequence(name: String, von: Int, bis: Int, jahre: Int): String
    fun hrWorldInfo(laender: Int): String
    fun hrRateByInflation(infl: String): String
    val hrNoteEnde: String
    fun nyDrops(schwelle: String, treffer: Int, von: Int, abJahr: Int, grund: String): String
    fun hrCreditRise(jahre: Int): String
    fun hrPointsText(wert: String): String
    fun hrCreditInfo(schwelle: String, jahre: Int, mitKrise: Int, faelle: Int, quote: String, grund: String, laender: Int, von: Int, bis: Int): String
    fun lbAsOfYear(jahr: Int): String
    fun lbConverted(waehrung: String): String
    fun heatmapPe(wert: String): String
    val kursOhneLauf: String
    fun priceLastAsOf(datum: String): String
    fun priceMetricsAsOf(datum: String): String
    // [Currency and purchasing power 0.78]
    val kkTitel: String
    val kkKaufkraft: String
    val kkPreisniveau: String
    val kkDeutschland: String
    val kkDollar: String
    val kkEuro: String
    fun kkFrom(land: String): String
    fun kkTo(code: String): String
    val kkUnterKkp: String
    val kkUeberKkp: String
    val kkAufKkp: String
    fun kkBaseYear(land: String, jahr: Int): String
    fun kkBasket(betrag: String): String
    fun kkBasketNote(land: String, betrag: String): String
    fun kkTravel(betrag: String): String
    fun kkTravelNote(land: String): String
    val kkBipKopf: String
    fun kkGdpPerHeadNote(jahr: Int): String
    val kkBipKaufkraft: String
    fun kkGdpPppNote(land: String): String
    fun kkLevelHistory(ab: Int, land: String): String
    fun kkStrength(waehrung: String): String
    val kkZeitraum: String
    val kkNominal: String
    val kkReal: String
    fun kkYears(n: Int): String
    fun kkAverage(jahr: Int): String
    val kkBindung: String
    val kkFestDollar: String
    val kkFestEuro: String
    val kkBindungHinweis: String
    val kkReer: String
    fun kkReerNote(jahr: Int): String
    val kkReerVerlauf: String
    fun kkInfoLevel(land: String): String
    val kkInfoKkp: String
    fun kkInfoBasket(land: String): String
    fun kkInfoGdp(land: String): String
    val kkInfoStaerke: String
    val kkInfoBindung: String
    val kkInfoReer: String
    val kkVglBip: String
    val kkVglKaufkraft: String
    fun kkCompareConversion(betrag: String, a: String, b: String, wert: String): String
    val bmTitel: String
    val bmPreis: String
    fun bmAsOfEuroArea(monat: String): String
    val bmUmgerechnet: String
    val bmGegenEuro: String
    val bmGegenDollar: String
    val bmRoh: String
    val bmBereinigt: String
    fun bmHistory(ab: Int): String
    val bmInfo: String
    val rlTitel: String
    fun rlName(x: app.tryfolio.engine.Ranglisten.Index): String
    fun rlShort(x: app.tryfolio.engine.Ranglisten.Index): String
    fun rlInfo(x: app.tryfolio.engine.Ranglisten.Index): String
    fun rlPlace(rang: Int): String
    fun rlOf(n: Int): String
    fun rlRank(rang: Int, von: Int, jahr: Int): String
    fun rlHdiHistory(ab: Int): String
    val globusKkp: String
    val globusHdi: String
    val globusGini: String
    val globusLegPreisniveau: String
    val globusLegKkp: String
    val globusLegHdi: String
    val globusLegGini: String
    // Selling options and option rows
    val ozErklaerung: String
    fun ozDue(tag: String): String
    val ozErtragJahr: String
    val ozAbstandKurs: String
    val ozGehandelt: String
    fun ozSide(seite: String): String
    // Search: groups of commodities, currency pairs and crypto assets (keys from Suchgruppen)
    fun suGroup(key: String): String
    val suGruppeTitel: String
    // Discover crypto: lists (keys from Suchgruppen.KryptoListe)
    fun kyList(key: String): String
    fun kyListTitle(key: String, woche: Boolean): String
    val kyTag: String
    val kyWoche: String
    val kyUnterHoch: String
    val kyBitcoinAnteil: String
    fun kyBitcoinShareNote(anzahl: Int): String
    // 0.78 Commodities: pros and cons, signals, options trading, futures curve, oil worldwide (i18n/RohstoffLageTexte.kt)
    fun rawForm(key: String, w: List<String> = emptyList()): String
    // 0.78 Rebalancing with a threshold, drawdowns of the performance, stability of the balance sheet
    val umJede: String
    val umAbSchwelle: String
    val umNoetig: String
    val umAllesImRahmen: String
    val umRahmen: String
    val umKeinZiel: String
    val umJetzt: String
    val umZiel: String
    val ppfZeitUnterHoch: String
    val ppfMittlererRueckgang: String
    val ppfMittlererRueckgangHinweis: String
    val stabTitel: String
    val stabKeine: String
    fun stabName(key: String): String
    fun stabSentence(key: String, wert: String): String
    fun stabNegative(key: String): String
    fun stabThreshold(key: String): String
    // 0.78 Stock finder: selection grid (share of the market, the n highest or lowest, at least n of m, rank sum)
    val afRangsumme: String
    fun afAtLeast(n: Int, m: Int): String
    fun afFieldShare(feld: String, anteil: String, oben: Boolean): String
    fun afFieldTop(feld: String, n: Int, oben: Boolean): String
    fun afBelowHigh52(abstand: String): String
    // 0.78 Market signs: four-part indicator, bottom signs, VIX spread, squeeze (i18n/MarktzeichenTexte.kt)
    fun mz(key: String, w: List<String> = emptyList()): String
    // [0.78] Levermann points, type after Lynch, fair P/E and earnings value without growth
    val levTitel: String
    fun levSentence(punkte: String, dafuer: Int, dagegen: Int): String
    fun levBuyFrom(ab: Int, gross: Boolean): String
    fun levBuyFromShort(ab: Int): String
    val levFinanz: String
    val levKeine: String
    fun levName(key: String): String
    fun levOf(n: Int): String
    fun levGroup(key: String): String
    fun levShort(key: String, variante: Boolean): String
    fun levValue(key: String, punkte: Int, variante: Boolean): String
    val lyTitel: String
    fun lyType(key: String): String
    fun lyReason(key: String, wert: String): String
    fun lyDividend(wert: String): String
    fun lyDebt(wert: String, ok: Boolean): String
    val lyWachstumWarnung: String
    val fkTitel: String
    fun fkSentence(fair: String, aktuell: String?): String
    fun fkGap(prozent: String, ueber: Boolean): String
    val fkSockel: String
    val fkSockelInfo: String
    val fkStabilInfo: String
    val fkMarktInfo: String
    val fkRenditeInfo: String
    val fkStabil: String
    fun fkStableNote(schwankung: String?, jahre: Int): String
    val fkMarkt: String
    fun fkMarketNote(marktmacht: Boolean, wert: String): String
    val fkRendite: String
    fun fkYieldNote(rendite: String): String
    val ewTitel: String
    fun ewSentence(prozent: String, ueber: Boolean): String
    fun ewSubtitle(ueber: Boolean): String
    val ewNegativ: String
    val ewJeAktie: String
    fun ewPerShareNote(kosten: String): String
    val ewGewinn: String
    fun ewEarningsNote(marge: String, jahre: Int, steuer: String): String
    val ewKurs: String
    val ewBuchwert: String
    fun ewBookValueNote(prozent: String, ueber: Boolean): String
    fun mtStateText(zustand: String): String
    fun mtMark(zustand: String, kurs: String): String
    val mtStopp: String
    fun mtStopNote(abstand: String): String
    val fmTitel: String
    fun fmName(art: String): String
    fun fmMeaning(art: String, auf: Boolean): String
    fun fmBreakout(datum: String): String
    val rhTitel: String
    fun rhPressure(imGeld: Boolean): String
    val rhGutschrift: String
    val rhKosten: String
    val rhNeuePraemie: String
    val rhKeine: String
    val rhRollen: String
    val rhGerollt: String
    val rhNachAndienung: String
    fun rhQuestion(alt: String, neu: String, datum: String): String
    // 0.78 Phase counter, price and volume, 16-week rhythm, debt sustainability (i18n/MarktLaenderTexte.kt)
    fun ml(key: String, w: List<String> = emptyList()): String
    // 0.78 Addition to the notification on a caught-up order or savings plan execution
    fun nhOn(zeit: String): String
    // 0.78 Signals and sheets with the same window: insider trend of the line, older filings, window of the convergence
    fun itTitleDays(tage: Int): String
    fun vdSummaryOlder(kaeufe: Int, kaufBetrag: String, verkaeufe: Int, verkaufBetrag: String): String
    fun kvWindowUntil(tage: Int, bis: String): String
    val whZwoelfMonate: String
    // 0.78 References: news tab „Trump“, „Was wäre, wenn“ from the security, bell on event lines
    val trumpMarktreaktion: String
    val abhWasWaereDepot: String
    val glockeTermin: String
    // 0.78 Alignments of the security page: options trading from open interest, volatility of a bank-issued certificate
    fun crOptionsOpen(long: String): String
    val modellVol: String
    val gsrTrend: String
    fun stabReason(key: String): String
    // 0.78: Bollinger and RSI name in the hit record which event is counted
    fun p1RecordMeasured(art: String): String
    // 0.78 Portfolio, Analytics and portfolio tools (i18n/DepotTexte.kt)
    fun dp(key: String, w: List<String> = emptyList()): String
    // 0.78: switch in the source list of the news, visible only in English
    val newsNurEnglisch: String
    // 0.78 Strategy test: exit, metrics per trade, further rules, other securities
    fun slRuleInfo(art: String): String
    val slAusstieg: String
    fun slExitName(art: String, wert: Int, stopp: Int): String
    fun slExitNote(art: String, wert: Int, stopp: Int): String
    val slTrendfilter: String
    val slMonatsende: String
    fun slMoreRules(n: Int): String
    val slGv: String
    val slErwartung: String
    val slGewinnfaktor: String
    val slHaltedauer: String
    val slVerlustserie: String
    val slKennzahlen: String
    val slKennzahlenText: String
    val slAndere: String
    val slAndereText: String
    fun slOthersCore(besser: Int, alle: Int): String
    val slAndereSpalte: String
    val slAndereKeine: String
    // 0.78 Rule bell, ATR distance, stop with target, evaluation of the trades (i18n/StrategieTexte.kt)
    fun st(key: String, w: List<String> = emptyList()): String
    // 0.78 Prediction markets: selection „Wichtigste“
    val pmWichtigste: String
    val pmWichtigsteAus: String
    // 0.78 Tool new analyst ratings (i18n/StufenTexte.kt)
    fun su(key: String, w: List<String> = emptyList()): String
    // 0.78 Price patterns in the stock finder (i18n/KursmusterTexte.kt) and risk rules (i18n/RisikoTexte.kt)
    fun km(key: String, w: List<String> = emptyList()): String
    fun ri(key: String, w: List<String> = emptyList()): String
    // 0.78 Sync with the Flex report (i18n/FlexTexte.kt)
    fun flex(key: String, w: List<String> = emptyList()): String
}
