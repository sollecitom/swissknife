plugins {
    id("sollecitom.kotlin-test-support-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    implementation(projects.loggingStandardConfiguration)
    implementation(libs.junit.platform.launcher)

    testImplementation(projects.testUtils)
}
