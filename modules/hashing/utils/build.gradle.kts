plugins {
    id("sollecitom.kotlin-shared-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    implementation(projects.kotlinExtensions)
    implementation(libs.commons.codec)

    testImplementation(projects.testUtils)
}