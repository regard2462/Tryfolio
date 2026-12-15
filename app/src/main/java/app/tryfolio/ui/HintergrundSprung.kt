package app.tryfolio.ui

import androidx.compose.runtime.Composable

// Inhaltsleiste des Hintergrund-Abschnitts der Wertpapierseite (0.81): kleine Pillen, eine je Thema mit Daten, ein Tipp rollt
// zum ersten Eintrag des Themas. Die Einträge der Liste behalten Reihenfolge und Schlüssel; die Leiste liest nur, welche
// Modelle da sind (SeitenMerker), und sucht die Schlüssel in der Liste.

// Ein Thema der Leiste: die Kennungen seiner Abschnitte (listenAbschnitt) und zusätzliche feste Schlüssel am Anfang des Themas
internal class SprungZiel(val thema: HintergrundThema, val ids: List<String>, val schluessel: List<String> = emptyList())

// Welche Abschnitte zu welchem Thema gehören (Kennungen wie in den Abschnittsfunktionen der Karten)
internal fun sprungZiele(): List<SprungZiel> = listOf(
    SprungZiel(HintergrundThema.TRENDS, listOf("trends")),
    SprungZiel(HintergrundThema.FINANZIERUNG, listOf("kyf")),
    SprungZiel(HintergrundThema.KETTE, listOf("kyk", "kybtc")),
    SprungZiel(HintergrundThema.HANDELNDE, listOf("handelnde", "ukreg"), listOf("uk-kopf")),
    SprungZiel(
        HintergrundThema.FUEHRUNG,
        listOf("bafin-eigen", "bafin-einstieg", "bafin-verkauft", "eu", "eu-einstieg", "eu-verkauft", "sec-eigen", "sec-einstieg", "sec-verkauft", "sec-best", "f144", "fnpx", "vg"),
        listOf("insider-impreis"),
    ),
    SprungZiel(HintergrundThema.HALTER, listOf("halter", "bafin-gross", "f13", "etfrw", "sr")),
    SprungZiel(HintergrundThema.STRUKTUR, listOf("struktur", "konzern")),
    SprungZiel(HintergrundThema.FDA, listOf("fda-kopf", "fda-zul", "fda-rueck", "fda-fuss")),
    SprungZiel(HintergrundThema.BEHOERDEN, listOf("beh", "lobby")),
    SprungZiel(HintergrundThema.ACHTK_WARN, listOf("achtk-warn")),
    SprungZiel(HintergrundThema.ACHTK_DEAL, listOf("achtk-deal")),
    SprungZiel(HintergrundThema.STUDIEN, listOf("stu-kopf", "stu-bald", "stu-fertig")),
    SprungZiel(HintergrundThema.FAHRZEUGE, listOf("fz-kopf", "fz-rueck", "fz-unter")),
    SprungZiel(HintergrundThema.PRODUKTE, listOf("pr-liste")),
    SprungZiel(HintergrundThema.BESCHWERDEN, listOf("bs-link")),
)

// Passt der Schlüssel eines Listeneintrags zu diesem Ziel? Einträge heißen "<kennung>-kopf", "-kern", "-titel", "-vor",
// "<kennung>-<zeile>" und so weiter.
internal fun passtZuZiel(z: SprungZiel, key: Any?): Boolean {
    val k = key as? String ?: return false
    // Die Ladeeintraege („struktur-lader“, „konzern-lader“) und Platzhalter haben keinen Inhalt zum Hinspringen
    if (k.endsWith("-lader") || k.endsWith("-platzhalter")) return false
    return k in z.schluessel || z.ids.any { k.startsWith("$it-") }
}

// [7b] Die Themen, zu denen schon ein Modell vorliegt (dieselben wie die Pillen der Sprungleiste), in der Reihenfolge der Leiste.
// Der Kopf des Hintergrunds nennt nach dem Laden genau diese Themen, davor die möglichen.
@Composable
internal fun hintergrundThemenMitDaten(merker: SeitenMerker, themen: List<HintergrundThema>): List<HintergrundThema> =
    sprungZiele().filter { z -> z.thema in themen && z.ids.any { merker.zustand<ListenModell?>("modell/$it") { null }.value != null } }.map { it.thema }
