plugins {
    id("sollecitom.kotlin-test-support-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.loggerCore)
    api(libs.assertk)

    testImplementation(projects.testUtils)
}
