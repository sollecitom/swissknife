plugins {
    id("sollecitom.kotlin-shared-database-adapter-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.sqlMigratorFlyway)
    api(projects.sqlPostgresConnection)

    implementation(libs.flyway.postgres) {
        // Kept by Flyway only for API compatibility; it registers a database type that also claims jdbc:postgresql: URLs.
        exclude(group = "org.flywaydb", module = "flyway-database-cockroachdb")
    }

    testImplementation(projects.sqlPostgresContainer)
    testImplementation(projects.testUtils)
}
