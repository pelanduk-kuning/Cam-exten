package com.example.universalcameraextensions.localcamera

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import com.example.MainActivity
import com.example.R
import com.example.ui.theme.FallbackAmber
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.theme.OpticalCyan
import com.example.ui.theme.VerifiedEmerald
import com.example.universalcameraextensions.UniversalExtensionController
import com.example.universalcameraextensions.UniversalExtensionMode
import com.example.universalcameraextensions.UniversalImageCaptureAdapter
import com.example.universalcameraextensions.UniversalPreviewAdapter
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Activity penerima intent kamera standar Android (`ACTION_IMAGE_CAPTURE`,
 * `INTENT_ACTION_STILL_IMAGE_CAMERA`, `ACTION_IMAGE_CAPTURE_SECURE`).
 *
 * Setiap kali sistem atau aplikasi lain memanggil kamera lokal dan memilih CamExt Lab:
 * 1. Pemanggil dan URI tujuan (`EXTRA_OUTPUT`) divalidasi secara ketat (hanya `content://`).
 * 2. Foto diambil menggunakan CameraX + Extensions universal (dengan fallback aman).
 * 3. Hasil foto otomatis dikirim ke pemanggil SELAIN juga terintegrasi ke [LocalCameraIntegrationHub].
 */
class LocalCameraBridgeActivity : ComponentActivity() {

    private var activeTempFile: File? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val parsedIntent = LocalCameraIntentContract.parseIncomingIntent(
            intent = intent,
            callingPackage = callingPackage,
            referrerHost = referrer?.host,
            ownPackageName = packageName,
        )

        setContent {
            MyApplicationTheme(darkTheme = true) {
                LocalCameraBridgeScreen(
                    parsedIntent = parsedIntent,
                    onTempFileCreated = { file ->
                        activeTempFile?.delete()
                        activeTempFile = file
                    },
                    onConfirmPhoto = { file ->
                        deliverAndIntegratePhoto(file, parsedIntent)
                    },
                    onOpenMainApp = {
                        val mainIntent = Intent(this, MainActivity::class.java).apply {
                            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        }
                        startActivity(mainIntent)
                        finish()
                    },
                    onCancel = {
                        setResult(Activity.RESULT_CANCELED)
                        finish()
                    },
                )
            }
        }
    }

    override fun onDestroy() {
        activeTempFile?.delete()
        activeTempFile = null
        super.onDestroy()
    }

    private suspend fun deliverAndIntegratePhoto(
        capturedFile: File,
        parsedIntent: ParsedCameraIntent,
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            val (persistedUri, displayName) = LocalCameraIntegrationHub.persistJpegCopySafely(
                context = this@LocalCameraBridgeActivity,
                sourceFile = capturedFile,
                prefix = "BridgeCam",
            )

            // 1. Jika pemanggil memberikan EXTRA_OUTPUT content:// yang valid, salin JPEG penuh ke sana
            val externalOutputUri = parsedIntent.outputUri
            var wroteToExternalUri = false
            if (externalOutputUri != null) {
                contentResolver.openOutputStream(externalOutputUri)?.use { out ->
                    capturedFile.inputStream().use { input -> input.copyTo(out) }
                    wroteToExternalUri = true
                }
            }

            // 2. Catat otomatis ke LocalCameraIntegrationHub agar muncul di aplikasi utama
            val hubUri = persistedUri ?: externalOutputUri
            if (hubUri != null) {
                LocalCameraIntegrationHub.recordCapture(
                    IntegratedCaptureItem(
                        id = "bridge_${UUID.randomUUID()}",
                        uriString = hubUri.toString(),
                        displayName = displayName,
                        source = LocalCaptureSource.LOCAL_INTENT_BRIDGE,
                        timestampMs = System.currentTimeMillis(),
                        callerPackage = parsedIntent.callerPackage,
                        relativePath = "Pictures/CamExtLab",
                        sizeBytes = capturedFile.length(),
                    ),
                )
            }

            // 3. Kembalikan hasil sesuai kontrak Android ACTION_IMAGE_CAPTURE
            if (parsedIntent.expectsResult) {
                val resultIntent = Intent().apply {
                    if (wroteToExternalUri) {
                        data = externalOutputUri
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    } else {
                        val thumb = decodeSafeThumbnail(capturedFile, maxDimension = 512)
                        if (thumb != null) {
                            putExtra("data", thumb)
                        }
                        if (persistedUri != null) {
                            data = persistedUri
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                    }
                }
                withContext(Dispatchers.Main) {
                    setResult(Activity.RESULT_OK, resultIntent)
                    finish()
                }
            } else {
                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        this@LocalCameraBridgeActivity,
                        "Foto disimpan & terintegrasi ke CamExt Lab",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
            true
        } catch (e: Throwable) {
            withContext(Dispatchers.Main) {
                Toast.makeText(
                    this@LocalCameraBridgeActivity,
                    "Gagal mengirim hasil kamera: ${e.localizedMessage ?: e.javaClass.simpleName}",
                    Toast.LENGTH_LONG,
                ).show()
            }
            false
        }
    }

    private fun decodeSafeThumbnail(file: File, maxDimension: Int): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            var sampleSize = 1
            while (bounds.outWidth / sampleSize > maxDimension || bounds.outHeight / sampleSize > maxDimension) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            BitmapFactory.decodeFile(file.absolutePath, decodeOpts)
        } catch (_: Throwable) {
            null
        }
    }
}

