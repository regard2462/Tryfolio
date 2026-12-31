package app.tryfolio.plattform

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap

// PNG or JPEG data as an image; null if it cannot be read.
fun decodePngImage(daten: ByteArray): ImageBitmap? = runCatching { org.jetbrains.skia.Image.makeFromEncoded(daten).toComposeImageBitmap() }.getOrNull()
