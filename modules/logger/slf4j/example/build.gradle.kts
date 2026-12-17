plugins {
    id("sollecitom.kotlin-shared-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    implementation(projects.loggerCore)

    runtimeOnly(projects.loggerSlf4jAdapter)
}