plugins {
    id("sollecitom.kotlin-shared-domain-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.configurationDomain)

    testImplementation(projects.testUtils)
    testImplementation(projects.kotlinFailurePolicy)
}
