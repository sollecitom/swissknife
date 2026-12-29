plugins {
    id("sollecitom.kotlin-test-support-conventions")
}

dependencies {
    testImplementation(projects.sqlPostgresAccess)
    testImplementation(projects.sqlPostgresContainer)
    testImplementation(projects.testUtils)
}

// These measure memory and backpressure under a small heap, so they run on their own, never in every build; the build still compiles them.
tasks.test { enabled = false }
tasks.check { dependsOn(tasks.testClasses) }

tasks.register<Test>("performanceTest") {
    description = "Streams through a small heap, and checks backpressure, against a Postgres container."
    group = "verification"
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    maxHeapSize = "256m"
    useJUnitPlatform()
}
