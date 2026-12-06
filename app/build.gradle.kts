plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "com.vijin.autobot"
    compileSdk = 34
    defaultConfig { applicationId = "com.vijin.autobot.pro"; minSdk = 26; targetSdk = 34; versionCode = 10; versionName = "2.6.1" }
    signingConfigs { create("fixed") { storeFile = file("autobot.jks"); storePassword = "autobot123"; keyAlias = "autobot"; keyPassword = "autobot123" } }
    buildTypes { getByName("debug") { signingConfig = signingConfigs.getByName("fixed") } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies { implementation("androidx.core:core-ktx:1.13.1"); implementation("com.google.mlkit:text-recognition:16.0.1") }
