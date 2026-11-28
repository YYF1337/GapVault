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
