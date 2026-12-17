plugins {
    id("sollecitom.kotlin-test-support-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.natsClient)
    api(projects.testContainersUtils)
    api(projects.coreTestUtils)
}