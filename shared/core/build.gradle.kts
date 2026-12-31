plugins {
    kotlin("jvm")
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    constraints {
        testRuntimeOnly("net.java.dev.jna:jna:5.17.0") {
            because("Use the same JNA version on JVM and Android with 16 KB x86_64 page support")
        }
    }
    // JSON 解析；Apache-2.0。
    implementation("com.google.code.gson:gson:2.15.0")

    // EVM 离线签名：Keccak-256、secp256k1、PBKDF2/HMAC；MIT 风格许可。
    implementation("org.bouncycastle:bcprov-jdk18on:1.87")

    // BDK 与 bcur 由各平台模块提供具体制品：JVM 用 -jvm，Android 用 -android。
    compileOnly("org.bitcoindevkit:bdk-jvm:2.3.0")
    compileOnly("com.gorunjinian:bcur-kotlin-jvm:1.0.5")

    testImplementation("org.bitcoindevkit:bdk-jvm:2.3.0")
    testImplementation("com.gorunjinian:bcur-kotlin-jvm:1.0.5")
    testImplementation(kotlin("test-junit5"))
    testRuntimeOnly("org.junit.jupiter:junit-jupiter-engine:6.1.3")
}

tasks.test {
    useJUnitPlatform()
}
