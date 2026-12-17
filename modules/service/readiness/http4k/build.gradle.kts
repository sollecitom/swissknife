plugins {
    id("sollecitom.kotlin-shared-http-adapter-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.webApiDomain)
    api(platform(libs.http4k.bom))
    api(projects.http4kServerUtils)
    api(projects.readinessDomain)
    api(libs.http4k.platform.k8s)
    api(projects.serviceDomain)

    testImplementation(projects.testUtils)
}
