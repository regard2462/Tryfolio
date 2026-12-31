package app.tryfolio.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.data.Lang
import app.tryfolio.engine.QuellenGruppen
import app.tryfolio.engine.Quellenrang
import app.tryfolio.i18n.I18n
import app.tryfolio.plattform.Plattform
import app.tryfolio.i18n.QuellenGruppenTexte as T
import app.tryfolio.ui.umbruch.Text

// Search in the settings: a fixed index of label, keywords and page. Source and service names count as
// keywords of the pages Datenquellen and Zugaenge. Hits lead to the page.
internal object EinstellungenSucheIndex {

    data class Eintrag(val id: String, val route: String)

    // All entries; which currently apply (platform) is decided by the caller via verfuegbar
    fun listEntries(kursabruf: Boolean, mitteilungen: Boolean, bildschutz: Boolean, widgets: Boolean): List<Eintrag> = buildList {
        add(Eintrag("quellen", DATENQUELLEN))
        if (kursabruf) add(Eintrag("zugaenge", "zugaenge"))
        add(Eintrag("erweitert", PROFIL_ERWEITERT))
        add(Eintrag("zins", PROFIL_ERWEITERT_ZINS))
        add(Eintrag("aussehen", ERSCHEINUNGSBILD))
        if (mitteilungen) add(Eintrag("mitteilungen", MITTEILUNGEN))
        add(Eintrag("rueckblick", "rueckblick"))
        add(Eintrag("steuer", "tax"))
        add(Eintrag("dokumente", "documents"))
        add(Eintrag("sperre", "sperre"))
        if (bildschutz) add(Eintrag("screenshots", "screenshots"))
        if (widgets) add(Eintrag("widgets", "widgets"))
        add(Eintrag("datenstand", DATENSTAND))
        add(Eintrag("selbstabruf", "selbstabruf"))
        add(Eintrag("datenschutz", DATENSCHUTZ))
        add(Eintrag("lizenzen", LIZENZEN))
        add(Eintrag("anleitung", "guide"))
        add(Eintrag("fehlerbericht", FEHLERBERICHT))
    }

    private fun searchHaystack(id: String, deutsch: Boolean): String {
        val namen = when (id) {
            "quellen" -> Quellenrang.allSources().joinToString(" ") { it.name + " " + it.nameEn }
            "zugaenge" -> QuellenGruppen.DIENSTE.joinToString(" ") { T.text(deutsch, "d.${it.id}.name") }
            else -> ""
        }
        return (T.text(deutsch, "s.$id") + " " + T.text(deutsch, "s.$id.k") + " " + namen).lowercase()
    }

    // Hit: every word of the input occurs in label, keywords or name
    fun matchFor(eingabe: String, liste: List<Eintrag>, deutsch: Boolean): List<Eintrag> {
        val worte = eingabe.trim().lowercase().split(' ', '-').filter { it.isNotEmpty() }
        if (worte.isEmpty()) return emptyList()
        return liste.filter { e -> val h = searchHaystack(e.id, deutsch); worte.all { it in h } }
    }
}

@Composable
internal fun SettingsSearch(onNavigate: (String) -> Unit) {
    val deutsch = I18n.lang == Lang.DE
    var eingabe by rememberSaveable { mutableStateOf("") }
    val liste = remember {
        EinstellungenSucheIndex.listEntries(
            kursabruf = Plattform.kursabruf, mitteilungen = Plattform.mitteilungen,
            bildschutz = app.tryfolio.plattform.bildschutzMoeglich, widgets = app.tryfolio.plattform.Widgets.verfuegbar,
        )
    }
    val treffer = EinstellungenSucheIndex.matchFor(eingabe, liste, deutsch)
    Column(Modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = eingabe, onValueChange = { eingabe = it.take(60) }, singleLine = true, label = { Text(T.t("suche.hint")) },
            shape = RoundedCornerShape(Radius.field), modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
        )
        if (eingabe.isNotBlank()) {
            if (treffer.isEmpty()) Text(
                T.t("suche.leer"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
            treffer.forEach { e -> NavRow(T.t("s.${e.id}")) { onNavigate(e.route) } }
        }
    }
}
