plugins {
    id("sollecitom.kotlin-test-support-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(platform(libs.opentelemetry.bom))
    api(libs.testcontainers.grafana.otel.lgtm)
}