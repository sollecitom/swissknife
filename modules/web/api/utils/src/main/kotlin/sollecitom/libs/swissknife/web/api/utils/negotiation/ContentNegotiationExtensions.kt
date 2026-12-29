package sollecitom.libs.swissknife.web.api.utils.negotiation

import org.http4k.format.AutoContentNegotiator
import org.http4k.format.auto
import org.http4k.lens.BiDiBodyLens
import org.http4k.lens.ContentNegotiation

/** Creates automatic content negotiation from a list of body lenses (convenience overload accepting a [List] instead of varargs). */
fun <BODY> ContentNegotiation.Companion.auto(lenses: List<BiDiBodyLens<BODY>>): AutoContentNegotiator<BODY> {

    require(lenses.isNotEmpty()) { "At least one body lens is required for content negotiation" }
    return auto(lenses.first(), *lenses.drop(1).toTypedArray())
}