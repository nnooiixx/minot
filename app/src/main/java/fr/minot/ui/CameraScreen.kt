package fr.minot.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.camera.view.PreviewView
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner

/** La photo est gardée en mémoire et rejoint directement la discussion, sans passer par la galerie. */
@Composable
fun CameraScreen(taken: (ByteArray) -> Unit, close: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val touch = rememberTouch()
    var allowed by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED) }
    var problem by remember { mutableStateOf<String?>(null) }
    var front by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        allowed = it
        if (!it) problem = "Autorise l’appareil photo dans les réglages Android."
    }
    LaunchedEffect(Unit) { if (!allowed) permission.launch(Manifest.permission.CAMERA) }
    val view = remember { PreviewView(context) }
    val capture = remember { ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build() }
    if (allowed) {
        var provider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
        LaunchedEffect(front) {
            try {
                val camera = ProcessCameraProvider.awaitInstance(context)
                provider = camera
                val preview = Preview.Builder().build().also { it.surfaceProvider = view.surfaceProvider }
                camera.unbindAll()
                camera.bindToLifecycle(owner, if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA, preview, capture)
                problem = null
            } catch (stop: kotlinx.coroutines.CancellationException) { throw stop }
              catch (_: Exception) { problem = "Appareil photo indisponible." }
        }
        DisposableEffect(Unit) { onDispose { provider?.unbindAll() } }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (allowed) AndroidView({ view }, Modifier.fillMaxSize())
        problem?.let { Text(it, Modifier.align(Alignment.Center).padding(32.dp), color = Color.White, style = fonts.titleMedium, textAlign = TextAlign.Center) }
        Box(Modifier.align(Alignment.TopStart).padding(8.dp)) { Action(Glyph.CLOSE, "Fermer l’appareil photo", tint = Color.White, fill = Color.Black.copy(.5f), perform = close) }
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(28.dp), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.weight(1f))
            Box(Modifier.size(78.dp).clip(androidx.compose.material3.MaterialTheme.shapes.large).border(5.dp, Color.White, androidx.compose.material3.MaterialTheme.shapes.large).padding(10.dp).clip(androidx.compose.material3.MaterialTheme.shapes.large)
                .background(if (busy) Color.Gray else fr.minot.ui.theme.Leaf).clickable(enabled = allowed && !busy && problem == null, onClickLabel = "Prendre la photo", role = Role.Button) {
                    busy = true
                    touch.confirm()
                    capture.takePicture(ContextCompat.getMainExecutor(context), object : ImageCapture.OnImageCapturedCallback() {
                        override fun onCaptureSuccess(image: ImageProxy) {
                            // Le JPEG porte sa rotation dans l’EXIF ; FileReader le redresse.
                            taken(image.use { photo -> photo.planes[0].buffer.let { buffer -> ByteArray(buffer.remaining()).also(buffer::get) } })
                        }
                        override fun onError(error: ImageCaptureException) { busy = false; problem = "La photo n’a pas pu être prise." }
                    })
                })
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { Action(Glyph.TURN, "Changer de caméra", allowed, Color.White, Color.Black.copy(.5f)) { front = !front } }
        }
    }
}
