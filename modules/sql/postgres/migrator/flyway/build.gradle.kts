plugins {
    id("sollecitom.kotlin-shared-database-adapter-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.sqlMigratorFlyway)

    implementation(libs.flyway.postgres)

    runtimeOnly(libs.postgres)

    testImplementation(projects.sqlPostgresContainer)
    testImplementation(projects.testUtils)
}
