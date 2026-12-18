package com.example

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Process
import androidx.test.core.app.ApplicationProvider
import com.example.universalcameraextensions.DecompileAuditCatalog
import com.example.universalcameraextensions.ExtensionsService
import com.example.universalcameraextensions.SafeVendorBridge
import com.example.universalcameraextensions.remote.CameraStreamForegroundService
import com.example.universalcameraextensions.remote.RemoteStreamSessionBus
import com.example.universalcameraextensions.remote.StreamSessionConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
}
