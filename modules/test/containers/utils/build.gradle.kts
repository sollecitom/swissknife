plugins {
    id("sollecitom.kotlin-test-support-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(libs.test.containers.junit.jupiter)
    api(projects.testUtils)
}