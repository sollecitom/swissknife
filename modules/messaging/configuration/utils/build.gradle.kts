plugins {
    id("sollecitom.kotlin-shared-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(platform(libs.http4k.bom))
    api(libs.http4k.core)
    api(projects.messagingDomain)
}