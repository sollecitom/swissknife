package sollecitom.libs.swissknife.web.api.domain.failure

/** Whether a failed request changed anything, so a caller knows whether retrying could apply it twice. */
enum class Effect {

    /** The request applied, though its answer is a failure. */
    Applied,

    /** Nothing changed: retrying can't apply the request twice. */
    NotApplied,

    /** The request may have applied: retrying without an idempotency key can apply it twice. */
    MayHaveApplied
}
