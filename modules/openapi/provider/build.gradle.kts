plugins {
    id("sollecitom.kotlin-shared-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.openapiParser)
    api(projects.coreDomain)

    implementation(projects.resourceUtils)
    implementation(projects.loggerCore)

    testImplementation(projects.testUtils)
}