plugins {
    id("sollecitom.kotlin-shared-database-adapter-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.sqlPostgresUtils)
    api(projects.paginationDomain)

    testImplementation(projects.sqlPostgresContainer)
    testImplementation(projects.testUtils)
}