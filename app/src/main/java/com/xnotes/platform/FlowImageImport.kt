package com.xnotes.platform

import com.xnotes.core.model.ImageData
import com.xnotes.core.pal.ImageCodec
import com.xnotes.core.text.FlowImage
import java.io.File
import java.io.InputStream
import java.util.UUID

/** Stage the encoded source for the flow renderer and the next bundle save. */
fun readFlowImage(
    dir: File,
    codec: ImageCodec,
    copy: (InputStream, java.io.OutputStream) -> Unit = { input, output -> input.copyTo(output) },
    open: () -> InputStream?,
): FlowImage? {
    val file = runCatching { File.createTempFile("img", null, dir) }.getOrNull() ?: return null
    val image = runCatching {
        val input = open() ?: return@runCatching null
        input.use { source -> file.outputStream().use { copy(source, it) } }
        val size = codec.probeFile(file.path)?.takeIf { it.width > 0 && it.height > 0 } ?: return@runCatching null
        val turn = ImageDecoder.exifTurn(file.path)
        val nativeWidth = if (turn % 180 == 0) size.width else size.height
        FlowImage(
            UUID.randomUUID().toString(), ImageData(file, size.width, size.height), turn,
            nativeWidth.toDouble().coerceIn(FlowImage.MIN_WIDTH, 420.0),
        )
    }.getOrNull()
    if (image == null) file.delete()
    return image
}
