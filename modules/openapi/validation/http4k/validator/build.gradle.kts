plugins {
    id("sollecitom.kotlin-shared-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.openapiValidationRequestValidator)
    api(projects.http4kUtils)

    implementation(projects.kotlinExtensions)
    implementation(projects.loggerCore)

    testImplementation(projects.openapiValidationRequestValidatorTestUtils)
    testImplementation(projects.openapiBuilder)
    testImplementation(projects.kotlinExtensions)
    testImplementation(projects.resourceUtils)
    testImplementation(projects.testUtils)
    testImplementation(projects.loggingStandardSlf4jConfiguration)
    testImplementation(projects.kotlinFailurePolicy)
}