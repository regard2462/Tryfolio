package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.Account
import app.tryfolio.engine.WatchBlatt
import app.tryfolio.engine.Watchlisten
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import app.tryfolio.i18n.S

// Display name of a list: the first one without its own name is called like the watchlist.
fun watchlisteName(a: Account, i: Int): String = a.watchlisten.getOrNull(i)?.name?.ifBlank { null } ?: S.watchlist

// Tab bar of the lists at the top of the watchlist: a tap pages the pager (onWaehle), a long press opens rename and delete,
// the last tab creates a new list.
@Composable
fun WatchlistenReiter(state: AppState, account: Account, pager: PagerState, modifier: Modifier = Modifier, onWaehle: (Int) -> Unit) {
    val n = account.watchlisten.size
    var menueFuer by remember { mutableStateOf<Int?>(null) }
    var namensDialog by remember { mutableStateOf<Int?>(null) }
    var loeschen by remember { mutableStateOf<Int?>(null) }
    MitlaufendeReiter(
        n + 1, { pager.currentPage + pager.currentPageOffsetFraction },
        titel = { i -> if (i < n) watchlisteName(account, i) else "+" },
        // Swiping over the tabs pages through the lists like swiping over the list
        modifier = modifier,
        wischen = Modifier.pagerZiehen(pager),
        klein = true,
        langDruecken = { i -> if (i < n) menueFuer = i },
        menue = { i ->
            DropdownMenu(
                expanded = menueFuer == i, onDismissRequest = { menueFuer = null },
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                if (state.widgetAnheftbar) DropdownMenuItem(text = { Text(S.alsWidget) }, onClick = {
                    menueFuer = null
                    val liste = account.watchlisten.getOrNull(i)
                    if (liste != null) {
                        val v = app.tryfolio.data.WidgetVorgabe.watchliste(watchlisteName(account, i), liste.symbole)
                        state.alsKategorieWidget(v.art, v.einstellung)
                    }
                })
                DropdownMenuItem(text = { Text(S.wllUmbenennen) }, onClick = { menueFuer = null; namensDialog = i })
                if (n > 1) DropdownMenuItem(text = { Text(S.delete) }, onClick = { menueFuer = null; loeschen = i })
            }
        },
    ) { i -> if (WatchBlatt.seiteFuerReiter(i, n) != null) onWaehle(i) else namensDialog = -1 }

    namensDialog?.let { i ->
        WatchlisteNameDialog(
            titel = if (i < 0) S.wllNeu else S.wllUmbenennen,
            start = if (i < 0) "" else watchlisteName(account, i),
            onDismiss = { namensDialog = null },
        ) { name ->
            namensDialog = null
            if (i < 0) state.watchlisteNeu(name) else state.watchlisteUmbenennen(i, name)
        }
    }
    loeschen?.let { i ->
        AlertDialog(
            onDismissRequest = { loeschen = null },
            title = { Text(S.wllLoeschenTitel) },
            text = { Text(S.wllLoeschenText(watchlisteName(account, i))) },
            confirmButton = { TextButton(onClick = { loeschen = null; state.watchlisteLoeschen(i) }) { Text(S.delete) } },
            dismissButton = { TextButton(onClick = { loeschen = null }) { Text(S.cancel) } },
        )
    }
}

@Composable
private fun WatchlisteNameDialog(titel: String, start: String, onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var name by remember { mutableStateOf(start) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(titel) },
        text = {
            OutlinedTextField(
                value = name, onValueChange = { name = it.take(Watchlisten.MAX_NAME) }, singleLine = true,
                label = { Text(S.wllName) },
                shape = RoundedCornerShape(Radius.field),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { onOk(name) }) { Text(S.save) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(S.cancel) } },
    )
}

// Selection of lists with check marks for a security when there are several lists (star, plus, menu after long press).
@Composable
fun WatchlistenWahlDialog(state: AppState) {
    val symbol by state.watchWahl.collectAsStateWithLifecycle()
    val s = symbol ?: return
    val konto by state.account.collectAsStateWithLifecycle()
    val wahl = remember(s) {
        mutableStateListOf<Int>().also { l ->
            val drin = Watchlisten.listenMit(state.account.value, s)
            l.addAll(if (drin.isEmpty()) setOf(state.watchAktiv.value.coerceIn(0, state.account.value.weitereListen.size)) else drin)
        }
    }
    AlertDialog(
        onDismissRequest = { state.watchWahlSchliessen() },
        title = { Text(S.wllWaehlen) },
        text = {
            androidx.compose.foundation.layout.Column {
                konto.watchlisten.indices.forEach { i ->
                    val an = i in wahl
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .clickable(role = Role.Checkbox) { if (an) wahl.remove(i) else wahl.add(i) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        androidx.compose.material3.Checkbox(checked = an, onCheckedChange = null)
                        Spacer(Modifier.width(12.dp))
                        Text(watchlisteName(konto, i), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { state.watchWaehlen(s, wahl.toSet()) }) { Text(S.save) } },
        dismissButton = { TextButton(onClick = { state.watchWahlSchliessen() }) { Text(S.cancel) } },
    )
}

// Horizontal dragging over an area next to the pager (tab bar) moves the pager along; on release it snaps
// to the page that WatchBlatt.zielSeite determines. Vertical dragging stays untouched.
@Composable
private fun Modifier.pagerZiehen(pager: PagerState): Modifier {
    val scope = rememberCoroutineScope()
    val zustand = rememberDraggableState { dx -> pager.dispatchRawDelta(-dx) }
    return this.draggable(
        state = zustand,
        orientation = Orientation.Horizontal,
        onDragStopped = { v ->
            val ziel = WatchBlatt.zielSeite(pager.currentPage, pager.currentPageOffsetFraction, -v, pager.pageCount)
            scope.launch { pager.animateScrollToPage(ziel) }
        },
    )
}
