import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Публичный токен приложения YummyAnime: переменная окружения или .env в корне. Приватный токен сюда не попадает.
val env = Properties().apply { rootProject.file(".env").takeIf { it.exists() }?.reader()?.use(::load) }
val publicToken: String = System.getenv("YANI_PUBLIC_TOKEN") ?: env.getProperty("YANI_PUBLIC_TOKEN").orEmpty()

// Подпись релиза: -PsigningProperties=/путь/signing.properties (storeFile, storePassword, keyAlias, keyPassword)
val signing: Properties? = (findProperty("signingProperties") as String?)?.let { p -> Properties().apply { file(p).reader().use(::load) } }

android {
    namespace = "ru.feskolech.yanimetv"
    compileSdk = 36
    defaultConfig {
        applicationId = "ru.feskolech.yanimetv"
        minSdk = 24
        targetSdk = 36
        versionCode = 6
        versionName = "0.4.1"
        buildConfigField("String", "YANI_TOKEN", "\"$publicToken\"")
        buildConfigField("String", "API_BASE", "\"https://api.yani.tv\"")
        buildConfigField("String", "UPDATES", "\"https://api.github.com/repos/feskolech/YAnimeTV/releases/latest\"")
    }
    signingConfigs {
        if (signing != null) create("release") {
            storeFile = file(signing.getProperty("storeFile"))
            storePassword = signing.getProperty("storePassword")
            keyAlias = signing.getProperty("keyAlias")
            keyPassword = signing.getProperty("keyPassword")
        }
    }
    buildTypes {
        // Проверка входа без настоящего аккаунта: -PapiBase=http://10.0.2.2:8098
        debug { (findProperty("apiBase") as String?)?.let { buildConfigField("String", "API_BASE", "\"$it\"") }; (findProperty("updates") as String?)?.let { buildConfigField("String", "UPDATES", "\"$it\"") }
            // -Pshrink: та же проверка, но с кодом, сжатым как в релизе
            if (hasProperty("shrink")) { isMinifyEnabled = true; proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro") } }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Без своего ключа релиз подписывается отладочным: такой APK годится только для проверки
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.foundation)
    implementation(libs.compose.ui)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.exoplayer.dash)
    implementation(libs.media3.ui)
    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver) { exclude(group = "org.jetbrains.kotlin") }
}
