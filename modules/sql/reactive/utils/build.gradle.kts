plugins {
    id("sollecitom.kotlin-shared-database-adapter-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    // The R2DBC driver asks for an older reactor-netty than the reactor-core everything else resolves; Reactor's release train pairs them.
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