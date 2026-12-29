plugins {
    id("sollecitom.kotlin-test-support-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.sqlPostgresUtils)
    api(projects.testContainersUtils)
    api(projects.coreDomain)
    api(libs.test.containers.postgres)

    runtimeOnly(libs.postgres)

    testImplementation(projects.coreTestUtils)
}