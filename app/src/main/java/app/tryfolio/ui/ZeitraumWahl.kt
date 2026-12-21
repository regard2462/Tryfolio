package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.EditCalendar
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import app.tryfolio.ui.umbruch.Text
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.Zeitraum
import app.tryfolio.i18n.S
import java.time.LocalDate
import java.time.ZoneId

@Composable
fun PeriodButton(aktiv: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(38.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (aktiv) MaterialTheme.colorScheme.surfaceContainerHigh else Color.Transparent)
            .clickable(role = Role.Tab, onClick = onClick)
            .semantics { contentDescription = S.zeitraumEigener },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Outlined.EditCalendar, null, modifier = Modifier.size(21.dp),
            tint = if (aktiv) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// A single day is shown with its date only.
fun dateRangeText(vonTag: Long, bisTag: Long): String {
    // Noon UTC falls on the same calendar day in every time zone.
    fun dayOf(t: Long) = Fmt.date(t * Zeitraum.TAG + Zeitraum.TAG / 2)
    return if (vonTag == bisTag) dayOf(vonTag) else S.toolDrawdownRange(dayOf(minOf(vonTag, bisTag)), dayOf(maxOf(vonTag, bisTag)))
}

// Start and end as days since 1970, at most today. Without a selected end the single day applies.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateRangeDialog(vonTag: Long, bisTag: Long, onDismiss: () -> Unit, onApply: (Long, Long) -> Unit) {
    val heute = remember { LocalDate.now(ZoneId.systemDefault()).toEpochDay() }
    val jahr = remember(heute) { LocalDate.ofEpochDay(heute).year }
    val st = rememberDateRangePickerState(
        initialSelectedStartDateMillis = (if (vonTag > 0) vonTag else heute - 91) * Zeitraum.TAG,
        initialSelectedEndDateMillis = (if (bisTag > 0) bisTag else heute) * Zeitraum.TAG,
        yearRange = 1970..jahr,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean = utcTimeMillis / Zeitraum.TAG <= heute
            override fun isSelectableYear(year: Int): Boolean = year <= jahr
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(enabled = st.selectedStartDateMillis != null, onClick = {
                val von = st.selectedStartDateMillis ?: return@TextButton
                val bis = st.selectedEndDateMillis ?: von
                onApply(von / Zeitraum.TAG, bis / Zeitraum.TAG)
            }) { Text(S.apply) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(S.cancel) } },
    ) {
        DateRangePicker(
            state = st,
            modifier = Modifier.weight(1f),
            title = { Text(S.zeitraumTitel, Modifier.padding(start = 24.dp, end = 12.dp, top = 16.dp)) },
            headline = {
                // One line with "bis" (to), date as everywhere in the app; missing end or start as placeholder
                fun dayOf(ms: Long?) = ms?.let { Fmt.date(it / Zeitraum.TAG * Zeitraum.TAG + Zeitraum.TAG / 2) }
                val von = dayOf(st.selectedStartDateMillis)
                val bis = dayOf(st.selectedEndDateMillis)
                Text(
                    S.toolDrawdownRange(von ?: S.zeitraumStart, bis ?: S.zeitraumEnde),
                    Modifier.padding(start = 24.dp, end = 12.dp, bottom = 12.dp),
                    style = MaterialTheme.typography.titleMedium,
                    color = if (von == null || bis == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1, softWrap = false,
                )
            },
        )
    }
}
