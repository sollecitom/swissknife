plugins {
    id("sollecitom.kotlin-shared-adapter-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(libs.micrometer.core)
    api(projects.coreDomain)

    testImplementation(projects.testUtils)
    testImplementation(projects.loggerTestUtils)
}
