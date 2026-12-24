package at.stefl.kinora.shared

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/** The minute since 1970, now and whenever it changes. */
fun minuteTicks(): Flow<Long> = flow {
    while (true) {
        emit(nowMinute())
        delay(60_000 - System.currentTimeMillis() % 60_000)
    }
}
