plugins {
    id("sollecitom.kotlin-shared-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(libs.org.json)
    api(projects.kotlinExtensions)
    api(projects.serializationDomain)
    api(projects.complianceCheckerDomain)

    implementation(platform(libs.jackson.bom))
    implementation(libs.jackson.core)
    implementation(libs.json.schema.parser) {
        exclude(group = "commons-collections", module = "commons-collections")
    }
    implementation(projects.resourceUtils)

    testImplementation(projects.testUtils)
    testImplementation(projects.complianceCheckerTestUtils)
}