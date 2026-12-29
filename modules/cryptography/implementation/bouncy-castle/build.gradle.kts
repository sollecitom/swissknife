plugins {
    id("sollecitom.kotlin-shared-adapter-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.cryptographyDomain)

    implementation(libs.bcprov)
    implementation(projects.hashingUtils)
    implementation(projects.kotlinExtensions)

    testImplementation(projects.cryptographyTestSpecification)
    testImplementation(projects.kotlinFailurePolicy)
}