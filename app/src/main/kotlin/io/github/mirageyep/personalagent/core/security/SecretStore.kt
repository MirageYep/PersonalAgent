package io.github.mirageyep.personalagent.core.security

import kotlinx.coroutines.flow.Flow

/**
 * Encrypted storage for API keys and secret header values. Values never go to Room, exports or logs.
 */
interface SecretStore {
    suspend fun put(name: String, value: String)

    suspend fun get(name: String): SecretValue

    suspend fun remove(name: String)

    /** Names of stored secrets (not their values). */
    fun observeNames(): Flow<Set<String>>
}

sealed interface SecretValue {
    data class Present(val value: String) : SecretValue {
        override fun toString() = "Present(***)"
    }

    data object Missing : SecretValue

    /** Stored but cannot be decrypted (for example after Keystore invalidation): ask the user to re-enter it. */
    data object Unavailable : SecretValue
}

/** Secret naming scheme (PLAN §3.3). */
object SecretNames {
    fun providerKey(providerId: String) = "provider_key:$providerId"

    fun header(providerId: String, headerName: String) = "header:$providerId:$headerName"

    fun providerPrefix(providerId: String) = listOf("provider_key:$providerId", "header:$providerId:")
}
