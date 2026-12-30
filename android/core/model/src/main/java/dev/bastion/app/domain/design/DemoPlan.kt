package dev.bastion.app.domain.design

import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater

/** A simple black and white plan with these rooms, as PNG, for the demo. */
fun demoPlanPng(rects: List<PlanRect>, width: Int = 600, height: Int = 450): ByteArray {
    val stride = width + 1 // each row starts with its filter byte, zero
    val pixels = ByteArray(stride * height) { if (it % stride == 0) 0 else 0xFA.toByte() }

    fun fill(x0: Int, y0: Int, x1: Int, y1: Int, shade: Int) {
        for (y in maxOf(y0, 0) until minOf(y1, height)) {
            for (x in maxOf(x0, 0) until minOf(x1, width)) {
                pixels[y * stride + 1 + x] = shade.toByte()
            }
        }
    }

    val wall = 4
    val door = 36
    for (r in rects) {
        val x0 = Math.rint(r.x * width).toInt()
        val y0 = Math.rint(r.y * height).toInt()
        val x1 = Math.rint((r.x + r.w) * width).toInt()
        val y1 = Math.rint((r.y + r.h) * height).toInt()
        fill(x0, y0, x1, y0 + wall, 0x33)
        fill(x0, y1 - wall, x1, y1, 0x33)
        fill(x0, y0, x0 + wall, y1, 0x33)
        fill(x1 - wall, y0, x1, y1, 0x33)
        val middle = (x0 + x1) / 2
        fill(middle - door / 2, y1 - wall, middle + door / 2, y1, 0xFA)
    }

    val out = ByteArrayOutputStream()
    fun int(value: Int) = byteArrayOf(
        (value ushr 24).toByte(), (value ushr 16).toByte(), (value ushr 8).toByte(),
        value.toByte(),
    )
    fun chunk(kind: String, body: ByteArray) {
        val named = kind.toByteArray(Charsets.US_ASCII) + body
        out.write(int(body.size))
        out.write(named)
        out.write(int(CRC32().apply { update(named) }.value.toInt()))
    }
    out.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
    chunk("IHDR", int(width) + int(height) + byteArrayOf(8, 0, 0, 0, 0))
    val deflater = Deflater(9).apply { setInput(pixels); finish() }
    val packed = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (!deflater.finished()) packed.write(buffer, 0, deflater.deflate(buffer))
    deflater.end()
    chunk("IDAT", packed.toByteArray())
    chunk("IEND", ByteArray(0))
    return out.toByteArray()
}
