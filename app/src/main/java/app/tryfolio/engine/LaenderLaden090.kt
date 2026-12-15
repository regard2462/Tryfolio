package app.tryfolio.engine

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

// [0.90] Laenderblatt: Quellen parallel laden und jedes Teilergebnis sofort abliefern. Vorher wartete das Blatt auf die
// langsamste der 23 Weltbank-Reihen (je Reihe ein Abruf fuer alle Laender, eine Reihe antwortet zeitweise erst nach 30 bis
// 70 Sekunden oder gar nicht), dazu liefen alle Abrufe durch dieselbe Host-Schleuse mit drei Plaetzen. Jetzt steht alles, was
// da ist, sofort im Blatt; nach FRIST_MS ohne Antwort kennzeichnet eine Zeile die langsame Quelle.
object LaenderLaden090 {

    // Nach dieser Zeit ohne vollstaendige Antwort steht der Hinweis auf die langsame Quelle (Millisekunden).
    const val FRIST_MS = 4_000L

    enum class Stand { LAEDT, LANGSAM, AUSGEFALLEN, FERTIG }

    // offen: noch ohne Antwort, ausgefallen: ohne Daten beendet. Vor Ablauf der Frist keine Meldung.
    fun stand(verstrichenMs: Long, offen: Int, ausgefallen: Int): Stand = when {
        offen > 0 -> if (verstrichenMs >= FRIST_MS) Stand.LANGSAM else Stand.LAEDT
        ausgefallen > 0 -> Stand.AUSGEFALLEN
        else -> Stand.FERTIG
    }

    // Startet alle Quellen gleichzeitig; fertig(name, ergebnis) kommt je Quelle, sobald sie antwortet (null: ohne Daten).
    // Ein Abbruch der Coroutine geht nach oben, jede andere Ausnahme zaehlt als Quelle ohne Daten.
    suspend fun <T> sammeln(quellen: List<Pair<String, suspend () -> T?>>, fertig: (String, T?) -> Unit) = coroutineScope {
        for ((name, holen) in quellen) {
            launch {
                val r = try { holen() } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
                fertig(name, r)
            }
        }
    }
}
