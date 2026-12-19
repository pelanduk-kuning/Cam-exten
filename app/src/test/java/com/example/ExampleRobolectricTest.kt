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
import com.example.config.AppEnvironmentConfig
import com.example.config.AppEnvironmentValidator
import com.example.config.RuntimeEnvironment
import com.example.maps.AuthenticatedBackendProxyClient
import com.example.maps.GoogleMapsHelper
import com.example.maps.LocationTracker
import com.example.maps.MapPinSource
import com.example.maps.MapPinsRepository
import com.example.ui.CameraExtensionsViewModel
import com.example.ui.RemoteSupportViewModel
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
import com.example.universalcameraextensions.localcamera.LocalCameraSystemObserver
import com.example.universalcameraextensions.localcamera.LocalCaptureSource
import com.example.universalcameraextensions.localcamera.LocalIntegrationSyncStatus
import com.example.universalcameraextensions.remote.CameraStreamForegroundService
import com.example.universalcameraextensions.remote.EncryptedWebSocketStreamClient
import com.example.universalcameraextensions.remote.EphemeralSessionCredentials
import com.example.universalcameraextensions.remote.EphemeralSessionManager
import com.example.universalcameraextensions.remote.IncomingWebControlCommand
import com.example.universalcameraextensions.remote.RemoteStreamSessionBus
import com.example.universalcameraextensions.remote.StreamSessionConfig
import com.example.universalcameraextensions.remote.WebCommandAction
import kotlinx.coroutines.flow.first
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

    @Test
    fun `environment validator enforces tls and blocks staging or placeholder hosts in production`() {
        assertEquals(RuntimeEnvironment.STAGING, AppEnvironmentConfig.currentBuildEnvironment)
        assertEquals("staging", BuildConfig.APP_ENVIRONMENT)

        // Staging allows staging subdomains over WSS/HTTPS
        assertTrue(
            AppEnvironmentValidator.validateWssEndpoint(
                "wss://staging-relay.camext-ops.io/ws/camera",
                RuntimeEnvironment.STAGING,
            ).isSuccess,
        )

        // Production MUST strictly block staging/dev/sandbox/placeholder domains and cleartext
        assertTrue(
            "Production must reject staging WSS host",
            AppEnvironmentValidator.validateWssEndpoint(
                "wss://staging-relay.camext-ops.io/ws/camera",
                RuntimeEnvironment.PRODUCTION,
            ).isFailure,
        )
        assertTrue(
            "Production must reject dev HTTPS backend host",
            AppEnvironmentValidator.validateHttpsServiceUrl(
                "https://dev.camext-ops.io",
                "Backend Proxy",
                RuntimeEnvironment.PRODUCTION,
            ).isFailure,
        )
        assertTrue(
            "Production must reject placeholder example.com domain",
            AppEnvironmentValidator.validateWssEndpoint(
                "wss://inspect.example.com/ws/camera",
                RuntimeEnvironment.PRODUCTION,
            ).isFailure,
        )
        assertTrue(
            "Production must accept clean public TLS WSS host",
            AppEnvironmentValidator.validateWssEndpoint(
                "wss://relay.camext-ops.io/ws/camera",
                RuntimeEnvironment.PRODUCTION,
            ).isSuccess,
        )
        assertTrue(
            "Production must accept clean public HTTPS backend host",
            AppEnvironmentValidator.validateHttpsServiceUrl(
                "https://api.camext-ops.io",
                "Backend Proxy",
                RuntimeEnvironment.PRODUCTION,
            ).isSuccess,
        )
    }

    @Test
    fun `environment config isolates staging and production overrides and exports zero-secret web json`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        AppEnvironmentConfig.resetToBuildDefaults(context, RuntimeEnvironment.STAGING)
        AppEnvironmentConfig.resetToBuildDefaults(context, RuntimeEnvironment.PRODUCTION)

        val saveStaging = AppEnvironmentConfig.saveWssEndpointOverride(
            context = context,
            rawWssUrl = "wss://staging-relay.camext-ops.io/ws/camera",
            environment = RuntimeEnvironment.STAGING,
        )
        assertTrue(saveStaging.isSuccess)

        val saveProd = AppEnvironmentConfig.saveWssEndpointOverride(
            context = context,
            rawWssUrl = "wss://relay.camext-ops.io/ws/camera",
            environment = RuntimeEnvironment.PRODUCTION,
        )
        assertTrue(saveProd.isSuccess)

        // Verify strict isolation between STAGING and PRODUCTION stored settings
        val loadedStaging = AppEnvironmentConfig.load(context, RuntimeEnvironment.STAGING)
        val loadedProd = AppEnvironmentConfig.load(context, RuntimeEnvironment.PRODUCTION)
        assertEquals("wss://staging-relay.camext-ops.io/ws/camera", loadedStaging.wssEndpointUrl)
        assertEquals("wss://relay.camext-ops.io/ws/camera", loadedProd.wssEndpointUrl)

        val syncJson = AppEnvironmentConfig.exportWebDashboardSyncJson(loadedProd)
        val parsedSync = org.json.JSONObject(syncJson)
        assertEquals("production", parsedSync.getString("environment"))
        assertEquals("wss://relay.camext-ops.io/ws/camera", parsedSync.getString("wssEndpoint"))
        assertFalse("Sync JSON must never contain bearerToken or secret keys", syncJson.lowercase().contains("token"))
        assertFalse("Sync JSON must never contain secret keys", syncJson.lowercase().contains("secret"))

        // RemoteSupportViewModel must NOT hardcode example.com or INSPECT-001 by default
        val remoteVm = RemoteSupportViewModel()
        assertFalse(
            "RemoteSupportViewModel must not hardcode example.com",
            remoteVm.uiState.value.endpointUrl.contains("example.com"),
        )
        assertEquals("", remoteVm.uiState.value.sessionId)

        AppEnvironmentConfig.resetToBuildDefaults(context, RuntimeEnvironment.STAGING)
        AppEnvironmentConfig.resetToBuildDefaults(context, RuntimeEnvironment.PRODUCTION)
    }

    @Test
    fun `cross environment web commands are rejected by parser and session bus`() {
        // Parser rejects production command delivered to a staging session
        val mismatchedParse = EncryptedWebSocketStreamClient.parseWebControlCommand(
            rawJson = """{"type":"control_command","commandId":"cmd-env-1","sessionId":"INSPECT-ENV","environment":"production","action":"STOP"}""",
            expectedSessionId = "INSPECT-ENV",
            expectedEnvironment = RuntimeEnvironment.STAGING,
        )
        assertTrue("Cross-environment command must be rejected by parser", mismatchedParse.isFailure)

        // Session bus rejects mismatched environment command
        RemoteStreamSessionBus.reportPermissionRevoked("Reset for cross-env test")
        val stagingConfig = StreamSessionConfig(
            endpointUrl = "wss://staging-relay.camext-ops.io/ws/camera",
            sessionId = "INSPECT-ENV",
            bearerToken = "ephemeral-token-staging-99",
            environment = RuntimeEnvironment.STAGING,
            projectEnvId = "camext-staging",
        )
        assertTrue(RemoteStreamSessionBus.preparePendingSession(stagingConfig).isSuccess)
        assertTrue(RemoteStreamSessionBus.onForegroundServiceStarted())

        val rejectedReceipt = RemoteStreamSessionBus.handleAuthorizedWebCommand(
            IncomingWebControlCommand(
                commandId = "cmd-env-2",
                sessionId = "INSPECT-ENV",
                action = WebCommandAction.MUTE,
                environment = "production",
            ),
        )
        assertFalse("Session bus must reject command from different environment", rejectedReceipt.accepted)
        assertFalse(RemoteStreamSessionBus.snapshot.value.isMuted)

        val acceptedReceipt = RemoteStreamSessionBus.handleAuthorizedWebCommand(
            IncomingWebControlCommand(
                commandId = "cmd-env-3",
                sessionId = "INSPECT-ENV",
                action = WebCommandAction.STOP,
                environment = "staging",
            ),
        )
        assertTrue("Matching environment command must be accepted", acceptedReceipt.accepted)
        assertFalse(RemoteStreamSessionBus.snapshot.value.isServiceActive)
    }

    @Test
    fun `local camera system observer cleanly restarts after stop without dead scope failure`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val observer = LocalCameraSystemObserver(
            context = context,
            onAutoSyncLog = {},
        )

        observer.start()
        assertTrue("Observer should mark monitoring active on first start", LocalCameraIntegrationHub.hardwareState.value.isMonitoring)

        observer.stop()
        assertFalse("Observer should mark monitoring inactive after stop", LocalCameraIntegrationHub.hardwareState.value.isMonitoring)

        // Restarting must recreate coroutine scope cleanly without crashing
        observer.start()
        assertTrue("Observer should mark monitoring active on restart", LocalCameraIntegrationHub.hardwareState.value.isMonitoring)
        observer.triggerImmediateScanIfPermitted()

        observer.stop()
        assertFalse("Observer should mark monitoring inactive after second stop", LocalCameraIntegrationHub.hardwareState.value.isMonitoring)
    }

    @Test
    fun `foreground service stop resets active session safely and preserves exact stop reason`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val config = StreamSessionConfig(
            endpointUrl = "wss://staging-relay.camext-ops.io/ws/camera",
            sessionId = "INSPECT-STOP-TEST",
            bearerToken = "ephemeral-stop-token-1234",
            environment = RuntimeEnvironment.STAGING,
            projectEnvId = "camext-staging",
        )
        assertTrue(RemoteStreamSessionBus.preparePendingSession(config).isSuccess)
        assertTrue(RemoteStreamSessionBus.onForegroundServiceStarted())
        assertTrue(RemoteStreamSessionBus.snapshot.value.isServiceActive)

        val customReason = "Sesi dihentikan otomatis karena pengguna keluar akun."
        CameraStreamForegroundService.stop(context, customReason)
        // Allow Default dispatcher combine collector a brief tick if scheduled
        Thread.sleep(50)

        val afterStop = RemoteStreamSessionBus.snapshot.value
        assertFalse("Service must be marked inactive after stop", afterStop.isServiceActive)
        assertFalse("Web lock must be released after stop", afterStop.webControlledLockActive)
        assertEquals(customReason, afterStop.statusNotice)

        // Calling stop again while already idle must remain safe (idempotent, no exception)
        CameraStreamForegroundService.stop(context, "Idle stop check")
        assertFalse(RemoteStreamSessionBus.snapshot.value.isServiceActive)
    }

    @Test
    fun `extensions service onBind succeeds safely on main thread and binder enforces authorization`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val service = Robolectric.buildService(ExtensionsService::class.java).create().get()
        val binder = service.onBind(Intent(context, ExtensionsService::class.java))
        assertNotNull("onBind should return a valid binder without main-thread Binder IPC calls", binder)
        assertTrue(binder is ExtensionsService.ExtensionsBinder)
        val report = (binder as ExtensionsService.ExtensionsBinder).verifyCaller()
        assertTrue("Internal caller should be authorized via binder IPC method", report.isAuthorized)
    }

    @Test
    fun `manifest declares Android 14 selected photo access permission`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pkgInfo = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_PERMISSIONS,
        )
        val perms = pkgInfo.requestedPermissions?.toSet().orEmpty()
        assertTrue(
            "Manifest must declare READ_MEDIA_VISUAL_USER_SELECTED for Android 14+ partial photo access",
            perms.contains("android.permission.READ_MEDIA_VISUAL_USER_SELECTED"),
        )
    }

    @Test
    fun `ephemeral session manager generates unique redacted credentials without google sign in`() {
        val credsA = EphemeralSessionManager.generateSession(prefix = "INSP")
        val credsB = EphemeralSessionManager.generateSession(prefix = "INSP")

        assertTrue(credsA.sessionId.startsWith("INSP-"))
        assertTrue(credsA.sessionToken.length >= 32)
        assertFalse("Each generated session token must be unique", credsA.sessionToken == credsB.sessionToken)
        assertFalse(
            "toString() must redact ephemeral token",
            credsA.toString().contains(credsA.sessionToken),
        )
        assertTrue(credsA.toString().contains("***REDACTED***"))
        assertTrue(EphemeralSessionManager.validateCredentials(credsA.sessionId, credsA.sessionToken).isSuccess)
        assertTrue(EphemeralSessionManager.validateCredentials("BAD ID", credsA.sessionToken).isFailure)
        assertTrue(EphemeralSessionManager.validateCredentials("INSP-1234", "bad token\n").isFailure)

        val remoteVm = RemoteSupportViewModel()
        remoteVm.generateEphemeralSession()
        assertTrue(remoteVm.uiState.value.sessionId.startsWith("INSP-"))
        assertTrue(remoteVm.uiState.value.bearerToken.length >= 32)

        val pairingResult = remoteVm.buildEphemeralPairingJson()
        assertTrue(pairingResult.isSuccess)
        val pairingJson = org.json.JSONObject(pairingResult.getOrThrow())
        assertEquals(EphemeralSessionCredentials.AUTH_MODE_EPHEMERAL, pairingJson.getString("authMode"))
        assertEquals(remoteVm.uiState.value.sessionId, pairingJson.getString("sessionId"))
    }

    @Test
    fun `map pins repository persists and deletes pins locally without google account or firestore`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = MapPinsRepository(context)
        repo.clearAllPins()

        val pinId = repo.createPin(
            title = "Titik Uji Lokal",
            note = "Tanpa login Gmail",
            latitude = -6.2088,
            longitude = 106.8456,
            accuracyMeters = 12.0,
            source = MapPinSource.MANUAL_PIN,
        )
        val saved = repo.observePins().first()
        assertEquals(1, saved.size)
        assertEquals(pinId, saved.first().id)
        assertEquals("Titik Uji Lokal", saved.first().title)

        repo.deletePin(pinId)
        assertTrue(repo.observePins().first().isEmpty())
    }

    @Test
    fun `manifest launches directly without mandatory google registration activity`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pkgInfo = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_ACTIVITIES,
        )
        val activityNames = pkgInfo.activities?.map { it.name }.orEmpty()
        assertFalse(
            "RegistrationActivity must not be declared when Google Sign-In is removed",
            activityNames.any { it.contains("RegistrationActivity") },
        )
        assertTrue(
            "MainActivity must remain the direct launcher entry point",
            activityNames.any { it.endsWith(".MainActivity") },
        )
    }
}
