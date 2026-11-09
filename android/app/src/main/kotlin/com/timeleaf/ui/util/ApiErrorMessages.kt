package com.timeleaf.ui.util

import android.content.Context
import androidx.annotation.StringRes
import com.timeleaf.R
import com.timeleaf.data.network.ApiFailureException
import retrofit2.HttpException

@StringRes
internal fun apiErrorMessageResource(code: String): Int = when (code) {
    "UNAUTHORIZED" -> R.string.api_error_unauthorized
    "FORBIDDEN" -> R.string.api_error_forbidden
    "RESOURCE_NOT_FOUND" -> R.string.api_error_not_found
    "VALIDATION_ERROR" -> R.string.api_error_validation
    "CONFLICT" -> R.string.api_error_conflict
    "RATE_LIMITED" -> R.string.api_error_rate_limited
    else -> R.string.common_error_generic
}

internal fun httpStatusApiErrorCode(statusCode: Int): String? = when (statusCode) {
    400, 422 -> "VALIDATION_ERROR"
    401 -> "UNAUTHORIZED"
    403 -> "FORBIDDEN"
    404 -> "RESOURCE_NOT_FOUND"
    409 -> "CONFLICT"
    429 -> "RATE_LIMITED"
    else -> null
}

internal fun userFacingErrorResource(failure: Throwable): Int {
    val code = when (failure) {
        is ApiFailureException -> failure.errorCode
        is HttpException -> httpStatusApiErrorCode(failure.code())
        else -> null
    }
    return code?.let(::apiErrorMessageResource) ?: R.string.common_error_generic
}

fun Context.userFacingErrorMessage(failure: Throwable): String = getString(userFacingErrorResource(failure))