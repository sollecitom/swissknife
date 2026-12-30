plugins {
    id("sollecitom.kotlin-shared-adapter-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.configurationDomain)
    api(projects.configurationHttp4k)
    implementation(platform(libs.http4k.bom))
    // Brings Jackson 2 and SnakeYAML at compile scope too: neither is declared anywhere else, so http4k alone sets their versions.
    implementation(libs.http4k.format.jackson.yaml)
    implementation(projects.resourceUtils)
    testImplementation(projects.testUtils)
    testImplementation(projects.kotlinFailurePolicy)
}
