plugins {
    id("sollecitom.kotlin-shared-database-adapter-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.sqlDomain)
    api(projects.configurationDomain)
    api(projects.coreDomain)

    implementation(libs.postgres)

    testImplementation(projects.testUtils)
    testImplementation(projects.kotlinExtensions)
    testImplementation(projects.sqlPostgresContainer)
}
