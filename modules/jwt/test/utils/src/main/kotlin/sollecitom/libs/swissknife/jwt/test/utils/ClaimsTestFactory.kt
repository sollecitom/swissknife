package sollecitom.libs.swissknife.jwt.test.utils

import org.jose4j.jwt.JwtClaims
import org.json.JSONObject
import sollecitom.libs.swissknife.json.parsing.parse

fun jwtClaimsJson(configure: (JwtClaims) -> Unit): JSONObject = JSONObject.parse(jwtClaims(configure).toJson())

private fun jwtClaims(configure: (JwtClaims) -> Unit): JwtClaims = JwtClaims().also(configure)