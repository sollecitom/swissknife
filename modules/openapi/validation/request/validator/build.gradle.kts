plugins {
    id("sollecitom.kotlin-shared-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.openapiParser)
    api(libs.openapi.request.validator) {
        exclude(group = "commons-codec", module = "commons-codec")
    }

    implementation(projects.kotlinExtensions)

    constraints {
        // The validator's Swagger 2 converter reaches swagger-core 1.6, which asks for an older Guava than the catalog's; nothing else here uses Guava.
        api(libs.guava)
    }
}