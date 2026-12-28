plugins {
    id("sollecitom.kotlin-shared-database-adapter-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.sqlDomain)
    api(projects.sqlMigratorDomain)
    api(libs.flyway.core)

    implementation(projects.loggerCore)

    testImplementation(projects.sqlPostgresMigratorFlyway)
    testImplementation(projects.sqlPostgresContainer)
    testImplementation(projects.testUtils)
}
