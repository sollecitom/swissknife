package sollecitom.libs.swissknife.jwt.domain

object MLDSA {

    const val algorithmName = "ML-DSA"
    const val keyType = "AKP"

    sealed class Variant(val name: String) {
        data object ML_DSA_44 : Variant("ML-DSA-44")
        data object ML_DSA_65 : Variant("ML-DSA-65")
        data object ML_DSA_87 : Variant("ML-DSA-87")
    }

    val variants: Set<Variant> = setOf(Variant.ML_DSA_44, Variant.ML_DSA_65, Variant.ML_DSA_87)
}
