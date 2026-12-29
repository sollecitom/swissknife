package sollecitom.libs.swissknife.kotlin.extensions.flows

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.lastOrNull

suspend inline fun <reified ELEMENT> Flow<*>.firstOrNull(): ELEMENT? = filterIsInstance<ELEMENT>().firstOrNull()
suspend inline fun <reified ELEMENT> Flow<*>.first(): ELEMENT = filterIsInstance<ELEMENT>().first()

suspend inline fun <reified ELEMENT> Flow<*>.lastOrNull(): ELEMENT? = filterIsInstance<ELEMENT>().lastOrNull()
suspend inline fun <reified ELEMENT> Flow<*>.last(): ELEMENT = filterIsInstance<ELEMENT>().last()