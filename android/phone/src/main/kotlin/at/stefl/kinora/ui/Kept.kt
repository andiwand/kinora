package at.stefl.kinora.ui

import android.annotation.SuppressLint
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.ProduceStateScope
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import java.util.UUID
import kotlinx.coroutines.flow.Flow

/**
 * What a page has read, for as long as one can go back to it. A page that is covered by another is
 * taken apart. Without this it came back empty, too short for the place it was scrolled to, and so
 * at its top.
 */
class Kept : ViewModel() {
    class Value(val keys: List<Any?>, val value: Any?)

    val values = mutableMapOf<String, Value>()
}

@Composable
private fun <T> keep(initial: T, keys: List<Any?>, state: @Composable (T) -> State<T>): State<T> {
    val values = viewModel<Kept>().values
    val place = rememberSaveable { UUID.randomUUID().toString() }
    val first = remember {
        val before = values[place]?.takeIf { it.keys == keys }
        @Suppress("UNCHECKED_CAST") if (before == null) initial else before.value as T
    }
    val now = state(first)
    val latest = rememberUpdatedState(keys)
    DisposableEffect(now) { onDispose { values[place] = Kept.Value(latest.value, now.value) } }
    return now
}

/** Like [collectAsState], but a page one comes back to begins with what it showed before. */
@Composable
fun <T : R, R> Flow<T>.collectKept(initial: R): State<R> =
    keep(initial, emptyList()) { collectAsState(it) }

/** Like [produceState], but a page one comes back to begins with what it showed before. */
// Every caller assigns the value in [read].
@SuppressLint("ProduceStateDoesNotAssignValue")
@Composable
fun <T> produceKept(
    initial: T,
    vararg keys: Any?,
    read: suspend ProduceStateScope<T>.() -> Unit,
): State<T> = keep(initial, keys.toList()) { produceState(it, *keys, producer = read) }
