import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

val localProperties = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use(::load)
}

android {
    namespace = "app.otolune"
    compileSdk { version = release(37) { minorApiLevel = 2 } }

    defaultConfig {
        applicationId = "app.otolune"
        minSdk = 31
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
        // Client ID 는 비밀값이 아니다(PKCE). 비워 두면 앱 화면에서 입력한다.
        buildConfigField("String", "SPOTIFY_CLIENT_ID", "\"${localProperties.getProperty("spotify.clientId", "")}\"")
    }
    buildFeatures { compose = true; buildConfig = true }
    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            // 모의 서버용 가짜 값
            buildConfigField("String", "SPOTIFY_CLIENT_ID", "\"${"0".repeat(32)}\"")
            buildConfigField("String", "SPOTIFY_ACCOUNTS_URL", "\"http://127.0.0.1:8787\"")
            buildConfigField("String", "SPOTIFY_API_URL", "\"http://127.0.0.1:8787/v1\"")
        }
        release {
            buildConfigField("String", "SPOTIFY_ACCOUNTS_URL", "\"https://accounts.spotify.com\"")
            buildConfigField("String", "SPOTIFY_API_URL", "\"https://api.spotify.com/v1\"")
            isMinifyEnabled = false
            // 개인 기기 설치용이라 디버그 키로 서명한다.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    packaging { resources.excludes += "META-INF/*.md" }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.core:core-ktx:1.20.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.browser:browser:1.10.0")
    implementation("androidx.palette:palette-ktx:1.1.0")
    implementation("androidx.glance:glance-appwidget:1.2.0")
    implementation("io.coil-kt.coil3:coil-compose:3.7.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.7.0")
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    implementation("com.spotify.android:auth:5.0.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("com.atilika.kuromoji:kuromoji-ipadic:0.9.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver3:5.5.1")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
}
