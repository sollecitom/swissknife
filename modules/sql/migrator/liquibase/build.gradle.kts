plugins {
    id("sollecitom.kotlin-shared-database-adapter-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.sqlDomain)
    api(projects.sqlMigratorDomain)
    api(libs.liquibase)

    implementation(projects.loggerCore)

    runtimeOnly(libs.liquibase.slf4j)
    runtimeOnly(libs.snakeyaml)
}