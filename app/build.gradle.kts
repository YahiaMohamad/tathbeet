import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.tathbeet.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.tathbeet.app"
        minSdk = 26
        targetSdk = 34
        // رقم الإصدار = رقم تشغيل البناء على GitHub (نفس رقم وسم الإصدار build-N)، فيعرف التطبيق أن هناك أحدث
        versionCode = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 4
        versionName = "0.7"

        // إعدادات Firebase (ليست أسرارًا). إن لم يوجد الملف تبقى المزامنة معطّلة ويعمل التطبيق محليًا.
        val fb = Properties().apply {
            val f = rootProject.file("app/firebase.properties")
            if (f.exists()) f.inputStream().use { load(it) }
        }
        buildConfigField("String", "FIREBASE_API_KEY", "\"${fb.getProperty("apiKey", "")}\"")
        buildConfigField("String", "FIREBASE_APP_ID", "\"${fb.getProperty("appId", "")}\"")
        buildConfigField("String", "FIREBASE_PROJECT_ID", "\"${fb.getProperty("projectId", "")}\"")
        // معرّف عميل الويب (من google-services.json، نوع client_type 3) لتسجيل الدخول بجوجل
        buildConfigField("String", "FIREBASE_WEB_CLIENT_ID", "\"${fb.getProperty("webClientId", "")}\"")
    }
    // كتالوج تطبيقاتنا: نسخة منه تُرفق مع التطبيق
    sourceSets["main"].assets.srcDir("../catalog")
    signingConfigs {
        // مفتاح ثابت حتى تُثبَّت التحديثات فوق النسخة السابقة دون حذفها
        // كلمة السر تُقرأ من أسرار GitHub (KEYSTORE_PASSWORD) ولا تُكتب في الكود
        val pw = System.getenv("KEYSTORE_PASSWORD").orEmpty()
        if (pw.isNotEmpty()) create("app") {
            storeFile = file("release.keystore")
            storePassword = pw
            keyAlias = "tathbeet"
            keyPassword = pw
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.findByName("app") ?: signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    testOptions.unitTests {
        isIncludeAndroidResources = true
        all {
            it.systemProperty("robolectric.graphicsMode", "NATIVE")
            it.systemProperty("roborazzi.test.record", "true")
            it.systemProperty("tathbeet.data", System.getenv("TATHBEET_DATA") ?: "")
            it.maxHeapSize = "2g"
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("org.robolectric:robolectric:4.13")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.26.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.26.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    val bom = platform("androidx.compose:compose-bom:2024.09.03")
    testImplementation(bom)
    implementation(bom)
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.8.1")
    implementation(platform("com.google.firebase:firebase-bom:33.5.1"))
    implementation("com.google.firebase:firebase-firestore")
    implementation("com.google.firebase:firebase-auth")
    implementation("androidx.credentials:credentials:1.3.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.3.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")
}
