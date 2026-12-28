plugins {
    id("sollecitom.kotlin-shared-database-adapter-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.sqlMigratorFlyway)

    runtimeOnly(libs.flyway.postgres)
    runtimeOnly(libs.postgres)

    testImplementation(projects.sqlPostgresContainer)
    testImplementation(projects.testUtils)
    testImplementation(libs.flyway.core)
}
