plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("org.jetbrains.kotlin.kapt")
}

android {
    namespace = "vn.tuvanban"
    compileSdk = 34

    defaultConfig {
        applicationId = "vn.tuvanban"
        minSdk = 26
        targetSdk = 34
        versionCode = 2
        versionName = "1.1.0"
        // Tesseract4Android kèm .so native cho 4 ABI; chỉ giữ ARM (máy thật)
        // để APK nhẹ — bỏ x86/x86_64 (chỉ có trên giả lập).
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    signingConfigs {
        create("release") {
            val ksPath = System.getenv("KEYSTORE_FILE")
            if (!ksPath.isNullOrBlank()) {
                storeFile = file(ksPath)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (!System.getenv("KEYSTORE_FILE").isNullOrBlank()) {
                signingConfig = signingConfigs.getByName("release")
            }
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
    }
    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.14"
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.06.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.2")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.2")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.6.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    implementation("androidx.room:room-paging:2.6.1")
    kapt("androidx.room:room-compiler:2.6.1")
    implementation("androidx.paging:paging-runtime-ktx:3.3.2")
    implementation("androidx.paging:paging-compose:3.3.2")
    implementation("net.i2p.crypto:eddsa:0.3.0")
    // OCR dự phòng: ML Kit bản "unbundled" qua Google Play Services
    // (PlayServicesOcrEngine.kt) — chỉ dùng khi Tesseract chưa sẵn sàng
    // (vd không tải được vie.traineddata). Artifact chỉ ~52 KB thin client,
    // model do Play Services tải lần đầu. Bản cũ dùng ML Kit bundled
    // (com.google.mlkit:text-recognition) và thử OCR mà không kiểm tra Play
    // Services có sẵn không — lỗi của nó lọt ra UI dưới dạng mã thô khó hiểu
    // ("k3.R0", "j3.S0"). Giống Law Viewer.
    implementation("com.google.android.gms:play-services-mlkit-text-recognition:19.0.2")
    // Trích text layer PDF trước khi OCR — cùng thư viện với Law Viewer
    // (PdfText.kt): PdfBox-Android, Java thuần, không kèm .so OCR, có sẵn
    // trên Maven Central (không cần thêm repo).
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    // OCR chính: Tesseract 5 + model tiếng Việt `vie` (TesseractOcr.kt).
    // ML Kit Latin KHÔNG có model tiếng Việt nên đọc văn bản scan sai dấu —
    // Tesseract `vie` là engine offline tốt nhất cho văn bản in tiếng Việt,
    // giống bản Windows và Law Viewer. Tesseract4Android 4.9.0 = Tesseract
    // 5.5.1, hỗ trợ 16 KB page size của Android 15, minSdk 21; phát hành qua
    // JitPack (xem settings.gradle.kts). ML Kit giữ lại làm dự phòng.
    implementation("cz.adaptech.tesseract4android:tesseract4android:4.9.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("androidx.room:room-testing:2.6.1")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")
    testImplementation("org.robolectric:robolectric:4.11")
    testImplementation("androidx.test:core:1.6.1")
}
