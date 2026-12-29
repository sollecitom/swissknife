package sollecitom.libs.swissknife.sql.postgres.access

import org.postgresql.core.Parser

/**
 * A statement in JDBC's form, each parameter a `?`, with the binding name each `?` takes: `NAME` for `:NAME`, `$1` for `$1`.
 * A literal `?`, such as `jsonb`'s operator, is written `??`, as the driver reads it.
 */
internal class JdbcStatement(val sql: String, val parameters: List<String>) {

    /** Whether a statement in [sql] returns the rows it changes (`… RETURNING`), as the driver's own parser reads it. */
    val returnsChangedRows: Boolean by lazy { Parser.parseJdbcSql(sql, true, true, true, false, false).any { it.command?.isReturningKeywordPresent == true } }

    /** The values of [bindings] in the order of [parameters], refusing a binding given twice, one missing, and one the statement doesn't name. */
    fun valuesOf(bindings: List<Pair<String, Any?>>): List<Pair<String, Any?>> {

        val repeated = bindings.groupingBy { it.first }.eachCount().filterValues { it > 1 }.keys
        require(repeated.isEmpty()) { "bound more than once: ${repeated.joinToString()}" }
        val values = bindings.toMap()
        val missing = parameters.filterNot(values::containsKey).distinct()
        require(missing.isEmpty()) { "the statement's parameters ${missing.joinToString()} aren't bound" }
        val unused = values.keys - parameters.toSet()
        require(unused.isEmpty()) { "bound but not in the statement: ${unused.joinToString()}" }
        return parameters.map { it to values[it] }
    }

    companion object {

        /**
         * [sql] with its parameters, named (`:NAME`) or positional (`$1`), refusing both in one statement. Quoted text, quoted identifiers, dollar quotes and comments, nested ones included, are read with the driver's own lexer and copied as they are.
         * `::` is a cast; inside a subscript that follows an expression, every colon is a slice (`arr[lo:hi]`, `arr[:x]`), so parameters there must be positional; `ARRAY[:a, :b]` keeps its parameters.
         */
        fun of(sql: String): JdbcStatement {

            val text = sql.toCharArray()
            val out = StringBuilder(text.size + 16)
            val parameters = mutableListOf<String>()
            val subscripts = ArrayDeque<Boolean>()
            var index = 0
            while (index < text.size) {
                val character = text[index]
                val tokenEnd = when (character) {
                    '\'' -> Parser.parseSingleQuotes(text, index, true)
                    '"' -> Parser.parseDoubleQuotes(text, index)
                    '-' -> Parser.parseLineComment(text, index)
                    '/' -> Parser.parseBlockComment(text, index)
                    '$' -> if (text.followsAnIdentifier(index) || text.getOrNull(index + 1)?.isDigit() == true) index else Parser.parseDollarQuotes(text, index)
                    else -> index
                }
                if (tokenEnd > index) {
                    out.appendRange(text, index, minOf(tokenEnd + 1, text.size))
                    index = tokenEnd + 1
                    continue
                }
                when {
                    character == '$' && !text.followsAnIdentifier(index) && text.getOrNull(index + 1)?.isDigit() == true -> {
                        val end = text.endOfDigits(index + 1)
                        parameters += String(text, index, end - index)
                        out.append('?')
                        index = end
                    }
                    character == ':' && text.getOrNull(index + 1) == ':' -> {
                        out.append("::")
                        index += 2
                    }
                    character == ':' && subscripts.lastOrNull() != true && text.getOrNull(index + 1)?.let(Parser::isIdentifierStartChar) == true -> {
                        val end = text.endOfIdentifier(index + 1)
                        parameters += String(text, index + 1, end - index - 1)
                        out.append('?')
                        index = end
                    }
                    character == '?' -> {
                        out.append("??")
                        index++
                    }
                    else -> {
                        if (character == '[') subscripts.addLast(text.opensASubscript(index))
                        if (character == ']') subscripts.removeLastOrNull()
                        out.append(character)
                        index++
                    }
                }
            }
            val positional = parameters.count { it.startsWith('$') }
            require(positional == 0 || positional == parameters.size) { "the statement mixes named (:NAME) and positional (\$1) parameters: use one kind" }
            return JdbcStatement(out.toString(), parameters)
        }

        private fun CharArray.followsAnIdentifier(index: Int) = index > 0 && Parser.isIdentifierContChar(this[index - 1])

        private fun CharArray.endOfDigits(from: Int): Int = (from..<size).firstOrNull { !this[it].isDigit() } ?: size

        private fun CharArray.endOfIdentifier(from: Int): Int = (from..<size).firstOrNull { !Parser.isIdentifierContChar(this[it]) } ?: size

        // A `[` after an expression (a name, a closing bracket or parenthesis) opens a subscript; `ARRAY[` and anything else opens a list.
        private fun CharArray.opensASubscript(index: Int): Boolean {

            var before = index - 1
            while (before >= 0 && this[before].isWhitespace()) before--
            if (before < 0) return false
            return when {
                this[before] == ')' || this[before] == ']' -> true
                Parser.isIdentifierContChar(this[before]) -> {
                    var start = before
                    while (start > 0 && Parser.isIdentifierContChar(this[start - 1])) start--
                    !String(this, start, before - start + 1).equals("ARRAY", ignoreCase = true)
                }
                else -> false
            }
        }
    }
}
