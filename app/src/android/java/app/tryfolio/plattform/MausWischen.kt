package app.tryfolio.plattform

import androidx.compose.foundation.pager.PagerState
import androidx.compose.ui.Modifier

// On the phone the finger swipes, the pager can do that itself. The mouse variant is in the desktop module.
@Suppress("UnusedReceiverParameter", "UNUSED_PARAMETER")
fun Modifier.mausWischen(pager: PagerState): Modifier = this
