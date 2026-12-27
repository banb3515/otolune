import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

fun propertiesOf(file: File) = Properties().apply { file.takeIf { it.exists() }?.inputStream()?.use(::load) }

val localProperties = propertiesOf(rootProject.file("local.properties"))

/** 배포용 서명 정보가 든 파일. 저장소 밖에 두고 local.properties 의 signing.properties 에 경로를 적는다. */
val signing = localProperties.getProperty("signing.properties")?.let { propertiesOf(File(it)) }
    ?.takeIf { it.keys.containsAll(listOf("storeFile", "storePassword", "keyAlias")) }

// 서명하지 못한 배포판은 설치되지 않으므로 만들지 않는다. 다른 빌드에는 영향이 없다.
if (signing == null && gradle.startParameter.taskNames.any { it.contains("Dist") }) {
    throw GradleException("dist 빌드에는 서명 정보가 필요합니다. local.properties 의 signing.properties 를 확인해 주세요.")
}

android {
    namespace = "app.otolune"
    compileSdk { version = release(37) { minorApiLevel = 2 } }

    defaultConfig {
        applicationId = "app.otolune"
        minSdk = 31
        targetSdk = 36
        versionCode = 5
        versionName = "0.1.4"
        // Client ID 는 비밀값이 아니다(PKCE). 비워 두면 앱 화면에서 입력한다.
        buildConfigField("String", "SPOTIFY_CLIENT_ID", "\"${localProperties.getProperty("spotify.clientId", "")}\"")
    }
    buildFeatures { compose = true; buildConfig = true }
    signingConfigs {
        if (signing != null) {
            create("dist") {
                storeFile = File(signing.getProperty("storeFile"))
                storePassword = signing.getProperty("storePassword")
                keyAlias = signing.getProperty("keyAlias")
                keyPassword = signing.getProperty("storePassword")
            }
        }
    }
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
        // 다른 사람에게 나눠 주는 판. Client ID 를 넣지 않아 각자 앱에서 입력한다.
        create("dist") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
            buildConfigField("String", "SPOTIFY_CLIENT_ID", "\"\"")
            signingConfig = signingConfigs.findByName("dist")
        }
    }
    // 테스트에서 android.util.Log 를 부르면 아무 일도 하지 않는다.
    testOptions { unitTests.isReturnDefaultValues = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // 발음 사전의 고지문(NOTICE.md)은 앱과 함께 나가야 한다. 겹치는 LICENSE.md 는 내용이 같다.
    packaging { resources.pickFirsts += "META-INF/*.md" }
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
    implementation("androidx.window:window:1.5.1")
    implementation("androidx.work:work-runtime:2.11.0")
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
