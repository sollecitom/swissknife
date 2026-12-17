plugins {
    id("sollecitom.kotlin-shared-adapter-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(platform(libs.opentelemetry.bom))
    api(projects.opentelemetryCore)
    api(libs.opentelemetry.exporter.otlp)

    testImplementation(projects.testUtils)
}