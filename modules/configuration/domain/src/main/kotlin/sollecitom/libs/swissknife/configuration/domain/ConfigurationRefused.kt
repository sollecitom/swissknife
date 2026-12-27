package sollecitom.libs.swissknife.configuration.domain

/** Configuration refused for every one of its [problems], named at once; its message lists them. */
class ConfigurationRefused(val problems: List<ConfigurationProblem>) : IllegalArgumentException(problems.joinToString(separator = "; ")) {

    companion object
}
