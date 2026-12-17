plugins {
    id("sollecitom.kotlin-shared-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.openapiParser)
    api(projects.complianceCheckerDomain)

    implementation(projects.kotlinExtensions)
    implementation(projects.jsonUtils)
}