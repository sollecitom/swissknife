plugins {
    id("sollecitom.kotlin-shared-domain-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.coreDomain)
    api(projects.hashingUtils)

    implementation(projects.kotlinExtensions)

    testImplementation(projects.testUtils)
    testImplementation(projects.kotlinFailurePolicy)
}