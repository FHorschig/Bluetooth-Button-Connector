plugins {
    id("com.android.application") version "8.5.2" apply false
    id("org.jetbrains.kotlin.android") version "1.9.24" apply false
    id("io.gitlab.arturbosch.detekt") version "1.23.6" apply false
    id("org.jlleitschuh.gradle.ktlint") version "12.1.1" apply false
}

tasks.register("qualityGate") {
    group = "verification"
    description = "Runs ktlint, detekt, JVM unit tests, Android lint, and debug APK assembly."
    dependsOn(
        ":app:ktlintCheck",
        ":app:detekt",
        ":app:testDebugUnitTest",
        ":app:lintDebug",
        ":app:assembleDebug"
    )
}
