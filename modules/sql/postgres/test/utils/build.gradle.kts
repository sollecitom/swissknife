plugins {
    id("sollecitom.kotlin-test-support-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.sqlPostgresContainer)
    api(projects.testUtils)
    api(projects.sqlMigratorDomain)
    api(projects.sqlMigratorFlyway)

    runtimeOnly(projects.sqlPostgresMigratorFlyway)
}
