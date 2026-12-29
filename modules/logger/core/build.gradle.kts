plugins {
    id("sollecitom.kotlin-shared-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(libs.slf4j.api)
    api(platform(libs.kotlinx.coroutines.bom))
    api(libs.kotlinx.coroutines.slf4j)

    implementation(libs.org.json)
    implementation(projects.jsonParsing)
    implementation(projects.kotlinFailurePolicy)

    testImplementation(projects.testUtils)

    testRuntimeOnly(projects.loggerSlf4jAdapter)
}