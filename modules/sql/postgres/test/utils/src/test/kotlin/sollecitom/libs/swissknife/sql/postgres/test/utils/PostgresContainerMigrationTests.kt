package sollecitom.libs.swissknife.sql.postgres.test.utils

import assertk.assertThat
import assertk.assertions.isSuccess
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.sql.postgres.container.newPostgresContainer
import sollecitom.libs.swissknife.test.utils.execution.utils.test

@TestInstance(PER_CLASS)
class PostgresContainerMigrationTests {

    private val postgres = newPostgresContainer()

    @Test
    fun `starting a container and applying a migration that outlasts the response timeout`() = test {

        val attempt = runCatching { postgres.startAndApplyMigrations(locations = setOf("classpath:database/slow-migrations")) }

        assertThat(attempt).isSuccess()
    }

    @AfterAll
    fun stopPostgres() = postgres.stop()
}
