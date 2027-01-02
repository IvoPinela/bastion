package dev.bastion.app.ui.design

import dev.bastion.app.ui.FloatCard
import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.RotateLeft
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.bastion.app.domain.design.PlanRoom
import dev.bastion.app.domain.design.RoomPhoto
import dev.bastion.app.domain.design.Wall
import dev.bastion.app.usecase.design.Design
import dev.bastion.feature.design.R

/** Inside a room: one photo per wall and, below, the editor that furnishes it. */
@Composable
internal fun RoomView(model: DesignViewModel, state: DesignState, design: Design, room: PlanRoom) {
    val roomId = room.id ?: return
    val photos = design.photos.filter { it.roomId == roomId }
    var wallIndex by rememberSaveable(roomId) { mutableStateOf(0) }
    val wall = Wall.entries[wallIndex]
    var target by rememberSaveable { mutableStateOf(Wall.NORTH.name) }
    var deleting by remember { mutableStateOf<RoomPhoto?>(null) }
    var noPicker by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) {
        if (it != null) model.addPhoto(roomId, Wall.valueOf(target), it)
    }
    // The newest photo of each wall.
    val shown = photos.lastOrNull { it.wall == wall }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        FloatCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AnimatedContent(
                    targetState = shown to wall,
                    transitionSpec = {
                        (scaleIn(tween(450), initialScale = 0.8f) + fadeIn(tween(450)))
                            .togetherWith(scaleOut(tween(450), targetScale = 0.8f) +
                                fadeOut(tween(450)))
                    },
                    label = "wall",
                ) { (photo, _) ->
                    Box(
                        Modifier.fillMaxWidth().aspectRatio(1.5f)
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (photo == null) Text(stringResource(R.string.design_photo_none))
                        else Photo(model, photo, Modifier.fillMaxSize())
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { wallIndex = (wallIndex + 3) % 4 }) {
                        Icon(Icons.AutoMirrored.Filled.RotateLeft,
                            stringResource(R.string.design_wall_left))
                    }
                    Text(stringResource(wallName(wall)),
                        style = MaterialTheme.typography.titleMedium)
                    IconButton(onClick = { wallIndex = (wallIndex + 1) % 4 }) {
                        Icon(Icons.AutoMirrored.Filled.RotateRight,
                            stringResource(R.string.design_wall_right))
                    }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(photos, key = { it.id }) { photo ->
                        Box(Modifier.size(96.dp, 72.dp).clickable(
                            onClickLabel = stringResource(wallName(photo.wall)),
                        ) { wallIndex = photo.wall.ordinal }) {
                            Photo(model, photo, Modifier.fillMaxSize())
                        }
                    }
                }
                Text(stringResource(R.string.design_photo_hint),
                    style = MaterialTheme.typography.bodySmall)
                OutlinedButton(
                    onClick = {
                        target = wall.name
                        try {
                            picker.launch(PickVisualMediaRequest(
                                ActivityResultContracts.PickVisualMedia.ImageOnly))
                        } catch (e: ActivityNotFoundException) {
                            noPicker = true
                        }
                    },
                    enabled = !state.busy,
                ) { Text(stringResource(R.string.design_photo_add)) }
                if (noPicker) Text(stringResource(R.string.design_no_app))
                if (shown != null) {
                    TextButton(onClick = { deleting = shown }) {
                        Text(stringResource(R.string.design_photo_delete))
                    }
                }
                if (photos.isNotEmpty()) {
                    OutlinedButton(
                        onClick = { model.suggestFurniture(roomId) },
                        enabled = state.ai == null,
                    ) { Text(stringResource(R.string.design_ai_furniture)) }
                }
            }
        }
        FurnitureEditor(model, state, design, room)
    }

    deleting?.let { photo ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.design_photo_delete)) },
            text = { Text(stringResource(R.string.design_photo_delete_text)) },
            confirmButton = {
                TextButton(onClick = {
                    model.deletePhoto(photo.id)
                    deleting = null
                }) { Text(stringResource(R.string.design_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) {
                    Text(stringResource(R.string.design_cancel))
                }
            },
        )
    }
}

private class Loaded(val bitmap: ImageBitmap?)

@Composable
private fun Photo(model: DesignViewModel, photo: RoomPhoto, modifier: Modifier) {
    val loaded by produceState<Loaded?>(null, photo.id) {
        value = Loaded(model.photo(photo.id))
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        val result = loaded
        val bitmap = result?.bitmap
        when {
            result == null -> CircularProgressIndicator()
            bitmap == null -> Text(stringResource(R.string.design_photo_unreadable))
            else -> Image(
                bitmap, stringResource(wallName(photo.wall)), Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
    }
}
