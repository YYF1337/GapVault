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
    // JSON 解析；Apache-2.0。
    implementation("com.google.code.gson:gson:2.11.0")

    // EVM 离线签名：Keccak-256、secp256k1、PBKDF2/HMAC；MIT 风格许可。
    implementation("org.bouncycastle:bcprov-jdk18on:1.78.1")

    // BDK 与 bcur 由各平台模块提供具体制品：JVM 用 -jvm，Android 用 -android。
    compileOnly("org.bitcoindevkit:bdk-jvm:1.2.0")
    compileOnly("com.gorunjinian:bcur-kotlin-jvm:1.0.5")

    testImplementation("org.bitcoindevkit:bdk-jvm:1.2.0")
    testImplementation("com.gorunjinian:bcur-kotlin-jvm:1.0.5")
    testImplementation(kotlin("test-junit5"))
    testRuntimeOnly("org.junit.jupiter:junit-jupiter-engine:5.11.3")
}

tasks.test {
    useJUnitPlatform()
}
