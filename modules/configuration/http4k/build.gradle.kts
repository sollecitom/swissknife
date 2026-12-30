import org.gradle.api.artifacts.result.ResolvedComponentResult
import org.gradle.api.artifacts.result.ResolvedDependencyResult

plugins {
    id("sollecitom.kotlin-shared-adapter-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.configurationDomain)
    implementation(platform(libs.http4k.bom))
    implementation(libs.http4k.config)
    testImplementation(projects.testUtils)
    testImplementation(projects.kotlinFailurePolicy)
}

/*
 * Every starter builds its configuration with this module, so whatever it brings reaches every image.
 * YAML files are read by configuration-yaml, which only its users depend on, so no Jackson, YAML parser or kotlin-reflect (which Jackson's Kotlin module brings) may reach this module's runtime classpath.
 */
val jacksonOrYamlComponents = configurations.named("runtimeClasspath").flatMap { it.incoming.resolutionResult.rootComponent }.map { root ->
    val reached = mutableSetOf<ResolvedComponentResult>()
    val toVisit = ArrayDeque(listOf(root))
    while (toVisit.isNotEmpty()) {
        toVisit.removeFirst().dependencies.filterIsInstance<ResolvedDependencyResult>().filterNot { it.isConstraint }.map { it.selected }.filter(reached::add).forEach(toVisit::add)
    }
    reached.map { it.id.displayName }.filter { name -> name.startsWith("com.fasterxml.jackson") || name.startsWith("org.yaml:") || name.startsWith("org.snakeyaml:") || name.startsWith("org.jetbrains.kotlin:kotlin-reflect:") }.sorted()
}

val verifyNoJacksonOrYaml = tasks.register("verifyNoJacksonOrYaml") {
    group = "verification"
    description = "Checks that no Jackson, YAML parser or kotlin-reflect reaches this module's runtime classpath, and so every image."
    val found = jacksonOrYamlComponents
    inputs.property("jacksonOrYamlComponents", found)
    doLast {
        check(found.get().isEmpty()) { "configuration-http4k reaches every image, so it can't bring Jackson, a YAML parser or kotlin-reflect; read YAML files through configuration-yaml instead: ${found.get().joinToString()}" }
    }
}

tasks.named("check") { dependsOn(verifyNoJacksonOrYaml) }
