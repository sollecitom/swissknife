plugins {
    id("sollecitom.kotlin-shared-database-adapter-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.sqlMigratorLiquibase)

    implementation(projects.loggerCore)

    testImplementation(projects.sqlPostgresContainer)
    testImplementation(projects.testUtils)
    testRuntimeOnly(libs.postgres)
}