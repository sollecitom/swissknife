plugins {
    id("sollecitom.kotlin-shared-adapter-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.configurationDomain)
    implementation(platform(libs.http4k.bom))
    implementation(libs.http4k.config)
    implementation(libs.http4k.format.jackson.yaml)
    implementation(projects.resourceUtils)
    testImplementation(projects.testUtils)
    testImplementation(projects.kotlinFailurePolicy)
}
