package sollecitom.libs.swissknife.sql.postgres.access

import sollecitom.libs.swissknife.kotlin.extensions.throwables.catchingFailures
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isFailure
import assertk.assertions.isInstanceOf
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import org.postgresql.core.Parser

// Each statement goes through the client's parser, then through the driver's, which reads `?` as a parameter: both must see the same parameters in the same places.
class JdbcStatementTests {

    @ParameterizedTest
    @MethodSource("statements")
    fun `parsing a statement as the driver then reads it`(case: Case) {

        val statement = JdbcStatement.of(case.sql)
        val native = Parser.parseJdbcSql(statement.sql, true, true, false, false, false).single()

        assertThat(statement.parameters).isEqualTo(case.parameters)
        assertThat(native.bindPositions.size).isEqualTo(case.parameters.size)
        assertThat(native.nativeSql).isEqualTo(case.nativeSql)
    }

    @Test
    fun `attempting to parse a statement mixing named and positional parameters`() {

        val attempt = catchingFailures { JdbcStatement.of("SELECT :a, \$1") }

        assertThat(attempt).isFailure().isInstanceOf<IllegalArgumentException>()
    }

    @Test
    fun `attempting to bind a name twice`() {

        val attempt = catchingFailures { JdbcStatement.of("SELECT :a").valuesOf(listOf("a" to 1, "a" to 2)) }

        assertThat(attempt).isFailure().isInstanceOf<IllegalArgumentException>()
    }

    @Test
    fun `attempting to leave a parameter unbound, or bind one the statement doesn't name`() {

        val unbound = catchingFailures { JdbcStatement.of("SELECT :a, :b").valuesOf(listOf("a" to 1)) }
        val unnamed = catchingFailures { JdbcStatement.of("SELECT :a").valuesOf(listOf("a" to 1, "b" to 2)) }

        assertThat(unbound).isFailure().isInstanceOf<IllegalArgumentException>()
        assertThat(unnamed).isFailure().isInstanceOf<IllegalArgumentException>()
    }

    @Test
    fun `binding a name the statement uses twice`() {

        val values = JdbcStatement.of("SELECT :a, :a").valuesOf(listOf("a" to 1))

        assertThat(values).containsExactly("a" to 1, "a" to 1)
    }

    data class Case(val sql: String, val parameters: List<String>, val nativeSql: String) {
        override fun toString() = sql
    }

    companion object {

        @JvmStatic
        fun statements() = listOf(
            Case("SELECT * FROM t WHERE a = :a AND b = :b", listOf("a", "b"), "SELECT * FROM t WHERE a = \$1 AND b = \$2"),
            Case("SELECT \$1, \$2", listOf("\$1", "\$2"), "SELECT \$1, \$2"),
            Case("SELECT ':a', \"x:y\", \$\$ :b \$\$, \$tag\$ :c \$tag\$ FROM t WHERE d = :d", listOf("d"), "SELECT ':a', \"x:y\", \$\$ :b \$\$, \$tag\$ :c \$tag\$ FROM t WHERE d = \$1"),
            Case("SELECT E'\\' :x', :y", listOf("y"), "SELECT E'\\' :x', \$1"),
            Case("SELECT a\$b\$c FROM t WHERE x = :x", listOf("x"), "SELECT a\$b\$c FROM t WHERE x = \$1"),
            Case("SELECT arr[lo:hi], arr[:x] FROM t WHERE y = \$1", listOf("\$1"), "SELECT arr[lo:hi], arr[:x] FROM t WHERE y = \$1"),
            Case("SELECT ARRAY[:a, :b]", listOf("a", "b"), "SELECT ARRAY[\$1, \$2]"),
            Case("SELECT x::int FROM t WHERE y = :y", listOf("y"), "SELECT x::int FROM t WHERE y = \$1"),
            Case("SELECT doc ? 'k' FROM t WHERE id = :id", listOf("id"), "SELECT doc ? 'k' FROM t WHERE id = \$1"),
            Case("/* outer /* :inner */ :still */ SELECT :p -- :comment\n", listOf("p"), "/* outer /* :inner */ :still */ SELECT \$1 -- :comment\n"),
        )
    }
}
