package app.tryfolio.ui

import androidx.compose.runtime.Composable

// Table of contents bar of the security page's background section (0.81): small pills, one per topic with data, a tap scrolls
// to the first item of the topic. The list's items keep order and keys; the bar only reads which
// models are there (SeitenMerker) and searches for the keys in the list.

// A topic of the bar: the ids of its sections (listSection) and additional fixed keys at the start of the topic
internal class SprungZiel(val thema: HintergrundThema, val ids: List<String>, val schluessel: List<String> = emptyList())

// Which sections belong to which topic (ids as in the section functions of the cards)
internal fun jumpTargets(): List<SprungZiel> = listOf(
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

// Does the key of a list item match this target? Items are called "<kennung>-kopf", "-kern", "-titel", "-vor",
// "<kennung>-<zeile>" and so on.
internal fun matchesJumpTarget(z: SprungZiel, key: Any?): Boolean {
    val k = key as? String ?: return false
    // The loading items („struktur-lader“, „konzern-lader“) and placeholders have no content to jump to
    if (k.endsWith("-lader") || k.endsWith("-platzhalter")) return false
    return k in z.schluessel || z.ids.any { k.startsWith("$it-") }
}

// [7b] The topics for which a model already exists (the same as the pills of the jump bar), in the order of the bar.
// After loading, the header of the background names exactly these topics, before that the possible ones.
@Composable
internal fun backgroundTopicsWithData(merker: SeitenMerker, themen: List<HintergrundThema>): List<HintergrundThema> =
    jumpTargets().filter { z -> z.thema in themen && z.ids.any { merker.zustand<ListenModell?>("modell/$it") { null }.value != null } }.map { it.thema }
