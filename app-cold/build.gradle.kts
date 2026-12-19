import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val keystoreProps = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

android {
    namespace = "org.gapvault.cold"
    compileSdk = 35

    defaultConfig {
        applicationId = "org.gapvault.cold"
        minSdk = 24
        targetSdk = 35
        // 版本编号 = major*10000 + minor*100 + patch；发布前必须递增。
        versionCode = 100
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // 冷端目标为 arm64-v8a 与 armeabi-v7a；保留 x86_64 供模拟器验证。
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }
    }

    signingConfigs {
        if (keystoreProps.isNotEmpty()) {
            create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.findByName("release")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }

    sourceSets {
        getByName("main") {
            // Monero wallet2 由 native/monero/build.sh 生成；缺少产物时构建仍可通过。
            jniLibs.srcDir(rootProject.file("native/monero/out"))
        }
    }

    lint {
        // 资源经运行时拼接（R.string 动态索引），未使用资源报告不可靠。
        disable += setOf("UnusedResources", "PluralsCandidate")
        abortOnError = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

/** 构建期校验：冷端合并清单不得包含 INTERNET 权限。 */
tasks.register("verifyNoInternetPermission") {
    dependsOn("processDebugManifest", "processReleaseManifest")
    doLast {
        for (variant in listOf("debug", "release")) {
            val manifests = fileTree(layout.buildDirectory.dir("intermediates/merged_manifests/$variant")) {
                include("**/AndroidManifest.xml")
            }.files
            check(manifests.isNotEmpty()) { "未找到 $variant 合并清单" }
            manifests.forEach { manifest ->
                for (permission in listOf("INTERNET", "ACCESS_NETWORK_STATE")) {
                    check(!manifest.readText().contains("android.permission.$permission")) {
                        "冷端清单包含 $permission 权限: ${manifest.absolutePath}"
                    }
                }
            }
        }
    }
}

dependencies {
    constraints {
        implementation("net.java.dev.jna:jna:5.17.0") {
            because("Use the same JNA version on JVM and Android with 16 KB x86_64 page support")
        }
    }
    implementation(project(":shared:ui"))
    implementation("org.bitcoindevkit:bdk-android:2.3.0")
    implementation("com.gorunjinian:bcur-kotlin-android:1.0.5")

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.fragment:fragment-ktx:1.8.5")
    implementation("androidx.biometric:biometric:1.1.0")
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
    implementation("com.google.zxing:core:3.5.4")

    // Argon2id 口令派生，native 覆盖 arm64-v8a、armeabi-v7a、x86、x86_64。
    implementation("com.lambdapioneer.argon2kt:argon2kt:1.6.0")

    testImplementation(kotlin("test-junit5"))
    testRuntimeOnly("org.junit.jupiter:junit-jupiter-engine:6.1.3")

    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:core-ktx:1.6.1")
    androidTestImplementation("androidx.collection:collection-jvm:1.4.4")
}

tasks.withType<Test> {
    useJUnitPlatform()
}
