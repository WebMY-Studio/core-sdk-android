package us.webmy.core.util

import kotlin.coroutines.cancellation.CancellationException

fun <T> Result<T>.coerceToUnit(): Result<Unit> = map { }

inline fun <T, R> Result<List<T>>.mapList(crossinline mapper: (T) -> R) =
    map { list ->
        list.map { item -> mapper(item) }
    }

@Suppress("UNCHECKED_CAST")
inline fun <T, R> Result<T>.flatMap(transform: (T) -> Result<R>): Result<R> {
    return fold(
        onSuccess = { transform(it) },
        onFailure = { this as Result<R> }
    )
}

/**
 * [runCatching] for suspend code: rethrows [CancellationException], so a cancelled coroutine
 * stops instead of continuing with `Result.failure`.
 */
inline fun <T> suspendRunCatching(block: () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        Result.failure(e)
    }

fun <T> failure(message: String) = Result.failure<T>(Throwable(message))

fun <T> failure(error: us.webmy.core.SdkError) = Result.failure<T>(error)
