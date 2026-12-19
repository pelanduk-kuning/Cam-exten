import com.google.gms.googleservices.GoogleServicesPlugin.MissingGoogleServicesStrategy

fun resolveBuildParam(
  providers: ProviderFactory,
  envName: String,
  propName: String,
  fallback: String,
): String {
  val raw = providers.environmentVariable(envName).orNull
    ?.takeIf { it.isNotBlank() }
    ?: providers.gradleProperty(propName).orNull?.takeIf { it.isNotBlank() }
    ?: fallback
  return raw.trim()
    .replace("\\", "\\\\")
    .replace("\"", "\\\"")
    .replace("\n", "")
    .replace("\r", "")
}

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.secrets)
  alias(libs.plugins.google.services)
}

android {
  namespace = "com.example"
  compileSdk { version = release(37) { minorApiLevel = 0 } }

  defaultConfig {
    applicationId = "com.example.universalcameraextensions"
    minSdk = 24
    targetSdk = 37
    versionCode = 1
    versionName = "1.0"

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  // Do not remove or modify these signingConfigs. They are necessary for building, installing,
  // and updating Android apps in AI Studio.
  signingConfigs {
    create("release") {
      val keystorePath = System.getenv("KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks"
      storeFile = file(keystorePath)
      storePassword = System.getenv("STORE_PASSWORD")
      keyAlias = "upload"
      keyPassword = System.getenv("KEY_PASSWORD")
    }
    create("debugConfig") {
      storeFile = file("${rootDir}/debug.keystore")
      storePassword = "android"
      keyAlias = "androiddebugkey"
      keyPassword = "android"
    }
  }

  buildTypes {
    release {
      isCrunchPngs = false
      isMinifyEnabled = false
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      // Parameter lingkungan rilis dibaca dari CI environment variables / Gradle properties (-P), bukan hardcoded
      buildConfigField("String", "APP_ENVIRONMENT", "\"production\"")
      buildConfigField(
        "String",
        "PROJECT_ENV_ID",
        "\"${resolveBuildParam(providers, "CAMEXT_RELEASE_PROJECT_ID", "camext.release.projectId", "camext-production")}\"",
      )
      buildConfigField(
        "String",
        "DEFAULT_WSS_ENDPOINT",
        "\"${resolveBuildParam(providers, "CAMEXT_RELEASE_WSS_ENDPOINT", "camext.release.wssEndpoint", "")}\"",
      )
      buildConfigField(
        "String",
        "DEFAULT_BACKEND_PROXY_URL",
        "\"${resolveBuildParam(providers, "CAMEXT_RELEASE_BACKEND_URL", "camext.release.backendUrl", "")}\"",
      )
      buildConfigField(
        "String",
        "DEFAULT_WEB_DASHBOARD_URL",
        "\"${resolveBuildParam(providers, "CAMEXT_RELEASE_WEB_DASHBOARD_URL", "camext.release.webDashboardUrl", "")}\"",
      )
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      // Parameter lingkungan pengujian (debug/staging) terpisah dari rilis
      buildConfigField(
        "String",
        "APP_ENVIRONMENT",
        "\"${resolveBuildParam(providers, "CAMEXT_DEBUG_ENV", "camext.debug.env", "staging")}\"",
      )
      buildConfigField(
        "String",
        "PROJECT_ENV_ID",
        "\"${resolveBuildParam(providers, "CAMEXT_DEBUG_PROJECT_ID", "camext.debug.projectId", "camext-staging")}\"",
      )
      buildConfigField(
        "String",
        "DEFAULT_WSS_ENDPOINT",
        "\"${resolveBuildParam(providers, "CAMEXT_DEBUG_WSS_ENDPOINT", "camext.debug.wssEndpoint", "")}\"",
      )
      buildConfigField(
        "String",
        "DEFAULT_BACKEND_PROXY_URL",
        "\"${resolveBuildParam(providers, "CAMEXT_DEBUG_BACKEND_URL", "camext.debug.backendUrl", "")}\"",
      )
      buildConfigField(
        "String",
        "DEFAULT_WEB_DASHBOARD_URL",
        "\"${resolveBuildParam(providers, "CAMEXT_DEBUG_WEB_DASHBOARD_URL", "camext.debug.webDashboardUrl", "")}\"",
      )
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("debugConfig")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
  buildFeatures {
    compose = true
    buildConfig = true
  }
  testOptions { unitTests { isIncludeAndroidResources = true } }
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
}

// Configure the Secrets Gradle Plugin to use .env and .env.example files
// to match the convention used in Web projects.
secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
  ignoreList.add("FIREBASE_APPCHECK_DEBUG_TOKEN")
  ignoreList.add("MAPS_API_KEY")
  ignoreList.add("GEMINI_API_KEY")
  ignoreList.add("CAMEXT_.*")
}

googleServices { missingGoogleServicesStrategy = MissingGoogleServicesStrategy.WARN }

// Some unused dependencies are commented out below instead of being removed.
// This makes it easy to add them back in the future if needed.
dependencies {
  implementation(platform(libs.androidx.compose.bom))
  implementation(platform(libs.firebase.bom))
  // implementation(libs.accompanist.permissions)
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.camera.camera2)
  implementation(libs.androidx.camera.core)
  implementation(libs.androidx.camera.extensions)
  implementation(libs.androidx.camera.lifecycle)
  implementation(libs.androidx.camera.view)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  // implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  // implementation(libs.androidx.navigation.compose)
  // implementation(libs.androidx.room.ktx)
  // implementation(libs.androidx.room.runtime)
  implementation(libs.coil.compose)
  // implementation(libs.converter.moshi)
  // implementation(libs.firebase.ai)
  // Cloud Firestore untuk menyimpan profil registrasi pengguna:
  implementation(libs.firebase.firestore)

  // Firebase Auth dan Google Sign-In via Credential Manager:
  implementation(libs.firebase.auth)
  implementation(libs.androidx.credentials)
  implementation(libs.androidx.credentials.play.services)
  implementation(libs.googleid)
  implementation(libs.kotlinx.coroutines.play.services)
  // implementation(libs.firebase.appcheck.recaptcha)
  // implementation(libs.firebase.appcheck.debug)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  // implementation(libs.logging.interceptor)
  // implementation(libs.moshi.kotlin)
  implementation(libs.okhttp)
  implementation(libs.play.services.location)
  // Dinonaktifkan agar tidak ada API key Google Maps yang ditanam ke APK (pakai GPS + Intent Google Maps + Backend Proxy)
  // implementation(libs.play.services.maps)
  // implementation(libs.maps.compose)
  // implementation(libs.retrofit)
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.runner)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)
  // "ksp"(libs.androidx.room.compiler)
  // "ksp"(libs.moshi.kotlin.codegen)
}
