package io.github.mirageyep.personalagent.feature.chat

import androidx.annotation.StringRes
import io.github.mirageyep.personalagent.R

enum class ErrorAction { CONTINUE, RETRY, SWITCH_MODEL, EDIT_PROVIDER, ALLOW_LAN, TOOL_SETTINGS }

/** Friendly text for a stored `LlmError.code`. */
@StringRes
fun errorTextRes(code: String?): Int = when (code) {
    "unauthorized" -> R.string.chat_error_unauthorized
    "missing_key" -> R.string.chat_error_missing_key
    "no_model" -> R.string.chat_error_no_model
    "not_found" -> R.string.chat_error_not_found
    "invalid_request" -> R.string.chat_error_invalid_request
    "context_too_long" -> R.string.chat_error_context
    "request_too_large" -> R.string.chat_error_too_large
    "rate_limited" -> R.string.chat_error_rate_limited
    "insufficient_quota" -> R.string.chat_error_quota
    "overloaded" -> R.string.chat_error_overloaded
    "server_error" -> R.string.chat_error_server
    "lan_blocked" -> R.string.chat_error_lan
    "network" -> R.string.chat_error_network
    "connection_lost" -> R.string.chat_error_connection_lost
    "timeout" -> R.string.chat_error_timeout
    "tls" -> R.string.chat_error_tls
    "blocked_url" -> R.string.chat_error_blocked_url
    "content_filtered" -> R.string.chat_error_filtered
    "parse" -> R.string.chat_error_parse
    "web_search_unavailable" -> R.string.error_web_search_disabled
    else -> R.string.chat_error_unknown
}

/** What can fix the problem, most useful first. With [canContinue], going on comes before starting over. */
fun errorActions(code: String?, hasProvider: Boolean, canContinue: Boolean): List<ErrorAction> = when (code) {
    "unauthorized", "missing_key", "not_found", "tls", "blocked_url" ->
        listOf(ErrorAction.EDIT_PROVIDER, ErrorAction.RETRY, ErrorAction.SWITCH_MODEL)

    "no_model", "context_too_long", "insufficient_quota" -> listOf(ErrorAction.SWITCH_MODEL, ErrorAction.RETRY)

    "lan_blocked" -> listOf(ErrorAction.ALLOW_LAN, ErrorAction.SWITCH_MODEL)

    "web_search_unavailable" -> listOf(ErrorAction.TOOL_SETTINGS, ErrorAction.RETRY)

    else -> listOf(ErrorAction.RETRY, ErrorAction.SWITCH_MODEL)
}.filter { it != ErrorAction.EDIT_PROVIDER || hasProvider }
    .flatMap { if (it == ErrorAction.RETRY && canContinue) listOf(ErrorAction.CONTINUE, it) else listOf(it) }

@StringRes
fun ErrorAction.labelRes(): Int = when (this) {
    ErrorAction.CONTINUE -> R.string.chat_continue
    ErrorAction.RETRY -> R.string.chat_retry
    ErrorAction.SWITCH_MODEL -> R.string.switcher_title
    ErrorAction.EDIT_PROVIDER -> R.string.editor_title_edit
    ErrorAction.ALLOW_LAN -> R.string.chat_allow_lan
    ErrorAction.TOOL_SETTINGS -> R.string.tools_action_settings
}
