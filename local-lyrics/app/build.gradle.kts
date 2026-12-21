plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "fr.delaguila.sunoexporter"
    compileSdk = 34
    defaultConfig {
        applicationId = "fr.delaguila.sunoparoles"
        minSdk = 29
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }
    signingConfigs {
        create("release") {
            System.getenv("SUNOEXP_SIGNING_FILE")?.let {
                storeFile = file(it)
                storePassword = System.getenv("SUNOEXP_SIGNING_PASSWORD")
                keyAlias = "sunoexp"
                keyPassword = storePassword
            }
        }
    }
    buildTypes { release { signingConfig = signingConfigs.getByName("release") } }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("androidx.activity:activity-ktx:1.8.2")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.7.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("de.sciss:jump3r:1.0.4")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
