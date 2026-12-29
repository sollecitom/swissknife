package sollecitom.libs.swissknife.logger.core.implementation

import java.lang.reflect.Modifier
import kotlin.reflect.KClass

internal object LoggingNameResolver {

    internal fun name(loggable: Any): String = name(loggable::class)
    internal fun <TYPE : Any> name(forClass: KClass<TYPE>): String = name(forClass.java)
    private fun <TYPE : Any> name(forClass: Class<TYPE>): String = unwrapCompanionClass(declaringClass(forClass)).name

    // An anonymous object has only a synthetic name (`Outer$method$1`), so it logs under the class that declares it.
    private fun declaringClass(clazz: Class<*>): Class<*> = if (clazz.isAnonymousClass) clazz.enclosingClass?.let(::declaringClass) ?: clazz else clazz

    private fun unwrapCompanionClass(clazz: Class<*>): Class<*> {

        if (clazz.enclosingClass != null) {
            try {
                val field = clazz.enclosingClass.getDeclaredField(clazz.simpleName)
                if (Modifier.isStatic(field.modifiers) && field.type == clazz) {
                    // && field.get(null) === obj
                    // the above might be safer but problematic with initialization order
                    return clazz.enclosingClass
                }
            } catch (_: NoSuchFieldException) {
                // it isn't a companion object
            }
        }
        return clazz
    }
}
