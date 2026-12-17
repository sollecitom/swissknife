plugins {
    id("sollecitom.kotlin-test-support-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(platform(libs.kotlinx.coroutines.bom))
    api(libs.kotlinx.coroutines.test)

    api(libs.junit.jupiter.api)
    api(libs.junit.jupiter.params)
    api(libs.assertk)

    runtimeOnly(libs.junit.jupiter.engine)
    runtimeOnly(libs.junit.platform.launcher)
    runtimeOnly(libs.kotlin.reflect)
}