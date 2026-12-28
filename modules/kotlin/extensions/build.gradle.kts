plugins {
    id("sollecitom.kotlin-shared-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(platform(libs.kotlinx.coroutines.bom))
    api(libs.kotlinx.coroutines.core)
    api(libs.kotlinx.coroutines.reactive)

    api(libs.kotlinx.datetime)

    testImplementation(projects.testUtils)
}