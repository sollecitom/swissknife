package sollecitom.libs.swissknife.http4k.utils.lens

import org.http4k.core.Request
import org.http4k.lens.Lens
import org.http4k.lens.Meta
import org.http4k.lens.ParamMeta
import org.http4k.lens.Path

/** Creates a composite path lens that extracts a value of type [VALUE] from multiple path segments. */
inline fun <reified VALUE> Path.composite(name: String, noinline lensGet: (Request) -> VALUE): Lens<Request, VALUE> {

    val meta = Meta(true, "path", ParamMeta.ObjectParam, name, null, emptyMap())
    return Lens(meta, lensGet)
}