plugins {
    id("sollecitom.kotlin-shared-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(libs.org.json)

    implementation(platform(libs.jackson.bom))
    implementation(libs.jackson.core)

    testImplementation(projects.testUtils)
    testImplementation(projects.kotlinFailurePolicy)
}
