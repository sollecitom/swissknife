plugins {
    id("sollecitom.kotlin-test-support-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.sqlPostgresContainer)
    api(projects.testUtils)
    api(projects.sqlMigratorDomain)

    implementation(projects.sqlMigratorFlyway)
    implementation(projects.sqlPostgresMigratorFlyway)
}
