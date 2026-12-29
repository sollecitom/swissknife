plugins {
    id("sollecitom.kotlin-test-support-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.testUtils)
    api(libs.test.containers.junit.jupiter)
    implementation(libs.org.json)
    implementation(projects.configurationDomain)
    implementation(projects.jsonUtils)
    implementation(projects.kotlinExtensions)
    runtimeOnly(projects.loggerSlf4jAdapter)
    testImplementation(projects.kotlinFailurePolicy)
}
