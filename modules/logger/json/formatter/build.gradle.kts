plugins {
    id("sollecitom.kotlin-shared-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.loggerCore)
    implementation(projects.jsonUtils)
    implementation(projects.resourceUtils)
    implementation(projects.kotlinFailurePolicy)

    testImplementation(projects.testUtils)
    testImplementation(projects.jsonTestUtils)
}