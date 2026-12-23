import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// リリース用の署名(更新できるように、いつも同じ鍵で署名する)。
// keystore.properties(PC)か、環境変数(GitHub Actions)から読む。なければ署名しない。
val signProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun sign(key: String, env: String): String? = signProps.getProperty(key) ?: System.getenv(env)

android {
    namespace = "io.github.sunaneko1223.mcsm"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.sunaneko1223.mcsm"
        minSdk = 26
        targetSdk = 35
        versionCode = 10
        versionName = "0.4.3"
    }

    signingConfigs {
        val store = sign("storeFile", "MCSM_KEYSTORE")
        if (store != null) {
            create("release") {
                storeFile = rootProject.file(store)
                storePassword = sign("storePassword", "MCSM_KEYSTORE_PASSWORD")
                keyAlias = sign("keyAlias", "MCSM_KEY_ALIAS")
                keyPassword = sign("keyPassword", "MCSM_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            // 使っていないコードと画像を取り除いて、APK を小さく・起動を速くする
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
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
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")
    testImplementation("junit:junit:4.13.2")
}
