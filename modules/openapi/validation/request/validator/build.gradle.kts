plugins {
    id("sollecitom.kotlin-shared-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.openapiParser)
    api(libs.openapi.request.validator) {
        exclude(group = "commons-codec", module = "commons-codec")
        // Only OpenAPI 3.x specs are supported: the Swagger 2 converter brings swagger-core 1.6 and Guava, and nothing else here needs them.
        exclude(group = "io.swagger.parser.v3", module = "swagger-parser-v2-converter")
    }

    implementation(projects.kotlinExtensions)
}