@Composable
private fun LocalCameraBridgeScreen(
    parsedIntent: ParsedCameraIntent,
    onTempFileCreated: (File) -> Unit,
    onConfirmPhoto: suspend (File) -> Boolean,
    onOpenMainApp: () -> Unit,
    onCancel: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasCameraPermission = granted
    }

    var lensFacing by remember { mutableIntStateOf(CameraSelector.LENS_FACING_BACK) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var statusBanner by remember { mutableStateOf("Menyiapkan CameraX universal...") }
    var isCapturing by remember { mutableStateOf(false) }
    var isDelivering by remember { mutableStateOf(false) }
    var capturedTempFile by remember { mutableStateOf<File?>(null) }

    val controller = remember { UniversalExtensionController() }
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }

    LaunchedEffect(hasCameraPermission, lensFacing, capturedTempFile) {
        if (!hasCameraPermission || capturedTempFile != null) return@LaunchedEffect
        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener(
            {
                if (!isActive || capturedTempFile != null) return@addListener
                try {
                    val cameraProvider = providerFuture.get()
                    val preferredSelector = CameraSelector.Builder()
                        .requireLensFacing(lensFacing)
                        .build()
                    val alternateSelector = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
                        CameraSelector.DEFAULT_FRONT_CAMERA
                    } else {
                        CameraSelector.DEFAULT_BACK_CAMERA
                    }
                    val baseSelector = when {
                        cameraProvider.hasCamera(preferredSelector) -> preferredSelector
                        cameraProvider.hasCamera(alternateSelector) -> alternateSelector
                        else -> {
                            statusBanner = "Tidak ada sensor kamera lokal pada perangkat ini."
                            return@addListener
                        }
                    }
                    controller.getExtensionsManagerSafely(context, cameraProvider) { extManager ->
                        if (!isActive || capturedTempFile != null) return@getExtensionsManagerSafely
                        try {
                            val resolved = controller.resolveCameraSelectorSafely(
                                extensionsManager = extManager,
                                baseSelector = baseSelector,
                                requestedMode = UniversalExtensionMode.AUTO,
                            )
                            val preview = UniversalPreviewAdapter.buildPreview().also {
                                it.surfaceProvider = previewView.surfaceProvider
                            }
                            val capture = UniversalImageCaptureAdapter.buildImageCapture()
                            cameraProvider.unbindAll()
                            cameraProvider.bindToLifecycle(
                                lifecycleOwner,
                                resolved.cameraSelector,
                                preview,
                                capture,
                            )
                            imageCapture = capture
                            statusBanner = "Bridge siap · ${resolved.activeMode.label}"
                        } catch (e: Throwable) {
                            statusBanner = "Kamera gagal diikat: ${e.localizedMessage ?: e.javaClass.simpleName}"
                        }
                    }
                } catch (e: Throwable) {
                    statusBanner = "CameraProvider tidak tersedia: ${e.localizedMessage ?: e.javaClass.simpleName}"
                }
            },
            ContextCompat.getMainExecutor(context),
        )
    }

    DisposableEffect(Unit) {
        onDispose {
            try {
                val future = ProcessCameraProvider.getInstance(context)
                if (future.isDone) {
                    future.get().unbindAll()
                }
            } catch (_: Throwable) {
            }
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets.safeDrawing,
        containerColor = Color(0xFF06080D),
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Banner transparansi pemanggil kamera lokal
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(
                    1.dp,
                    if (parsedIntent.rejectedUnsafeOutputUri) FallbackAmber else OpticalCyan.copy(alpha = 0.6f),
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("bridge_caller_banner"),
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = if (parsedIntent.rejectedUnsafeOutputUri) {
                            Icons.Outlined.WarningAmber
                        } else {
                            Icons.Filled.VerifiedUser
                        },
                        contentDescription = null,
                        tint = if (parsedIntent.rejectedUnsafeOutputUri) FallbackAmber else VerifiedEmerald,
                        modifier = Modifier.size(22.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (parsedIntent.isExternalCaller) {
                                "Permintaan Kamera dari: ${parsedIntent.callerPackage}"
                            } else {
                                "Integrasi Kamera Lokal · ${parsedIntent.action.substringAfterLast('.')}"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = when {
                                parsedIntent.rejectedUnsafeOutputUri ->
                                    "URI file:// tidak aman diblokir; hasil dialihkan aman ke MediaStore."
                                parsedIntent.outputUri != null ->
                                    "Output terverifikasi (content://) · otomatis tersinkron ke CamExt Lab."
                                else ->
                                    "Hasil akan disimpan ke MediaStore & langsung masuk ke CamExt Lab."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(
                        onClick = onCancel,
                        modifier = Modifier.testTag("bridge_close_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = stringResource(R.string.local_camera_bridge_cancel),
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }

            // Area pratinjau kamera / hasil foto
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(22.dp))
                    .background(Color.Black)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(22.dp)),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    !hasCameraPermission -> {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CameraAlt,
                                contentDescription = null,
                                tint = OpticalCyan,
                                modifier = Modifier.size(44.dp),
                            )
                            Text(
                                text = "Izin kamera diperlukan untuk menangani pemanggilan kamera lokal.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White,
                            )
                            Button(
                                onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("bridge_grant_camera_button"),
                            ) {
                                Text(text = stringResource(R.string.perm_grant_cta))
                            }
                        }
                    }

                    capturedTempFile != null -> {
                        AsyncImage(
                            model = capturedTempFile,
                            contentDescription = "Pratinjau foto kamera lokal",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }

                    else -> {
                        AndroidView(
                            factory = { previewView },
                            modifier = Modifier.fillMaxSize(),
                        )
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = Color(0xCC0B0E14),
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(12.dp),
                        ) {
                            Text(
                                text = statusBanner,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }

            // Bilah aksi bawah
            if (capturedTempFile != null) {
                val fileToConfirm = capturedTempFile!!
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            fileToConfirm.delete()
                            capturedTempFile = null
                        },
                        enabled = !isDelivering,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("bridge_retake_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text(text = stringResource(R.string.local_camera_bridge_retake))
                    }

                    Button(
                        onClick = {
                            isDelivering = true
                            coroutineScope.launch {
                                val ok = onConfirmPhoto(fileToConfirm)
                                isDelivering = false
                                if (ok && !parsedIntent.expectsResult) {
                                    fileToConfirm.delete()
                                    capturedTempFile = null
                                }
                            }
                        },
                        enabled = !isDelivering,
                        modifier = Modifier
                            .weight(1.4f)
                            .heightIn(min = 48.dp)
                            .testTag("bridge_confirm_button"),
                    ) {
                        if (isDelivering) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(text = stringResource(R.string.local_camera_bridge_use_photo))
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(
                        onClick = onOpenMainApp,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("bridge_open_main_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text(text = stringResource(R.string.local_camera_bridge_open_app))
                    }

                    Button(
                        onClick = {
                            val capture = imageCapture ?: return@Button
                            isCapturing = true
                            val cacheDir = File(context.cacheDir, "local_camera").apply { mkdirs() }
                            val tempFile = File(cacheDir, "bridge_tmp_${System.currentTimeMillis()}.jpg")
                            onTempFileCreated(tempFile)
                            val options = ImageCapture.OutputFileOptions.Builder(tempFile).build()
                            capture.takePicture(
                                options,
                                ContextCompat.getMainExecutor(context),
                                object : ImageCapture.OnImageSavedCallback {
                                    override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                                        isCapturing = false
                                        capturedTempFile = tempFile
                                    }

                                    override fun onError(exception: ImageCaptureException) {
                                        isCapturing = false
                                        tempFile.delete()
                                        statusBanner = "Gagal memotret: ${exception.message}"
                                    }
                                },
                            )
                        },
                        enabled = hasCameraPermission && !isCapturing,
                        shape = CircleShape,
                        contentPadding = PaddingValues(0.dp),
                        modifier = Modifier
                            .size(64.dp)
                            .border(3.dp, MaterialTheme.colorScheme.primaryContainer, CircleShape)
                            .testTag("bridge_shutter_button"),
                    ) {
                        if (isCapturing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.CameraAlt,
                                contentDescription = stringResource(R.string.camera_capture_cd),
                                modifier = Modifier.size(26.dp),
                            )
                        }
                    }

                    FilledTonalIconButton(
                        onClick = {
                            lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
                                CameraSelector.LENS_FACING_FRONT
                            } else {
                                CameraSelector.LENS_FACING_BACK
                            }
                        },
                        modifier = Modifier.testTag("bridge_switch_lens_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Cameraswitch,
                            contentDescription = stringResource(R.string.camera_switch_lens_cd),
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }
        }
    }
}
