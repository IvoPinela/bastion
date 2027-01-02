package dev.bastion.app.domain

import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin

/** Web Mercator for a small map of OpenStreetMap tiles, as client/logic/geo.py. */
const val TILE_SIZE = 256
const val MIN_ZOOM = 6
const val MAX_ZOOM = 18
const val ONE_PLACE_ZOOM = 15

data class Spot(val x: Double, val y: Double)

/** Pixel position on the whole world map at this zoom. */
fun project(latitude: Double, longitude: Double, zoom: Int): Spot {
    val size = TILE_SIZE * 2.0.pow(zoom)
    val sine = sin(latitude.coerceIn(-85.0, 85.0) * PI / 180)
    return Spot((longitude + 180) / 360 * size,
        (0.5 - ln((1 + sine) / (1 - sine)) / (4 * PI)) * size)
}

/** The closest zoom at which every point fits in the window. */
fun fittingZoom(points: List<Pair<Double, Double>>, width: Double, height: Double): Int {
    if (points.size < 2) return ONE_PLACE_ZOOM
    for (zoom in ONE_PLACE_ZOOM downTo MIN_ZOOM) {
        val spots = points.map { project(it.first, it.second, zoom) }
        if (spots.maxOf { it.x } - spots.minOf { it.x } <= width &&
            spots.maxOf { it.y } - spots.minOf { it.y } <= height
        ) return zoom
    }
    return MIN_ZOOM
}

data class Tile(val column: Int, val row: Int, val x: Double, val y: Double)

/** The tiles that cover the window, each with where it goes in it. */
fun tiles(zoom: Int, left: Double, top: Double, width: Double, height: Double): List<Tile> {
    val last = (1 shl zoom) - 1
    val columns = floor(left / TILE_SIZE).toInt()..floor((left + width) / TILE_SIZE).toInt()
    val rows = floor(top / TILE_SIZE).toInt()..floor((top + height) / TILE_SIZE).toInt()
    return columns.flatMap { column ->
        rows.map { row -> Tile(column, row, column * TILE_SIZE - left, row * TILE_SIZE - top) }
    }.filter { it.column in 0..last && it.row in 0..last }
}
