plugins {
    id("sollecitom.kotlin-shared-database-adapter-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    // Reactor's release train keeps its libraries on matching versions: reactor-pool under r2dbc-pool here, and reactor-netty
    // under the Postgres driver that sql-postgres-utils declares on top of this module.
    api(platform(libs.reactor.bom))
    api(projects.sqlDomain)
    api(libs.r2dbc.spi)
    api(libs.r2dbc.pool)
    api(libs.spring.r2dbc)
    api(projects.coreDomain)
    api(projects.readinessDomain)

    implementation(libs.kotlinx.coroutines.reactor)

    implementation(projects.kotlinExtensions)

    testImplementation(projects.testUtils)
}