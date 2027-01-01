plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

val hasGoogleServicesConfig = listOf(
    "google-services.json",
    "src/debug/google-services.json",
    "src/release/google-services.json",
).any { file(it).exists() }

fun runGitCommand(vararg args: String): String? = runCatching {
    val pb = ProcessBuilder(listOf("git") + args)
        .directory(rootProject.projectDir.parentFile)
        .redirectErrorStream(true)
    val macClt = file("/Library/Developer/CommandLineTools")
    if (macClt.exists() && pb.environment()["DEVELOPER_DIR"].isNullOrBlank()) {
        pb.environment()["DEVELOPER_DIR"] = macClt.absolutePath
    }
    val proc = pb.start()
    val output = proc.inputStream.bufferedReader().readText().trim()
    if (proc.waitFor() == 0 && output.isNotEmpty()) output else null
}.getOrNull()

val gitCommitCount: Int = System.getenv("ALPHA_COMMIT_COUNT")?.toIntOrNull()
    ?: runGitCommand("rev-list", "--count", "HEAD")?.toIntOrNull()
    ?: 1
val gitCommitSha: String = System.getenv("ALPHA_COMMIT_SHA")
    ?.trim()
    ?.take(7)
    ?.takeIf { it.isNotEmpty() }
    ?: runGitCommand("rev-parse", "--short=7", "HEAD")
    ?: "local"
val resolvedVersionCode: Int = System.getenv("ALPHA_VERSION_CODE")?.toIntOrNull()
    ?: (100 + gitCommitCount)

android {
    namespace = "in.suneha.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "in.jkettilah.app"
        minSdk = 26
        targetSdk = 35
        versionCode = resolvedVersionCode
        versionName = "0.1.0"

        buildConfigField(
            "String",
            "API_BASE_URL",
            "\"https://suneha-api.syimtxoxo.workers.dev\""
        )
        buildConfigField(
            "boolean",
            "FCM_CONFIGURED",
            hasGoogleServicesConfig.toString()
        )
        buildConfigField(
            "String",
            "GIT_COMMIT_SHA",
            "\"$gitCommitSha\""
        )
    }

    val keystorePath = System.getenv("ANDROID_KEYSTORE_PATH")
    val keystorePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
    val keyAliasName = System.getenv("ANDROID_KEY_ALIAS")
    val keyAliasPassword = System.getenv("ANDROID_KEY_PASSWORD")
    val hasReleaseSigning = !keystorePath.isNullOrBlank() &&
        !keystorePassword.isNullOrBlank() &&
        !keyAliasName.isNullOrBlank() &&
        !keyAliasPassword.isNullOrBlank()

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(keystorePath!!)
                storePassword = keystorePassword
                keyAlias = keyAliasName
                keyPassword = keyAliasPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            buildConfigField("boolean", "ALPHA_UPDATER_ENABLED", "false")
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-alpha.$gitCommitCount"
            buildConfigField("boolean", "ALPHA_UPDATER_ENABLED", "true")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    debugImplementation(libs.androidx.ui.tooling)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime.ktx)

    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.messaging)

    testImplementation(libs.junit)
}

if (hasGoogleServicesConfig) {
    apply(plugin = "com.google.gms.google-services")
}
