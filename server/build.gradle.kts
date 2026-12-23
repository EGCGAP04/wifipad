plugins {
    alias(libs.plugins.kotlin.jvm)
    application
}

kotlin {
    // Runs only on the PC, so it can use the same JDK as Gradle.
    jvmToolchain(25)
}

dependencies {
    implementation(project(":protocol"))
    implementation(libs.jna)
    testImplementation(libs.kotlin.test)
}

// JNA loads native code through JNI, which JDK 24+ warns about unless it is enabled.
val nativeAccess = "--enable-native-access=ALL-UNNAMED"

application {
    mainClass = "io.github.egcgap04.wifipad.server.MainKt"
    applicationDefaultJvmArgs = listOf(nativeAccess)
}

// Test client without a phone: ./gradlew :server:runFakeClient [--args="--help"]
tasks.register<JavaExec>("runFakeClient") {
    group = "application"
    description = "Sends an animated test pattern to the server at 60 Hz, or lists the servers with --discover."
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass = "io.github.egcgap04.wifipad.server.FakeClientKt"
}

tasks.test {
    useJUnitPlatform()
    jvmArgs(nativeAccess)
}
