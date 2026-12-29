plugins {
    id("sollecitom.kotlin-shared-database-adapter-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.sqlPostgresConnection)
    api(projects.readinessDomain)
    api(projects.coreDomain)
    api(libs.kotlinx.coroutines.core)

    implementation(projects.kotlinExtensions)
    implementation(projects.loggerCore)
    implementation(libs.postgres)
    implementation(libs.hikari)

    testImplementation(projects.testUtils)
    testImplementation(projects.sqlPostgresContainer)
}
