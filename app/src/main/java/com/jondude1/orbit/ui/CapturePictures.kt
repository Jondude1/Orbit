package com.jondude1.orbit.ui

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.jondude1.orbit.data.Media
import com.jondude1.orbit.data.PhotoStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.json.JSONArray
import java.io.File

/** Pictures waiting to go on a new capture. Kept across rotation. */
class CapturePictures(
    private val read: () -> String,
    private val write: (String) -> Unit,
    private val anyPhotoState: androidx.compose.runtime.MutableState<Boolean>,
    private val busyState: androidx.compose.runtime.MutableState<Int>,
    val scope: CoroutineScope,
) {
    val photos: List<Media>
        get() = JSONArray(read()).let { a -> (0 until a.length()).map { Media.fromJson(a.getJSONObject(it)) } }
    val anyPhoto: Boolean get() = anyPhotoState.value
    val busy: Boolean get() = busyState.value > 0

    fun add(m: Media, isPhoto: Boolean) {
        write(JSONArray().apply { (photos + m).forEach { put(it.toJson()) } }.toString())
        if (isPhoto) anyPhotoState.value = true
    }

    fun remove(m: Media) {
        write(JSONArray().apply { photos.filterNot { it.id == m.id }.forEach { put(it.toJson()) } }.toString())
    }

    fun clear() {
        write("[]")
        anyPhotoState.value = false
    }

    fun import(context: android.content.Context, uri: Uri, after: () -> Unit = {}) {
        busyState.value++
        scope.launch {
            try {
                add(PhotoStore.importImage(context, uri), isPhoto = true)
            } catch (e: Exception) {
                Toast.makeText(context, e.message ?: "Couldn't add that picture", Toast.LENGTH_SHORT).show()
            } finally {
                busyState.value--
                after()
            }
        }
    }
}

@Composable
fun rememberCapturePictures(initialImages: List<Uri>): CapturePictures {
    var json by rememberSaveable { mutableStateOf("[]") }
    val anyPhoto = rememberSaveable { mutableStateOf(false) }
    val busy = remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val pics = remember { CapturePictures({ json }, { json = it }, anyPhoto, busy, scope) }
    val context = LocalContext.current
    var importedShared by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(initialImages) {
        if (!importedShared && initialImages.isNotEmpty()) {
            importedShared = true
            initialImages.take(10).forEach { pics.import(context, it) }
        }
    }
    return pics
}

/** Take a photo, pick some, or sketch, with thumbnails of what's attached. */
@Composable
fun CapturePictureRow(pics: CapturePictures) {
    val context = LocalContext.current
    var pendingCapture by rememberSaveable { mutableStateOf<String?>(null) }
    var sketching by remember { mutableStateOf(false) }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) { uris ->
        uris.forEach { pics.import(context, it) }
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = pendingCapture?.let(::File)
        pendingCapture = null
        if (ok && f != null && f.length() > 0) pics.import(context, Uri.fromFile(f)) { f.delete() } else f?.delete()
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = {
            runCatching {
                val (f, uri) = PhotoStore.newCaptureTarget(context)
                pendingCapture = f.absolutePath
                camera.launch(uri)
            }.onFailure {
                pendingCapture = null
                Toast.makeText(context, "No camera app found", Toast.LENGTH_SHORT).show()
            }
        }) {
            Icon(Icons.Rounded.PhotoCamera, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Photo")
        }
        TextButton(onClick = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
            Icon(Icons.Rounded.Image, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Pick")
        }
        TextButton(onClick = { sketching = true }) {
            Icon(Icons.Rounded.Draw, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Sketch")
        }
        if (pics.busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
    }
    val photos = pics.photos
    if (photos.isNotEmpty()) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(photos, key = { it.id }) { m ->
                Box {
                    AsyncImage(
                        model = PhotoStore.file(m),
                        contentDescription = "Attached picture",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(72.dp).clip(RoundedCornerShape(10.dp)),
                    )
                    FilledTonalIconButton(
                        onClick = { pics.remove(m) },
                        shape = CircleShape,
                        modifier = Modifier.size(24.dp).align(Alignment.TopEnd),
                    ) { Icon(Icons.Rounded.Close, "Remove picture", Modifier.size(14.dp)) }
                }
            }
        }
    }

    if (sketching) {
        SketchDialog(onDismiss = { sketching = false }, onSave = { bmp ->
            sketching = false
            pics.scope.launch {
                try {
                    pics.add(PhotoStore.saveBitmap(bmp), isPhoto = false)
                } catch (e: Exception) {
                    Toast.makeText(context, e.message ?: "Couldn't save the sketch", Toast.LENGTH_SHORT).show()
                } finally {
                    bmp.recycle()
                }
            }
        })
    }
}
