package com.timeleaf.data.repository

import com.timeleaf.data.network.CalendarMemberDto
import com.timeleaf.data.network.PendingInviteDto
import com.timeleaf.data.network.TimeLeafApi
import retrofit2.HttpException
import javax.inject.Inject
import javax.inject.Singleton

sealed class InvitesListResult {
    data class Success(val invites: List<PendingInviteDto>) : InvitesListResult()
    data class Failure(val code: String, val message: String) : InvitesListResult()
}

sealed class InviteSendResult {
    data class Success(val member: CalendarMemberDto) : InviteSendResult()
    /** Email failed local regex validation; no network call was made. */
    object InvalidEmail : InviteSendResult()
    data class Failure(val code: String, val message: String) : InviteSendResult()
}

sealed class InviteRespondResult {
    object Success : InviteRespondResult()
    data class Failure(val code: String, val message: String) : InviteRespondResult()
}

/**
 * Network-backed repository for pending calendar invites.
 *
 * Invites are membership-state operations that must round-trip to the server,
 * so this repository does no local caching — the UI re-fetches after every
 * mutation. Email is validated client-side before hitting the network to give
 * fast feedback in the invite dialog (server still enforces format).
 */
@Singleton
class InvitesRepository @Inject constructor(
    private val api: TimeLeafApi,
) {
    /** RFC-5322-lite check matching what the backend's zod `.email()` accepts. */
    private val emailRegex =
        Regex("^[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}$")

    fun isValidEmail(email: String): Boolean = emailRegex.matches(email.trim())

    suspend fun listPending(): InvitesListResult {
        return try {
            val response = api.getPendingInvites()
            val items = response.data?.items
            when {
                items != null -> InvitesListResult.Success(items)
                else -> InvitesListResult.Failure(response.error.code(), response.error.messageOrDefault())
            }
        } catch (e: HttpException) {
            val err = e.toApiError()
            InvitesListResult.Failure(err.code, err.message)
        } catch (t: Throwable) {
            InvitesListResult.Failure("NETWORK_ERROR", t.message ?: "Network error")
        }
    }

    suspend fun sendInvite(calendarId: String, email: String): InviteSendResult {
        val trimmed = email.trim()
        if (!isValidEmail(trimmed)) return InviteSendResult.InvalidEmail
        return try {
            val response = api.inviteUser(calendarId, mapOf("email" to trimmed))
            response.data?.let { InviteSendResult.Success(it) }
                ?: InviteSendResult.Failure(response.error.code(), response.error.messageOrDefault())
        } catch (e: HttpException) {
            val err = e.toApiError()
            InviteSendResult.Failure(err.code, err.message)
        } catch (t: Throwable) {
            InviteSendResult.Failure("NETWORK_ERROR", t.message ?: "Network error")
        }
    }

    suspend fun respond(calendarId: String, inviteId: String, accept: Boolean): InviteRespondResult {
        val action = if (accept) "accept" else "decline"
        return try {
            val response = api.respondToInvite(calendarId, inviteId, mapOf("action" to action))
            if (response.data != null || response.error == null) InviteRespondResult.Success
            else InviteRespondResult.Failure(response.error.code(), response.error.messageOrDefault())
        } catch (e: HttpException) {
            val err = e.toApiError()
            InviteRespondResult.Failure(err.code, err.message)
        } catch (t: Throwable) {
            InviteRespondResult.Failure("NETWORK_ERROR", t.message ?: "Network error")
        }
    }
}
