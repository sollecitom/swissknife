plugins {
    id("sollecitom.kotlin-shared-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(libs.swagger.parser)

    implementation(projects.kotlinExtensions)

    testImplementation(projects.resourceUtils)
    testImplementation(projects.testUtils)
    testImplementation(projects.kotlinFailurePolicy)
}