package com.example

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Process
import android.provider.MediaStore
import androidx.test.core.app.ApplicationProvider
import androidx.camera.core.CameraSelector
import com.example.maps.AuthenticatedBackendProxyClient
import com.example.maps.GoogleMapsHelper
import com.example.maps.LocationTracker
import com.example.ui.CameraExtensionsViewModel
import com.example.universalcameraextensions.DecompileAuditCatalog
import com.example.universalcameraextensions.ExtensionsService
import com.example.universalcameraextensions.SafeVendorBridge
import com.example.universalcameraextensions.UniversalExtensionMode
import com.example.universalcameraextensions.localcamera.IntegratedCaptureItem
import com.example.universalcameraextensions.localcamera.LocalCameraAutoIntegrator
import com.example.universalcameraextensions.localcamera.LocalCameraBridgeActivity
import com.example.universalcameraextensions.localcamera.LocalCameraEventType
import com.example.universalcameraextensions.localcamera.LocalCameraIntegrationHub
import com.example.universalcameraextensions.localcamera.LocalCameraIntentContract
import com.example.universalcameraextensions.localcamera.LocalCameraInvocationEvent
import com.example.universalcameraextensions.localcamera.LocalCaptureSource
import com.example.universalcameraextensions.localcamera.LocalIntegrationSyncStatus
import com.example.universalcameraextensions.remote.CameraStreamForegroundService
import com.example.universalcameraextensions.remote.EncryptedWebSocketStreamClient
import com.example.universalcameraextensions.remote.IncomingWebControlCommand
import com.example.universalcameraextensions.remote.RemoteStreamSessionBus
import com.example.universalcameraextensions.remote.StreamSessionConfig
import com.example.universalcameraextensions.remote.WebCommandAction
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ExampleRobolectricTest {

    @Test
    fun `app name and audit catalog are initialized`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertTrue("Expected non-blank app_name", appName.isNotBlank())
        assertEquals(10, DecompileAuditCatalog.items.size)
    }

    @Test
    fun `extensions service authorizes internal uid and denies unauthorized external uid`() {
        val service = Robolectric.buildService(ExtensionsService::class.java).create().get()

        val internalReport = service.evaluateCallerAuthorization(
            callingUid = Process.myUid(),
            myUid = Process.myUid(),
        )
        assertTrue("Internal UID should be authorized", internalReport.isAuthorized)

        val externalReport = service.evaluateCallerAuthorization(
            callingUid = Process.myUid() + 1000,
            myUid = Process.myUid(),
        )
        assertFalse("Unauthorized external UID must be denied", externalReport.isAuthorized)
    }

    @Test
    fun `safe vendor bridge falls back cleanly when oem provider is absent or invalid`() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        val missingResult = SafeVendorBridge.queryOptionalProviderSafely(
            context = context,
            authority = "com.oplus.statistics.provider",
            fallback = "SAFE_FALLBACK",
            parser = { "rows=${it.count}" },
        )
        assertTrue(missingResult is SafeVendorBridge.OptionalFeatureResult.Unavailable)
        assertEquals(
            "SAFE_FALLBACK",
            (missingResult as SafeVendorBridge.OptionalFeatureResult.Unavailable).fallback,
        )

        val invalidResult = SafeVendorBridge.queryOptionalProviderSafely(
            context = context,
            authority = "../malicious/authority",
            fallback = "BLOCKED_FALLBACK",
            parser = { "rows=${it.count}" },
        )
        assertTrue(invalidResult is SafeVendorBridge.OptionalFeatureResult.Blocked)
    }

    @Test
    fun `manifest removes vendor permissions and configures both services securely`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pm = context.packageManager
        val pkgInfo = pm.getPackageInfo(
            context.packageName,
            PackageManager.GET_PERMISSIONS or PackageManager.GET_SERVICES,
        )

        val requestedPermissions = pkgInfo.requestedPermissions?.toSet().orEmpty()
        assertFalse(requestedPermissions.contains("mediatek.permission.ACCESS_APU_SYS"))
        assertFalse(requestedPermissions.contains("oplus.permission.OPLUS_COMPONENT_SAFE"))
        assertTrue(requestedPermissions.contains("android.permission.CAMERA"))
        assertTrue(requestedPermissions.contains("android.permission.FOREGROUND_SERVICE_CAMERA"))
        assertTrue(requestedPermissions.contains("android.permission.POST_NOTIFICATIONS"))
        assertTrue(requestedPermissions.contains("android.permission.INTERNET"))

        val extServiceInfo = pm.getServiceInfo(
            ComponentName(context, ExtensionsService::class.java),
            0,
        )
        assertNotNull(extServiceInfo)
        assertFalse("ExtensionsService should default to exported=false", extServiceInfo.exported)
        assertEquals(
            "${context.packageName}.permission.BIND_EXTENSIONS",
            extServiceInfo.permission,
        )

        val fgsInfo = pm.getServiceInfo(
            ComponentName(context, CameraStreamForegroundService::class.java),
            0,
        )
        assertNotNull(fgsInfo)
        assertFalse("CameraStreamForegroundService must not be exported", fgsInfo.exported)
        assertEquals(
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA,
            fgsInfo.foregroundServiceType,
        )
    }

    @Test
    fun `stream session config enforces wss tls and redacts bearer token`() {
        val insecureWs = StreamSessionConfig(
            endpointUrl = "ws://insecure.example.com/stream",
            sessionId = "INSPECT-01",
            bearerToken = "ephemeral-secret-1234",
        )
        assertTrue("Cleartext ws:// must be rejected", insecureWs.validate().isFailure)

        val invalidHeaderToken = StreamSessionConfig(
            endpointUrl = "wss://secure.example.com/stream",
            sessionId = "INSPECT-01",
            bearerToken = "bad-token\r\nX-Injected: true",
        )
        assertTrue("Header injection token must be rejected", invalidHeaderToken.validate().isFailure)

        val validConfig = StreamSessionConfig(
            endpointUrl = "wss://secure.example.com/stream",
            sessionId = "INSPECT-01",
            bearerToken = "ephemeral-secret-1234",
        )
        assertTrue("Encrypted wss:// config should pass validation", validConfig.validate().isSuccess)
        assertFalse(
            "toString() must never expose bearerToken",
            validConfig.toString().contains("ephemeral-secret-1234"),
        )
        assertTrue(validConfig.toString().contains("***REDACTED***"))
    }

    @Test
    fun `remote session bus blocks frame transmission when idle`() {
        RemoteStreamSessionBus.reportPermissionRevoked("Reset for test")
        val sent = RemoteStreamSessionBus.transmitCameraFrameIfActive(
            jpegBytes = byteArrayOf(1, 2, 3),
            timestampMs = 1000L,
        )
        assertFalse("Frames must never be sent when session is idle", sent)
    }

    @Test
    fun `local camera intent contract validates content uri and blocks file uri`() {
        val safeContentUri = Uri.parse("content://com.other.app.fileprovider/cache/photo.jpg")
        val validIntent = Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
            putExtra(MediaStore.EXTRA_OUTPUT, safeContentUri)
        }
        val parsedValid = LocalCameraIntentContract.parseIncomingIntent(
            intent = validIntent,
            callingPackage = "com.other.app",
            referrerHost = null,
            ownPackageName = "com.example.universalcameraextensions",
        )
        assertTrue(parsedValid.isExternalCaller)
        assertEquals("com.other.app", parsedValid.callerPackage)
        assertEquals(safeContentUri, parsedValid.outputUri)
        assertFalse(parsedValid.rejectedUnsafeOutputUri)
        assertTrue(parsedValid.expectsResult)

        val unsafeFileUri = Uri.parse("file:///data/data/com.example/shared_prefs/secret.xml")
        val unsafeIntent = Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
            putExtra(MediaStore.EXTRA_OUTPUT, unsafeFileUri)
        }
        val parsedUnsafe = LocalCameraIntentContract.parseIncomingIntent(
            intent = unsafeIntent,
            callingPackage = "com.malicious.app",
            referrerHost = null,
            ownPackageName = "com.example.universalcameraextensions",
        )
        assertNull("Unsafe file:// URI must be rejected", parsedUnsafe.outputUri)
        assertTrue(parsedUnsafe.rejectedUnsafeOutputUri)
    }

    @Test
    fun `manifest registers local camera bridge and file provider securely`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pm = context.packageManager

        val bridgeInfo = pm.getActivityInfo(
            ComponentName(context, LocalCameraBridgeActivity::class.java),
            0,
        )
        assertNotNull(bridgeInfo)
        assertTrue("LocalCameraBridgeActivity must handle system camera intents", bridgeInfo.exported)
        assertTrue(
            "App should resolve as an Android IMAGE_CAPTURE handler",
            LocalCameraIntentContract.isRegisteredAsSystemCameraHandler(context),
        )

        val providerInfo = pm.resolveContentProvider(
            "${context.packageName}.fileprovider",
            0,
        )
        assertNotNull("FileProvider must be registered", providerInfo)
        assertFalse("FileProvider must not be exported", providerInfo!!.exported)
    }

    @Test
    fun `local camera integration hub deduplicates captures by uri`() {
        LocalCameraIntegrationHub.clearCaptures()
        val uri = "content://media/external/images/media/42"
        LocalCameraIntegrationHub.recordCapture(
            IntegratedCaptureItem(
                id = "first",
                uriString = uri,
                displayName = "IMG_001.jpg",
                source = LocalCaptureSource.AUTO_MEDIA_SYNC,
            ),
        )
        LocalCameraIntegrationHub.recordCapture(
            IntegratedCaptureItem(
                id = "second",
                uriString = uri,
                displayName = "IMG_001_updated.jpg",
                source = LocalCaptureSource.LOCAL_INTENT_BRIDGE,
            ),
        )
        val items = LocalCameraIntegrationHub.captures.value
        assertEquals(1, items.size)
        assertEquals("second", items.first().id)
        LocalCameraIntegrationHub.clearCaptures()
    }

    @Test
    fun `auto integrator blocks invocation without camera permission and falls back locally when idle`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val integrator = LocalCameraAutoIntegrator(syncTimeoutMs = 500L)

        // Default Robolectric context has CAMERA permission denied -> INVOKED must be GuardBlocked
        val blockedResult = integrator.dispatchIntegrationEvent(
            context = context,
            event = LocalCameraInvocationEvent(
                eventType = LocalCameraEventType.INVOKED,
                lensLabel = "REAR",
                modeCode = "STD",
                usedFallback = false,
                sourceTag = "UnitTest",
            ),
            autoSyncEnabled = true,
        )
        assertTrue(
            "Expected GuardBlocked when CAMERA permission is not granted",
            blockedResult is LocalIntegrationSyncStatus.GuardBlocked,
        )

        // RELEASED event when remote session is idle -> clean LocalFallback, never crashes
        RemoteStreamSessionBus.reportPermissionRevoked("Idle for test")
        val fallbackResult = integrator.dispatchIntegrationEvent(
            context = context,
            event = LocalCameraInvocationEvent(
                eventType = LocalCameraEventType.RELEASED,
                lensLabel = "REAR",
                modeCode = "STD",
                usedFallback = false,
                sourceTag = "UserPauseStop",
            ),
            autoSyncEnabled = true,
        )
        assertTrue(
            "Expected LocalFallback when remote session is idle",
            fallbackResult is LocalIntegrationSyncStatus.LocalFallback,
        )
        assertFalse(
            "Control events must never be sent over network when session is idle",
            RemoteStreamSessionBus.syncLocalCameraEventIfActive("Test", """{"type":"test"}"""),
        )
    }

    @Test
    fun `google maps helper builds valid geo intents and manifest uses foreground location only`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pkgInfo = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_PERMISSIONS,
        )
        val perms = pkgInfo.requestedPermissions?.toSet().orEmpty()
        assertTrue(perms.contains("android.permission.ACCESS_COARSE_LOCATION"))
        assertTrue(perms.contains("android.permission.ACCESS_FINE_LOCATION"))
        assertFalse(
            "Must never request ACCESS_BACKGROUND_LOCATION without explicit background navigation",
            perms.contains("android.permission.ACCESS_BACKGROUND_LOCATION"),
        )

        val geoIntent = GoogleMapsHelper.buildGeoIntent(-6.2088, 106.8456, "Menara A")
        assertEquals("geo", geoIntent.data?.scheme)
        assertTrue(geoIntent.dataString.orEmpty().contains("-6.208800,106.845600"))

        val webIntent = GoogleMapsHelper.buildWebFallbackIntent(-6.2088, 106.8456)
        assertEquals("https", webIntent.data?.scheme)

        // LocationTracker must fail cleanly without SecurityException crash when permission is absent
        val tracker = LocationTracker(timeoutMs = 500L)
        val fixResult = tracker.fetchCurrentLocationSafely(context)
        assertTrue(fixResult.isFailure)
    }

    @Test
    fun `apk manifest and build config contain zero embedded api keys or secrets`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appInfo = context.packageManager.getApplicationInfo(
            context.packageName,
            PackageManager.GET_META_DATA,
        )
        val metaData = appInfo.metaData
        assertNull(
            "AndroidManifest must NOT embed com.google.android.geo.API_KEY in the APK",
            metaData?.getString("com.google.android.geo.API_KEY"),
        )

        val sensitiveFieldNames = BuildConfig::class.java.declaredFields
            .map { it.name.uppercase() }
            .filter { name ->
                name.contains("API_KEY") ||
                    name.contains("SECRET") ||
                    name.contains("TOKEN") ||
                    name.contains("PASSWORD")
            }
        assertTrue(
            "BuildConfig must not expose embedded API keys/secrets, found: $sensitiveFieldNames",
            sensitiveFieldNames.isEmpty(),
        )
    }

    @Test
    fun `authenticated backend proxy client enforces https and blocks internal hosts`() {
        assertTrue(
            "Public HTTPS backend proxy must be accepted",
            AuthenticatedBackendProxyClient.validateProxyEndpoint("https://api.example.com/maps/").isSuccess,
        )
        assertTrue(
            "Cleartext HTTP must be rejected",
            AuthenticatedBackendProxyClient.validateProxyEndpoint("http://api.example.com").isFailure,
        )
        assertTrue(
            "Loopback localhost must be rejected",
            AuthenticatedBackendProxyClient.validateProxyEndpoint("https://localhost:8443").isFailure,
        )
        assertTrue(
            "Metadata link-local IP must be rejected",
            AuthenticatedBackendProxyClient.validateProxyEndpoint("https://169.254.169.254").isFailure,
        )
        assertTrue(
            "RFC1918 private IP must be rejected",
            AuthenticatedBackendProxyClient.validateProxyEndpoint("https://192.168.1.10").isFailure,
        )
        assertTrue(
            "Embedded URL userinfo credentials must be rejected",
            AuthenticatedBackendProxyClient.validateProxyEndpoint("https://user:pass@api.example.com").isFailure,
        )
        assertEquals(
            "Jl. Sudirman, Jakarta",
            AuthenticatedBackendProxyClient.parseAddressFromJson("""{"formattedAddress":"Jl. Sudirman, Jakarta"}"""),
        )
    }

    @Test
    fun `web command parser validates session id and rejects malformed or unauthorized payloads`() {
        val validMute = EncryptedWebSocketStreamClient.parseWebControlCommand(
            rawJson = """{"type":"control_command","commandId":"cmd-10","sessionId":"INSPECT-88","action":"MUTE"}""",
            expectedSessionId = "INSPECT-88",
        )
        assertTrue(validMute.isSuccess)
        assertEquals(WebCommandAction.MUTE, validMute.getOrThrow().action)

        val validSwitch = EncryptedWebSocketStreamClient.parseWebControlCommand(
            rawJson = """{"type":"control_command","commandId":"cmd-11","sessionId":"INSPECT-88","action":"SWITCH_CAMERA","targetLens":"FRONT"}""",
            expectedSessionId = "INSPECT-88",
        )
        assertTrue(validSwitch.isSuccess)
        assertEquals(WebCommandAction.SWITCH_CAMERA, validSwitch.getOrThrow().action)
        assertEquals("FRONT", validSwitch.getOrThrow().targetLens)

        val wrongSession = EncryptedWebSocketStreamClient.parseWebControlCommand(
            rawJson = """{"type":"control_command","commandId":"cmd-12","sessionId":"OTHER-99","action":"STOP"}""",
            expectedSessionId = "INSPECT-88",
        )
        assertTrue("Mismatched sessionId must be rejected", wrongSession.isFailure)

        val unknownAction = EncryptedWebSocketStreamClient.parseWebControlCommand(
            rawJson = """{"type":"control_command","commandId":"cmd-13","sessionId":"INSPECT-88","action":"DELETE_ALL"}""",
            expectedSessionId = "INSPECT-88",
        )
        assertTrue("Unknown action must be rejected", unknownAction.isFailure)
    }

    @Test
    fun `web controlled inspection mode locks local controls validates web commands and unlocks on stop`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        RemoteStreamSessionBus.reportPermissionRevoked("Clean slate for test")
        val cameraVm = CameraExtensionsViewModel()

        val config = StreamSessionConfig(
            endpointUrl = "wss://inspect.example.com/ws/camera",
            sessionId = "INSPECT-LOCK-01",
            bearerToken = "ephemeral-session-token-99",
            webControlLockEnabled = true,
        )
        assertTrue(RemoteStreamSessionBus.preparePendingSession(config).isSuccess)
        assertTrue(RemoteStreamSessionBus.onForegroundServiceStarted())

        // 1. Sesi aktif harus mengunci kontrol lokal
        val activeSnapshot = RemoteStreamSessionBus.snapshot.value
        assertTrue(activeSnapshot.isServiceActive)
        assertTrue(activeSnapshot.webControlledLockActive)
        assertFalse(
            "Local mute toggle must be blocked while web-controlled lock is active",
            RemoteStreamSessionBus.setMutedFromLocalIfUnlocked(true),
        )
        assertFalse(RemoteStreamSessionBus.snapshot.value.isMuted)

        // 2. Perintah dengan sessionId salah harus ditolak tanpa mengubah state
        val rejected = RemoteStreamSessionBus.handleAuthorizedWebCommand(
            IncomingWebControlCommand(
                commandId = "bad-1",
                sessionId = "WRONG-SESSION",
                action = WebCommandAction.MUTE,
            ),
        )
        assertFalse(rejected.accepted)
        assertFalse(RemoteStreamSessionBus.snapshot.value.isMuted)

        // 3. Perintah terotorisasi dari Dashboard Web: MUTE -> UNMUTE -> SWITCH_CAMERA
        val muteReceipt = RemoteStreamSessionBus.handleAuthorizedWebCommand(
            IncomingWebControlCommand(
                commandId = "web-1",
                sessionId = "INSPECT-LOCK-01",
                action = WebCommandAction.MUTE,
            ),
        )
        assertTrue(muteReceipt.accepted)
        assertTrue(RemoteStreamSessionBus.snapshot.value.isMuted)

        val unmuteReceipt = RemoteStreamSessionBus.handleAuthorizedWebCommand(
            IncomingWebControlCommand(
                commandId = "web-2",
                sessionId = "INSPECT-LOCK-01",
                action = WebCommandAction.UNMUTE,
            ),
        )
        assertTrue(unmuteReceipt.accepted)
        assertFalse(RemoteStreamSessionBus.snapshot.value.isMuted)

        val switchReceipt = RemoteStreamSessionBus.handleAuthorizedWebCommand(
            IncomingWebControlCommand(
                commandId = "web-3",
                sessionId = "INSPECT-LOCK-01",
                action = WebCommandAction.SWITCH_CAMERA,
                targetLens = "FRONT",
            ),
        )
        assertTrue(switchReceipt.accepted)
        assertEquals(CameraSelector.LENS_FACING_FRONT, RemoteStreamSessionBus.snapshot.value.activeLensFacing)

        // 4. CameraExtensionsViewModel harus menolak mutasi lokal saat terkunci
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        assertTrue(cameraVm.uiState.value.isWebInspectionLocked)
        cameraVm.toggleLensFacing()
        assertEquals(
            "Accidental local lens tap must not override web lens while locked",
            CameraSelector.LENS_FACING_FRONT,
            cameraVm.uiState.value.lensFacing,
        )
        cameraVm.selectExtensionMode(UniversalExtensionMode.NIGHT)
        assertEquals(
            "Accidental local extension mode tap must be blocked while locked",
            UniversalExtensionMode.STANDARD,
            cameraVm.uiState.value.requestedMode,
        )
        assertFalse(
            "Accidental local camera invocation must be blocked while locked",
            cameraVm.onLocalCameraInvoked(context, "AccidentalTap"),
        )

        // 5. Perintah STOP dari web harus mengakhiri sesi & membuka kembali kontrol lokal otomatis
        val stopReceipt = RemoteStreamSessionBus.handleAuthorizedWebCommand(
            IncomingWebControlCommand(
                commandId = "web-4",
                sessionId = "INSPECT-LOCK-01",
                action = WebCommandAction.STOP,
            ),
        )
        assertTrue(stopReceipt.accepted)
        assertFalse(RemoteStreamSessionBus.snapshot.value.isServiceActive)
        assertFalse(RemoteStreamSessionBus.snapshot.value.webControlledLockActive)

        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        assertFalse("CameraExtensionsViewModel must auto-unlock when session stops", cameraVm.uiState.value.isWebInspectionLocked)
        cameraVm.selectExtensionMode(UniversalExtensionMode.NIGHT)
        assertEquals(UniversalExtensionMode.NIGHT, cameraVm.uiState.value.requestedMode)
    }
}
