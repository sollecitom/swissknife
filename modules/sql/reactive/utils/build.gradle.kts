plugins {
    id("sollecitom.kotlin-shared-database-adapter-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.sqlDomain)
    api(libs.r2dbc.spi)
    api(libs.r2dbc.pool)
    api(libs.spring.data.r2dbc)
    api(projects.coreDomain)
    api(projects.readinessDomain)

    implementation(libs.kotlinx.coroutines.reactor)

    implementation(projects.kotlinExtensions)

    testImplementation(projects.testUtils)
}