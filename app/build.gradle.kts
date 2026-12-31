plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.secrets)
}

if (file("google-services.json").exists()) {
  apply(plugin = "com.google.gms.google-services")
}

android {
  namespace = "com.example"
  compileSdk { version = release(37) { minorApiLevel = 0 } }

  // Side-by-side variant switch via -PsonTubeVariant=lite|sontube (aliases: cbase|wbase; no productFlavors needed)
  val sonTubeVariant = (project.findProperty("sonTubeVariant") as? String ?: "cbase").lowercase()
  val isWBase = sonTubeVariant == "wbase" || sonTubeVariant == "sontube" || sonTubeVariant == "standard"
  val variantAppId = if (isWBase) "com.sontube.vilson" else "com.sontubelite.vilson"
  val variantLabel = "SonTube"
  val variantEngineName =
    if (isWBase) {
      "SonTube (3GB+ RAM · Balanced)"
    } else {
      "SonTube Lite (2GB RAM · Fast & Lite)"
    }

  val baseVersionName = "1.2.0"
  val resolvedVersionName =
    (project.findProperty("appVersionName") as? String)?.trim()?.takeIf { it.isNotEmpty() }
      ?: baseVersionName
  val resolvedVersionCode =
    (project.findProperty("appVersionCode") as? String)?.toIntOrNull()?.takeIf { it > 0 } ?: 3

  defaultConfig {
    applicationId = variantAppId
    minSdk = 28
    targetSdk = 37
    versionCode = resolvedVersionCode
    versionName = resolvedVersionName

    resValue("string", "launcher_app_name", variantLabel)
    resValue("color", "launcher_icon_bg", if (isWBase) "#FFFFFF" else "#000000")
    buildConfigField("boolean", "IS_W_BASE", isWBase.toString())
    buildConfigField("String", "ENGINE_VARIANT", "\"${if (isWBase) "wbase" else "cbase"}\"")
    buildConfigField("String", "ENGINE_DISPLAY_NAME", "\"$variantEngineName\"")

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  androidResources {
    localeFilters += listOf("en")
  }

  // Optional ABI splits activated via -PabiSplits=true for GitHub release builds
  if (project.hasProperty("abiSplits") && project.property("abiSplits") == "true") {
    splits {
      abi {
        isEnable = true
        reset()
        include("armeabi-v7a", "arm64-v8a")
        isUniversalApk = true
      }
    }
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
      isCrunchPngs = true
      isMinifyEnabled = true
      isShrinkResources = true
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("debugConfig")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
  }
  buildFeatures {
    compose = true
    buildConfig = true
    resValues = true
  }
  testOptions {
    unitTests {
      isIncludeAndroidResources = true
      all { testTask ->
        listOf(
            "robolectric.offline",
            "robolectric.dependency.dir",
            "robolectric.dependency.repo.url",
          )
          .forEach { prop ->
            providers.systemProperty(prop).orNull?.takeIf { it.isNotBlank() }?.let { value ->
              testTask.systemProperty(prop, value)
            }
          }
      }
    }
  }
  packaging {
    resources {
      excludes += setOf(
        "META-INF/androidx/**",
        "META-INF/*.version",
        "META-INF/*.kotlin_module",
        "META-INF/AL2.0",
        "META-INF/LGPL2.1",
        "META-INF/LICENSE*",
        "DebugProbesKt.bin",
        "kotlin/**/*.kotlin_builtins",
        "kotlin-tooling-metadata.json",
      )
    }
  }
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
}

// Unused dependencies are commented out to keep APK size minimal and builds fast.
dependencies {
  implementation(platform(libs.androidx.compose.bom))
  // implementation(platform(libs.firebase.bom))
  // implementation(libs.accompanist.permissions)
  implementation(libs.androidx.activity.compose)
  // implementation(libs.androidx.camera.camera2)
  // implementation(libs.androidx.camera.core)
  // implementation(libs.androidx.camera.lifecycle)
  // implementation(libs.androidx.camera.view)
  // implementation(libs.androidx.compose.material.icons.core)
  // implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  // implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  // implementation(libs.androidx.navigation.compose)
  // implementation(libs.androidx.room.ktx)
  // implementation(libs.androidx.room.runtime)
  // implementation(libs.coil.compose)
  // implementation(libs.converter.moshi)
  // implementation(libs.firebase.ai)
  // implementation(libs.firebase.firestore)
  // implementation(libs.firebase.auth)
  // implementation(libs.androidx.credentials)
  // implementation(libs.androidx.credentials.play.services)
  // implementation(libs.googleid)
  // implementation(libs.firebase.appcheck.recaptcha)
  // implementation(libs.firebase.appcheck.debug)
  implementation(libs.kotlinx.coroutines.android)
  // implementation(libs.kotlinx.coroutines.core)
  // implementation(libs.logging.interceptor)
  // implementation(libs.moshi.kotlin)
  // implementation(libs.okhttp)
  // implementation(libs.play.services.location)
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
