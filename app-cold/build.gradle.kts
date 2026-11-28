plugins {
    id("com.android.application")
    kotlin("android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "org.gapsigner.cold"
    compileSdk = 34

    defaultConfig {
        applicationId = "org.gapsigner.cold"
        minSdk = 24
        targetSdk = 34
        versionCode = 1
        versionName = "0.1.0"
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

/** 构建期校验：冷端合并清单不得包含 INTERNET 权限。 */
tasks.register("verifyNoInternetPermission") {
    dependsOn("processDebugMainManifest")
    doLast {
        val merged = fileTree(layout.buildDirectory.dir("intermediates")) {
            include("**/merged_manifests/**/AndroidManifest.xml")
        }.files
        check(merged.isNotEmpty()) { "未找到合并清单" }
        merged.forEach { manifest ->
            check(!manifest.readText().contains("android.permission.INTERNET")) {
                "冷端清单包含 INTERNET 权限: ${manifest.absolutePath}"
            }
        }
    }
}

dependencies {
    implementation(project(":core"))
    implementation("org.bitcoindevkit:bdk-android:1.2.0")
    implementation("com.gorunjinian:bcur-kotlin-android:1.0.5")

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("androidx.camera:camera-camera2:1.4.0")
    implementation("androidx.camera:camera-lifecycle:1.4.0")
    implementation("androidx.camera:camera-view:1.4.0")
    implementation("com.google.mlkit:barcode-scanning:17.3.0")
    implementation("com.google.zxing:core:3.5.3")
}
