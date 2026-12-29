plugins {
    id("sollecitom.kotlin-shared-domain-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    implementation(projects.kotlinExtensions)

    testImplementation(projects.testUtils)
    testImplementation(projects.kotlinFailurePolicy)
}