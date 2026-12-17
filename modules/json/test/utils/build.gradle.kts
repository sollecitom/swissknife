plugins {
    id("sollecitom.kotlin-test-support-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.jsonUtils)
    api(projects.testUtils)
    api(projects.complianceCheckerTestUtils)
}