plugins {
    id("sollecitom.kotlin-shared-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.loggerCore)
    api(projects.loggerJsonFormatter)
    api(projects.configurationDomain)

    testImplementation(projects.testUtils)
    testImplementation(projects.jsonTestUtils)
    testRuntimeOnly(projects.loggerSlf4jAdapter)
    testImplementation(projects.kotlinFailurePolicy)
}