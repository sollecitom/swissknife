plugins {
    id("sollecitom.kotlin-shared-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    implementation(libs.guava)

    testImplementation(projects.testUtils)
}