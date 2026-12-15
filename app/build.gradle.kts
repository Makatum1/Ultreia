// import com.google.gms.googleservices.GoogleServicesPlugin.MissingGoogleServicesStrategy
import java.io.File
import java.security.SecureRandom
import java.time.LocalDate
import java.util.Base64
import java.util.Locale
import java.util.Properties
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  // alias(libs.plugins.secrets)
  // alias(libs.plugins.google.services)
}

android {
  namespace = "com.example"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  val localProps = Properties()
  val localPropsFile = rootProject.file("local.properties")
  if (localPropsFile.exists()) {
    localPropsFile.inputStream().use { localProps.load(it) }
  }

  defaultConfig {
    applicationId = "com.aistudio.caminosantiago.hikrgp"
    minSdk = 24
    targetSdk = 36
    val today = LocalDate.now()
    val yy = today.year % 100
    val mm = today.monthValue
    val dd = today.dayOfMonth
    versionCode = yy * 10000 + mm * 100 + dd
    versionName = String.format(Locale.US, "%02d.%02d.%02d", yy, mm, dd)

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

    fun hashPasscodeWithSalt(passcode: String): Pair<String, String> {
      if (passcode.isBlank()) return "" to ""
      val salt = ByteArray(16)
      SecureRandom().nextBytes(salt)
      val spec = PBEKeySpec(passcode.toCharArray(), salt, 120_000, 256)
      val hash = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
      val enc = Base64.getEncoder()
      return enc.encodeToString(salt) to enc.encodeToString(hash)
    }

    val limitedPass = (localProps.getProperty("AI_LIMITED_PASSCODE") ?: System.getenv("AI_LIMITED_PASSCODE") ?: "").trim()
    val unlimitedPass = (localProps.getProperty("AI_UNLIMITED_PASSCODE") ?: System.getenv("AI_UNLIMITED_PASSCODE") ?: "").trim()
    val (limitedSalt, limitedHash) = hashPasscodeWithSalt(limitedPass)
    val (unlimitedSalt, unlimitedHash) = hashPasscodeWithSalt(unlimitedPass)

    buildConfigField("String", "AI_LIMITED_SALT", "\"$limitedSalt\"")
    buildConfigField("String", "AI_LIMITED_HASH", "\"$limitedHash\"")
    buildConfigField("String", "AI_UNLIMITED_SALT", "\"$unlimitedSalt\"")
    buildConfigField("String", "AI_UNLIMITED_HASH", "\"$unlimitedHash\"")

    fun obfuscateKeyAtBuild(rawKey: String): Pair<String, String> {
      if (rawKey.isBlank()) return "" to ""
      val rawBytes = rawKey.toByteArray(Charsets.UTF_8)
      val mask = ByteArray(rawBytes.size)
      SecureRandom().nextBytes(mask)
      val xored = ByteArray(rawBytes.size) { i -> (rawBytes[i].toInt() xor mask[i].toInt()).toByte() }
      val enc = Base64.getEncoder()
      return enc.encodeToString(xored) to enc.encodeToString(mask)
    }

    val geoapifyRaw = (localProps.getProperty("GEOAPIFY_API_KEY") ?: System.getenv("GEOAPIFY_API_KEY") ?: "").trim()
    val (geoEnc, geoMask) = obfuscateKeyAtBuild(geoapifyRaw)
    buildConfigField("String", "GEOAPIFY_KEY_ENC", "\"$geoEnc\"")
    buildConfigField("String", "GEOAPIFY_KEY_MASK", "\"$geoMask\"")
  }

  // Do not remove or modify these signingConfigs. They are necessary for building, installing,
  // and updating Android apps in AI Studio.
  signingConfigs {
    create("release") {
      val keystorePath = project.findProperty("RELEASE_KEYSTORE_PATH") as String?
        ?: localProps.getProperty("RELEASE_KEYSTORE_PATH")
        ?: System.getenv("KEYSTORE_PATH")
      val keystorePassword = project.findProperty("RELEASE_KEYSTORE_PASSWORD") as String?
        ?: localProps.getProperty("RELEASE_KEYSTORE_PASSWORD")
        ?: System.getenv("STORE_PASSWORD")
      val releaseAlias = project.findProperty("RELEASE_KEY_ALIAS") as String?
        ?: localProps.getProperty("RELEASE_KEY_ALIAS")
        ?: System.getenv("KEY_ALIAS")
      val releaseKeyPassword = project.findProperty("RELEASE_KEY_PASSWORD") as String?
        ?: localProps.getProperty("RELEASE_KEY_PASSWORD")
        ?: System.getenv("KEY_PASSWORD")

      if (!keystorePath.isNullOrBlank()) {
        storeFile = file(keystorePath)
      }
      if (!keystorePassword.isNullOrBlank()) {
        storePassword = keystorePassword
      }
      if (!releaseAlias.isNullOrBlank()) {
        keyAlias = releaseAlias
      }
      if (!releaseKeyPassword.isNullOrBlank()) {
        keyPassword = releaseKeyPassword
      }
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

afterEvaluate {
  val releaseDir = File(layout.buildDirectory.asFile.get(), "outputs/apk/release")
  val rootDest = File(rootDir, "Ultreia.apk")
  tasks.findByName("assembleRelease")?.doLast {
    val releaseApk = File(releaseDir, "app-release.apk")
    val altApk = File(releaseDir, "Ultreia.apk")
    val src = if (releaseApk.exists()) releaseApk else if (altApk.exists()) altApk else null
    src?.let {
      if (rootDest.exists()) {
        rootDest.delete()
      }
      it.copyTo(rootDest, overwrite = true)
      val destInRelease = File(releaseDir, "Ultreia.apk")
      if (destInRelease.canonicalPath != it.canonicalPath) {
        if (destInRelease.exists()) {
          destInRelease.delete()
        }
        it.copyTo(destInRelease, overwrite = true)
      }
      println("APK copiado y sobreescrito exitosamente en: ${rootDest.absolutePath}")
    }
  }
}

// Configure the Secrets Gradle Plugin to use .env and .env.example files if enabled
// secrets {
//   propertiesFileName = ".env"
//   defaultPropertiesFileName = ".env.example"
//   ignoreList.add("FIREBASE_APPCHECK_DEBUG_TOKEN")
// }

// googleServices { missingGoogleServicesStrategy = MissingGoogleServicesStrategy.WARN }

// Some unused dependencies are commented out below instead of being removed.
// This makes it easy to add them back in the future if needed.
dependencies {
  implementation(platform(libs.androidx.compose.bom))
  // implementation(platform(libs.firebase.bom))
  // implementation(libs.accompanist.permissions)
  implementation(libs.androidx.activity.compose)
  // implementation(libs.androidx.camera.camera2)
  // implementation(libs.androidx.camera.core)
  // implementation(libs.androidx.camera.lifecycle)
  // implementation(libs.androidx.camera.view)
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
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  implementation(libs.coil.compose)
  // implementation(libs.converter.moshi)
  // implementation(libs.firebase.ai)
  // Uncomment to use Firestore:
  // implementation(libs.firebase.firestore)

  // Uncomment ALL FOUR of the following dependencies together to use Firebase Auth and Google
  // Sign-In via Credential Manager:
  // implementation(libs.firebase.auth)
  // implementation(libs.androidx.credentials)
  // implementation(libs.androidx.credentials.play.services)
  // implementation(libs.googleid)
  // implementation(libs.firebase.appcheck.recaptcha)
  // implementation(libs.firebase.appcheck.debug)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  // implementation(libs.logging.interceptor)
  // implementation(libs.moshi.kotlin)
  implementation(libs.okhttp)
  implementation(libs.osmdroid.android)
  implementation(libs.play.services.auth)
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
  "ksp"(libs.androidx.room.compiler)
  // "ksp"(libs.moshi.kotlin.codegen)
}

ksp {
  arg("room.schemaLocation", "$projectDir/schemas")
}

