plugins {
    id("sollecitom.kotlin-test-support-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.avroSchemaCatalogueDomain)
    api(projects.coreTestUtils)

    implementation(projects.kotlinFailurePolicy)
}