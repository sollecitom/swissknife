plugins {
    id("sollecitom.kotlin-shared-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.openapiParser)
    api(libs.swagger.request.validator) {
        exclude(group = "commons-codec", module = "commons-codec")
    }

    implementation(projects.kotlinExtensions)
}