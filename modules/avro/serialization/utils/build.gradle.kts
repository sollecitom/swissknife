plugins {
    id("sollecitom.kotlin-shared-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(libs.apache.avro.core)
    api(projects.serializationDomain)

    implementation(projects.resourceUtils)
    implementation(projects.kotlinFailurePolicy)

    testImplementation(projects.coreTestUtils)
    testImplementation(projects.avroSerializationTestUtils)
}