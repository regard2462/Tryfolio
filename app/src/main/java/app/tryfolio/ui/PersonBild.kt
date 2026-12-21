package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.engine.KongressBestand
import app.tryfolio.i18n.S
import app.tryfolio.market.Personenbilder
import app.tryfolio.market.Personeninfo
import app.tryfolio.plattform.LogoBild

// Profile pictures for copytrading: assignment by a person's key.
internal object Fotos {

    // Photo for a key as when following: „k:Nachname|Vorname|ST“ (House of Representatives, more precise with
    // wahlkreis), „n:Nachname|Vorname“ (Senate), „r:trump“ (government), „i:buffett“ (investors).
    fun von(state: AppState, key: String, wahlkreis: String? = null): Personenbilder.Foto? {
        val b = state.bilder ?: return null
        val teile = key.substringAfter(':').split('|')
        return when (key.substringBefore(':')) {
            "k" -> state.kongressVerzeichnis()?.haus(teile[0], wahlkreis?.takeIf { it.length >= 2 } ?: teile.getOrElse(2) { "" }, teile.getOrElse(1) { "" })?.let { b.fotoVon(it.mitglied.id) } ?: b.haus(teile[0], wahlkreis?.takeIf { it.length >= 2 } ?: teile.getOrElse(2) { "" }, teile.getOrElse(1) { "" })
            "n" -> state.kongressVerzeichnis()?.senat(teile[0], teile.getOrElse(1) { "" })?.let { b.fotoVon(it.mitglied.id) } ?: b.senator(teile[0], teile.getOrElse(1) { "" })
            // Further government members (since 5.92) under their ID („o:bessent-scott“)
            "r", "i", "o" -> b.person(teile[0])
            else -> null
        }
    }

    fun nachweis(f: Personenbilder.Foto): String =
        if (f.logo) S.copyLogoCredit(f.quelle)
        else if (f.kongress) S.copyPhotoCongress
        else S.copyPhotoCredit(f.autor.ifBlank { "Wikimedia Commons" }, f.lizenz)
}

// Short info on a person (since 5.92): party, chamber, state, since when, committees. Keys as for photos;
// representatives and senators via their Bioguide ID, president, vice president and government via their ID.
internal object Infos {
    private val daten: Personeninfo? by lazy {
        runCatching { Personeninfo.lesen(app.tryfolio.market.Daten.text("copytrading/personen.json")) }.getOrNull()
    }

    // President and vice president belong to the Republicans (fixed, the file only lists Congress).
    private val REGIERUNG: Map<String, String> get() = app.tryfolio.market.RegierungOge.amt.let { mapOf(it.praesidentId to "R", it.vizeId to "R") }

    fun von(state: AppState, key: String, wahlkreis: String? = null): Personeninfo.Info? {
        val d = daten
        val b = state.bilder
        val teile = key.substringAfter(':').split('|')
        return when (key.substringBefore(':')) {
            "k" -> state.kongressVerzeichnis()?.haus(teile[0], wahlkreis?.takeIf { it.length >= 2 } ?: teile.getOrElse(2) { "" }, teile.getOrElse(1) { "" })?.let { ausBestand(state, it, d) }
                ?: b?.hausId(teile[0], wahlkreis?.takeIf { it.length >= 2 } ?: teile.getOrElse(2) { "" }, teile.getOrElse(1) { "" })?.let { d?.p?.get(it) }
            "n" -> state.kongressVerzeichnis()?.senat(teile[0], teile.getOrElse(1) { "" })?.let { ausBestand(state, it, d) }
                ?: b?.senatorId(teile[0], teile.getOrElse(1) { "" })?.let { d?.p?.get(it) }
            "r" -> REGIERUNG[teile[0]]?.let { Personeninfo.Info(pa = it) }
            "o" -> d?.x?.get(teile[0])
            else -> null
        }
    }

    // From the holdings of the members of Congress (5.96). Committees from the loaded data, otherwise from personen.json;
    // former members without committees, but with the end of membership.
    private fun ausBestand(state: AppState, t: KongressBestand.Treffer, d: Personeninfo?): Personeninfo.Info {
        val m = t.mitglied
        val geladen = state.kongressMitglieder()?.a.orEmpty()
        val a = when {
            t.ehemalig -> emptyList()
            geladen.isNotEmpty() -> geladen[m.id].orEmpty()
            else -> d?.p?.get(m.id)?.takeIf { it.k == m.k }?.a.orEmpty()
        }
        return Personeninfo.Info(pa = m.pa, k = m.k, st = m.st, d = m.d, seit = m.seit, a = a, bis = if (t.ehemalig) m.bis else "")
    }

