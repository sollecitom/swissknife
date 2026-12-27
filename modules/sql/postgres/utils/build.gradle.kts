plugins {
    id("sollecitom.kotlin-shared-database-adapter-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.sqlReactiveUtils)
    api(libs.r2dbc.postgres)
    api(projects.readinessDomain)

    implementation(projects.loggerCore)

    testImplementation(projects.testUtils)
    testImplementation(projects.sqlPostgresContainer)
    testImplementation(projects.loggerTestUtils)
}