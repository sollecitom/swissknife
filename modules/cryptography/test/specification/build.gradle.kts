plugins {
    id("sollecitom.kotlin-test-support-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.cryptographyDomain)
    api(projects.testUtils)

    implementation(projects.kotlinExtensions)
}