    // Short form for lists: „Dem. · CA-11“.
    fun kurz(i: Personeninfo.Info?): String? = i?.pa?.takeIf { it.isNotBlank() }?.let { S.parteiKurz(it) }

    // Period for lists for former members (5.96): „2019 bis 2027“ (2019 to 2027).
    fun zeitraum(i: Personeninfo.Info?): String? = i?.bisJahr?.let { bis -> i.seitJahr?.let { S.amtZeitraum(it, bis) } }

    // Line below the name on a person's page: party, state and district, since when.
    fun zeile(i: Personeninfo.Info): String = listOfNotNull(
        i.pa.takeIf { it.isNotBlank() }?.let { S.parteiLang(it) },
        i.st.takeIf { it.isNotBlank() }?.let { st ->
            val name = S.usStaat(st, Personeninfo.STAATEN[st] ?: st)
            if (i.k == "rep" && i.d != null && i.d > 0) S.wahlkreisVon(name, i.d) else name
        },
        // For former members (5.96) the period of membership, otherwise the start.
        i.bisJahr?.let { bis -> i.seitJahr?.let { von -> S.kammerZeitraum(i.k == "sen", von, bis) } } ?: i.seitJahr?.let { S.kammerSeit(i.k == "sen", it) },
    ).joinToString("  ")
}

// Party, state and committees below the header picture of a person (since 5.92). Committees as bullet points, function
// in parentheses; more than four behind „Mehr“ (more).
@Composable
internal fun PersonInfoBlock(i: Personeninfo.Info?) {
    if (i == null) return
    val zeile = Infos.zeile(i)
    androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)) {
        if (zeile.isNotBlank()) PunktText(zeile, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
        val a = i.ausschuesse
        if (a.isNotEmpty()) {
            Text(if (app.tryfolio.engine.Runde9a.nurAusschuesse(a.map { it.first })) S.ausschuesse else app.tryfolio.i18n.Runde9aTexte.t("ausschuss.gremien"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
            val punkte = a.joinToString("\n") { (name, funktion) -> "• " + app.tryfolio.engine.Runde9a.ausschussName(name, app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE) + (S.ausschussFunktion(funktion)?.let { " ($it)" } ?: "") }
            AufklappText(punkte, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface, nachZeile = a.size > 4)
        }
    }
}

// Round profile picture; without a picture (or if it does not load) the initials.
@Composable
internal fun PersonBild(foto: Personenbilder.Foto?, name: String, size: Int = 38, initialen: String? = null) {
    var fehler by remember(foto?.adresse) { mutableStateOf(false) }
    var mitErsatz by remember(foto?.adresse) { mutableStateOf(false) }
    if (foto == null || foto.adresse.isBlank() || fehler || Vorfuehrung.aktiv) {
        // People stay in color even in black and white
        InstrumentAvatar(name, name, size, farbig = true, beschriftung = initialen)
        return
    }
    // Company logos whole on a light background and according to the logo setting, photos in the original
    if (foto.logo) {
        SymbolBild(if (mitErsatz) foto.ersatz else foto.adresse, name, size.dp, CircleShape, androidx.compose.ui.graphics.Color.White, (size / 5).dp,
            ContentScale.Fit, immerSymbol = true) { if (!mitErsatz && foto.ersatz.isNotBlank()) mitErsatz = true else fehler = true }
        return
    }
    // Photos fill the circle
    Box(Modifier.size(size.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
        LogoBild(
            url = if (mitErsatz) foto.ersatz else foto.adresse,
            contentDescription = name,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
            onSuccess = {},
            onError = { if (!mitErsatz && foto.ersatz.isNotBlank()) mitErsatz = true else fehler = true },
        )
    }
}

// Large profile picture at the top of a person's page, next to it author and license.
@Composable
internal fun PersonKopfbild(foto: Personenbilder.Foto?, name: String) {
    if (foto == null) return
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        PersonBild(foto, name, size = 72)
        Spacer(Modifier.width(14.dp))
        Text(Fotos.nachweis(foto), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
