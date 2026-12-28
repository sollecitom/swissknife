plugins {
    id("sollecitom.kotlin-shared-adapter-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.jwtDomain)
    api(projects.jwtJose4jUtils)
    implementation(projects.jsonUtils)
}