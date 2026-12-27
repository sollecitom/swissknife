plugins {
    id("sollecitom.kotlin-shared-domain-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.kotlinExtensions)
    api(projects.loggerCore)
    implementation(libs.ulid.creator)
    implementation(libs.ksuid.creator)
    implementation(libs.guava)
    implementation(projects.loggerExtensions)

    testImplementation(projects.testUtils)
    testImplementation(projects.loggerTestUtils)
}
