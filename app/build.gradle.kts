import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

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
        versionCode = 10000
        versionName = "1.0.0"
        // versionCode = major*10000 + minor*100 + patch (như QLHS: 1.4.0 =
        // 10400) — mã này chỉ tăng, không giảm, để APK mới cài đè được
        // bản cũ và nút cập nhật trong app so semver đúng.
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

    sourceSets {
        getByName("main") {
            // Model OCR gói sẵn lúc build (xem task downloadVieTrainedData
            // bên dưới): asset "tessdata/vie.traineddata" trong APK.
            assets.srcDir(layout.buildDirectory.dir("generated/assets"))
        }
    }
}

// ====================================================================== Model OCR gói trong APK
// Tải model Tesseract tiếng Việt `vie.traineddata` (531 KB) và gói vào assets
// lúc build, để Tesseract chạy offline hoàn toàn, không cần tải qua mạng
// lần đầu nữa. Trước đây model chỉ tải lúc OCR đầu tiên — máy nào mất mạng
// hoặc tải lỗi (vd file bị xóa khi gỡ/cài lại app) là cả 2 engine OCR đều
// rớt. File tải từ tesseract-ocr/tessdata_fast, kiểm tra đúng kích thước +
// SHA-256 (khớp hằng số trong TesseractOcrEngine.kt); build FAIL rõ ràng
// nếu tải lỗi/sai. Chỉ tải ở CI/lúc build — KHÔNG commit file nhị phân
// vào repo (GitHub MCP làm hỏng byte).
val vieTrainedDataUrl = "https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/main/vie.traineddata"
val vieTrainedDataSize = 531275L
val vieTrainedDataSha256 = "79df64caf7bcfb2a27df5042ecb6121e196eada34da774956995747636d5bfa1"
val vieTrainedDataFile = layout.buildDirectory.file("generated/assets/tessdata/vie.traineddata")

fun sha256Hex(f: File): String {
    val md = MessageDigest.getInstance("SHA-256")
    f.inputStream().use { input ->
        val buf = ByteArray(8192)
        var n: Int
        while (input.read(buf).also { n = it } > 0) md.update(buf, 0, n)
    }
    return md.digest().joinToString("") { "%02x".format(it) }
}

val downloadVieTrainedData by tasks.registering {
    description = "Tải vie.traineddata (Tesseract, tiếng Việt) và gói vào assets"
    group = "build"
    outputs.file(vieTrainedDataFile)
    doLast {
        val target = vieTrainedDataFile.get().asFile
        if (target.exists() && target.length() == vieTrainedDataSize && sha256Hex(target) == vieTrainedDataSha256) {
            logger.lifecycle("vie.traineddata đã có sẵn và đúng, bỏ qua tải.")
            return@doLast
        }
        target.parentFile.mkdirs()
        logger.lifecycle("Đang tải vie.traineddata từ $vieTrainedDataUrl ...")
        val tmp = File(target.parentFile, "vie.traineddata.tmp")
        try {
            val conn = URL(vieTrainedDataUrl).openConnection() as HttpURLConnection
            conn.connectTimeout = 30_000
            conn.readTimeout = 120_000
            conn.setRequestProperty("User-Agent", "TuVanBan-Android")
            if (conn.responseCode != HttpURLConnection.HTTP_OK) {
                throw GradleException("Không tải được vie.traineddata: HTTP ${conn.responseCode} từ $vieTrainedDataUrl")
            }
            conn.inputStream.use { input -> tmp.outputStream().use { out -> input.copyTo(out) } }
            conn.disconnect()
        } catch (e: GradleException) {
            throw e
        } catch (e: Exception) {
            throw GradleException("Không tải được vie.traineddata từ $vieTrainedDataUrl: ${e.message}", e)
        }
        if (tmp.length() != vieTrainedDataSize) {
            tmp.delete()
            throw GradleException("vie.traineddata tải về sai kích thước: ${tmp.length()} byte (cần $vieTrainedDataSize).")
        }
        if (sha256Hex(tmp) != vieTrainedDataSha256) {
            tmp.delete()
            throw GradleException("vie.traineddata tải về sai SHA-256 — có thể mạng lỗi hoặc file trên server đã đổi.")
        }
        tmp.renameTo(target)
        logger.lifecycle("Đã tải vie.traineddata (${target.length()} byte, SHA-256 đúng).")
    }
}

tasks.named("preBuild") { dependsOn(downloadVieTrainedData) }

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
