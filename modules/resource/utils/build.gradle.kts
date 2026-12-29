plugins {
    id("sollecitom.kotlin-shared-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    testImplementation(projects.testUtils)
    testImplementation(projects.kotlinFailurePolicy)
}