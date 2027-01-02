package dev.bastion.app.ui

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.bastion.app.domain.MAX_ZOOM
import dev.bastion.app.domain.MIN_ZOOM
import dev.bastion.app.domain.TILE_SIZE
import dev.bastion.app.domain.fittingZoom
import dev.bastion.app.domain.project
import dev.bastion.app.domain.tiles
import dev.bastion.core.ui.R
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Something to show on the map, known only by its postal code. */
data class Wanted(val name: String, val postalCode: String, val mine: Boolean)

private data class Pin(val name: String, val position: Pair<Double, Double>, val mine: Boolean)

private val HEIGHT = 300.dp

/** A map inside the app: this house and the comparable ones that have a postal code. */
@Composable
fun HouseMap(wanted: List<Wanted>, locate: suspend (String) -> Pair<Double, Double>?) {
    // Null while the positions are being asked for.
    val pins by produceState<List<Pin>?>(null, wanted) {
        value = wanted.mapNotNull { place ->
            locate(place.postalCode)?.let { Pin(place.name, it, place.mine) }
        }
    }
    FloatCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.map_title), style = MaterialTheme.typography.titleMedium)
            val found = pins
            when {
                found == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                found.isEmpty() -> Text(stringResource(R.string.map_empty))
                else -> TileMap(found)
            }
        }
    }
}

@Composable
private fun TileMap(pins: List<Pin>) {
    var step by remember { mutableStateOf(0) }
    var moved by remember { mutableStateOf(Offset.Zero) }
    // Map pixels are drawn a little larger than screen pixels, so that names stay readable.
    val scale = (LocalDensity.current.density * 0.6f).coerceAtLeast(1f)
    BoxWithConstraints(
        Modifier.fillMaxWidth().height(HEIGHT).clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant).clipToBounds()
            .pointerInput(Unit) {
                detectDragGestures { change, drag ->
                    change.consume()
                    moved += drag
                }
            },
    ) {
        val width = (constraints.maxWidth / scale).toDouble()
        val height = with(LocalDensity.current) { HEIGHT.toPx() / scale }.toDouble()
        val points = pins.map { it.position }
        val zoom = (fittingZoom(points, width - 60, height - 90) + step)
            .coerceIn(MIN_ZOOM, MAX_ZOOM)
        val spots = points.map { project(it.first, it.second, zoom) }
        val left = (spots.minOf { it.x } + spots.maxOf { it.x }) / 2 - width / 2 - moved.x / scale
        val top = (spots.minOf { it.y } + spots.maxOf { it.y }) / 2 - height / 2 - moved.y / scale
        // One pixel more, so that rounding leaves no thin gaps between tiles.
        val side = with(LocalDensity.current) { (TILE_SIZE * scale + 1).toDp() }
        tiles(zoom, left, top, width, height).forEach { tile ->
            androidx.compose.runtime.key(zoom, tile.column, tile.row) {
                val picture = tilePicture(zoom, tile.column, tile.row)
                if (picture != null) {
                    Image(picture, null, Modifier.offset {
                        IntOffset((tile.x * scale).roundToInt(), (tile.y * scale).roundToInt())
                    }.requiredSize(side))
                }
            }
        }
        // The owner's house is drawn last, on top of the others.
        pins.sortedBy { it.mine }.forEach { pin ->
            val spot = project(pin.position.first, pin.position.second, zoom)
            Marker(pin, ((spot.x - left) * scale).toFloat(), ((spot.y - top) * scale).toFloat())
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.map_credit), Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall)
        IconButton(onClick = { step = (step - 1).coerceAtLeast(-8); moved = Offset.Zero }) {
            Icon(Icons.Filled.Remove, stringResource(R.string.map_zoom_out))
        }
        IconButton(onClick = { step = (step + 1).coerceAtMost(3); moved = Offset.Zero }) {
            Icon(Icons.Filled.Add, stringResource(R.string.map_zoom_in))
        }
    }
    Text(stringResource(R.string.map_note), style = MaterialTheme.typography.bodySmall)
}

/** A name above an arrow that ends on the exact spot. */
@Composable
private fun Marker(pin: Pin, x: Float, y: Float) {
    val colour = if (pin.mine) Color(0xFFC62828) else Color(0xFF1565C0)
    val density = LocalDensity.current
    val width = 160.dp
    val height = 56.dp
    Column(
        Modifier.offset {
            with(density) {
                IntOffset((x - width.toPx() / 2).roundToInt(), (y - height.toPx()).roundToInt())
            }
        }.size(width, height),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Bottom,
    ) {
        Box(Modifier.clip(RoundedCornerShape(12.dp)).background(colour)
            .padding(horizontal = 8.dp, vertical = 2.dp)) {
            Text(pin.name.take(20), color = Color.White, maxLines = 1,
                style = MaterialTheme.typography.labelMedium)
        }
        Icon(Icons.Filled.LocationOn, null, Modifier.size(24.dp), tint = colour)
    }
}

@Composable
private fun tilePicture(zoom: Int, column: Int, row: Int): ImageBitmap? {
    val context = LocalContext.current.applicationContext
    val picture by produceState<ImageBitmap?>(null, zoom, column, row) {
        value = withContext(Dispatchers.IO) { loadTile(context, zoom, column, row) }
    }
    return picture
}

/** Kept on the phone for 30 days, as OpenStreetMap asks: fewer requests to its server. */
private fun loadTile(context: Context, zoom: Int, column: Int, row: Int): ImageBitmap? {
    val kept = File(context.cacheDir, "tiles/$zoom-$column-$row.png")
    val fresh = kept.exists() &&
        System.currentTimeMillis() - kept.lastModified() < 30L * 24 * 60 * 60 * 1000
    if (!fresh) {
        try {
            val url = URL("https://tile.openstreetmap.org/$zoom/$column/$row.png")
            val connection = url.openConnection() as HttpURLConnection
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            // A name for the program, with nothing about the person.
            connection.setRequestProperty("User-Agent", "Bastion-home-app/1.0")
            try {
                if (connection.responseCode == 200) {
                    val bytes = connection.inputStream.use { it.readBytes() }
                    kept.parentFile?.mkdirs()
                    kept.writeBytes(bytes)
                }
            } finally {
                connection.disconnect()
            }
        } catch (e: IOException) {
            // Without network an older copy is still shown.
        }
    }
    if (!kept.exists()) return null
    return BitmapFactory.decodeFile(kept.path)?.asImageBitmap()
}
