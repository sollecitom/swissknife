plugins {
    id("sollecitom.kotlin-shared-adapter-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(libs.jose4j)
    api(projects.jwtDomain)
    api(projects.kotlinExtensions)
}