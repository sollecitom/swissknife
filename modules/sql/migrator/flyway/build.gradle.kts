plugins {
    id("sollecitom.kotlin-shared-database-adapter-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.sqlDomain)
    api(projects.sqlMigratorDomain)

    implementation(projects.loggerCore)
    implementation(libs.flyway.core)
}
