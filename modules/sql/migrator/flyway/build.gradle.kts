import org.gradle.api.artifacts.result.ResolvedComponentResult
import org.gradle.api.artifacts.result.ResolvedDependencyResult

plugins {
    id("sollecitom.kotlin-shared-database-adapter-conventions")
    id("sollecitom.maven-publish-conventions")
}

dependencies {
    api(projects.sqlMigratorDomain)
    api(libs.flyway.core)

    implementation(projects.loggerCore)

    testImplementation(projects.sqlPostgresMigratorFlyway)
    testImplementation(projects.sqlPostgresContainer)
    testImplementation(projects.testUtils)
}

/*
 * This module is the migrator for any database, so no one database's driver or modules may reach its compile or runtime classpath; each database's module brings its own.
 * The architecture check can't see this, since the Postgres modules carry the same role as this one.
 */
val databaseSpecificComponents = listOf("compileClasspath", "runtimeClasspath").map { classpath ->
    configurations.named(classpath).flatMap { it.incoming.resolutionResult.rootComponent }.map { root ->
        val reached = mutableSetOf<ResolvedComponentResult>()
        val toVisit = ArrayDeque(listOf(root))
        while (toVisit.isNotEmpty()) {
            toVisit.removeFirst().dependencies.filterIsInstance<ResolvedDependencyResult>().filterNot { it.isConstraint }.map { it.selected }.filter(reached::add).forEach(toVisit::add)
        }
        reached.map { it.id.displayName }.filter { it.startsWith("org.postgresql:") || it.startsWith("org.flywaydb:flyway-database-postgresql:") || ":sql-postgres-" in it }.map { "$it on the $classpath" }
    }
}

val verifyNoDatabaseSpecificDependencies = tasks.register("verifyNoDatabaseSpecificDependencies") {
    group = "verification"
    description = "Checks that no one database's driver or modules reach this module's compile or runtime classpath."
    val found = databaseSpecificComponents.reduce { first, second -> first.zip(second) { a, b -> a + b } }
    inputs.property("databaseSpecificComponents", found)
    doLast {
        check(found.get().isEmpty()) { "sql-migrator-flyway is the migrator for any database, so it can't depend on one database's driver or modules; move the dependency to that database's module: ${found.get().joinToString()}" }
    }
}

tasks.named("check") { dependsOn(verifyNoDatabaseSpecificDependencies) }
