plugins {
    id("sollecitom.kotlin-shared-http-adapter-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(libs.http4k.core)
    api(platform(libs.http4k.bom))

    testImplementation(projects.testUtils)
    testImplementation(projects.kotlinFailurePolicy)
}
