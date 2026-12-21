package app.tryfolio.plattform

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap

// PNG or JPEG data as an image; null if it cannot be read.
fun decodePngImage(daten: ByteArray): ImageBitmap? = runCatching { BitmapFactory.decodeByteArray(daten, 0, daten.size)?.asImageBitmap() }.getOrNull()
