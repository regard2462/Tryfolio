package app.tryfolio.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first

// [0.86 Rueckkehr] Die zuletzt offene Karte (Blatt) kommt zurueck, wenn die App aus dem Hintergrund wieder geoeffnet wird.
//
// 1. Ueberlebt die Activity nur eine Neuerstellung (Prozess vom System beendet, Konfigurationswechsel), stellt Android den
//    gespeicherten Zustand wieder her. Der Seitenstapel (Seitenstapel.kt) tut das schon, die Karten taten es nicht: Ihr
//    "offen"-Merker lag in remember. rememberBlattOffen haelt ihn in rememberSaveable.
// 2. Fehlt der gespeicherte Zustand (Prozess beendet, App aus der Uebersicht der letzten Apps geoeffnet), liegt ein kleiner
//    Merker auf der Platte: Seiten des Stapels und Schluessel der offenen Karten. Er gilt nur beim Oeffnen aus der Uebersicht
//    der letzten Apps (FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) und nur bis 30 Minuten nach dem Verlassen. Ein Start vom
//    Starter-Symbol, nach laengerer Abwesenheit oder aus einem Widget beginnt normal.
// 3. Mit App-Sperre kommt die Karte erst nach dem Entsperren.
object RueckkehrMemo {
    // So lange nach dem Verlassen der App kommt die Karte noch zurueck
    const val FRIST_MS = 30L * 60_000L

    // Zeit des letzten Stands, Seiten des Stapels (unten zuerst) und Schluessel der offenen Karten
    class Stand(val zeit: Long, val routen: List<String>, val karten: Set<String>) {
        fun leer(): Boolean = routen.isEmpty() && karten.isEmpty()
    }

    // Reine Entscheidung: Wird der gemerkte Stand wiederhergestellt?
    // hatGespeichertenZustand: Android hat den Zustand der Activity selbst wiederhergestellt, dann ist der Merker unnoetig.
    // ausWidget: Start durch ein Widget oder einen Sprung, die ihr eigenes Ziel haben.
    fun wiederherstellen(stand: Stand?, jetzt: Long, ausUebersicht: Boolean, hatGespeichertenZustand: Boolean, ausWidget: Boolean = false): Boolean {
        if (stand == null || stand.leer()) return false
        if (hatGespeichertenZustand || ausWidget || !ausUebersicht) return false
        val alter = jetzt - stand.zeit
        return alter in 0..FRIST_MS
    }

    fun kodieren(s: Stand): String = buildString {
        append(s.zeit).append('\n')
        append(s.routen.joinToString("\t")).append('\n')
        append(s.karten.joinToString("\t"))
    }

    fun dekodieren(text: String?): Stand? {
        if (text.isNullOrBlank()) return null
        val z = text.split('\n')
        val zeit = z.getOrNull(0)?.trim()?.toLongOrNull() ?: return null
        fun liste(i: Int) = z.getOrNull(i).orEmpty().split('\t').filter { it.isNotBlank() }
        return Stand(zeit, liste(1), liste(2).toSet())
    }

    // Schreibt den Merker (Android: SharedPreferences). Auf dem Desktop und in iOS gibt es keinen.
    var speicher: ((String) -> Unit)? = null

    // Karten, die nach dem Start noch zu oeffnen sind, und Seiten, die der Stapel noch aufbauen soll
    private var offeneKarten = LinkedHashSet<String>()
    private var wartendeKarten = LinkedHashSet<String>()
    var wartendeRouten: List<String> = emptyList()
        private set
    private var routen: List<String> = emptyList()
    private var zeit = 0L

    // false, solange die App gesperrt ist (AppNav setzt es): Karten kommen erst nach dem Entsperren
    var frei by mutableStateOf(false)

    // Beim Start: Stand uebernehmen, wenn die Entscheidung es erlaubt
    fun laden(stand: Stand?, jetzt: Long, ausUebersicht: Boolean, hatGespeichertenZustand: Boolean, ausWidget: Boolean = false) {
        wartendeKarten.clear()
        wartendeRouten = emptyList()
        if (!wiederherstellen(stand, jetzt, ausUebersicht, hatGespeichertenZustand, ausWidget) || stand == null) return
        wartendeKarten.addAll(stand.karten)
        wartendeRouten = stand.routen
    }

    // Die wartenden Seiten einmal abholen (der Stapel baut sie auf)
    fun routenAbholen(): List<String> = wartendeRouten.also { wartendeRouten = emptyList() }

    // Wartet noch eine Karte mit diesem Schluessel? Dann gehoert sie jetzt geoeffnet (einmal).
    fun kartenAbholen(schluessel: String): Boolean = wartendeKarten.remove(schluessel)

    fun kartenMelden(schluessel: String, offen: Boolean) {
        val geaendert = if (offen) offeneKarten.add(schluessel) else offeneKarten.remove(schluessel)
        if (geaendert) sichern(System.currentTimeMillis())
    }

    fun routenMelden(neu: List<String>) {
        if (neu == routen) return
        routen = neu
        sichern(System.currentTimeMillis())
    }

    // Beim Verlassen der App die Zeit auffrischen, damit die Frist ab dem Verlassen zaehlt
    fun beimVerlassen(jetzt: Long) = sichern(jetzt)

    private fun sichern(jetzt: Long) {
        zeit = jetzt
        // Karten, die noch auf ihre Seite warten, bleiben im Merker, sonst ginge der Stand beim ersten Aufbau verloren
        speicher?.invoke(kodieren(Stand(zeit, routen.ifEmpty { wartendeRouten }, LinkedHashSet(offeneKarten).also { it.addAll(wartendeKarten) })))
    }

    // Nur fuer Tests
    internal fun zuruecksetzen() {
        offeneKarten = LinkedHashSet(); wartendeKarten = LinkedHashSet(); wartendeRouten = emptyList(); routen = emptyList(); zeit = 0L
        speicher = null; frei = false
    }
}

// Merker "Karte offen" statt remember { mutableStateOf(false) }: bleibt bei Neuerstellung der Activity erhalten und
// kommt nach dem Entsperren aus dem Merker auf der Platte zurueck. schluessel benennt die Karte, etwa "BlasenKarte:rueckblick".
@Composable
fun rememberBlattOffen(schluessel: String): MutableState<Boolean> {
    val offen = rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(schluessel) {
        snapshotFlow { RueckkehrMemo.frei }.first { it }
        if (RueckkehrMemo.kartenAbholen(schluessel)) offen.value = true
    }
    LaunchedEffect(offen, schluessel) {
        snapshotFlow { offen.value }.collect { RueckkehrMemo.kartenMelden(schluessel, it) }
    }
    return offen
}
