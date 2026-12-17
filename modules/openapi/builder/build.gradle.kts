plugins {
    id("sollecitom.kotlin-shared-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.openapiParser)

    implementation(projects.kotlinExtensions)

    testImplementation(projects.testUtils)
}