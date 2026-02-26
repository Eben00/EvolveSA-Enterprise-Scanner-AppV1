package com.evolvesa.scanner.auth

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import com.auth0.android.jwt.JWT
import com.evolvesa.scanner.data.remote.ScanApiService
import com.evolvesa.scanner.data.remote.TokenResponse
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import timber.log.Timber
import java.util.Date
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "auth_prefs")

/**
 * JWT Authentication Manager
 * 
 * Handles:
 * - Token storage and retrieval
 * - Token validation and expiration checking
 * - Automatic token refresh
 * - Secure storage using DataStore
 */
@Singleton
class AuthManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val apiService: ScanApiService
) {
    companion object {
        private val KEY_ACCESS_TOKEN = stringPreferencesKey("access_token")
        private val KEY_REFRESH_TOKEN = stringPreferencesKey("refresh_token")
        private val KEY_TOKEN_EXPIRY = longPreferencesKey("token_expiry")
        private val KEY_USER_ID = stringPreferencesKey("user_id")
        private val KEY_LAST_REFRESH = longPreferencesKey("last_refresh")

        private const val TOKEN_REFRESH_THRESHOLD_MS = 5 * 60 * 1000 // Refresh 5 min before expiry
        private const val MIN_REFRESH_INTERVAL_MS = 30 * 1000 // Min 30s between refresh attempts
    }

    val accessToken: Flow<String?> = context.dataStore.data.map { it[KEY_ACCESS_TOKEN] }
    val isLoggedIn: Flow<Boolean> = context.dataStore.data.map { !it[KEY_ACCESS_TOKEN].isNullOrBlank() }
    val userId: Flow<String?> = context.dataStore.data.map { it[KEY_USER_ID] }

    /**
     * Get current access token, refreshing if necessary
     */
    suspend fun getValidAccessToken(): String? {
        val currentToken = context.dataStore.data.first()[KEY_ACCESS_TOKEN]

        if (currentToken.isNullOrBlank()) {
            Timber.w("No access token available")
            return null
        }

        return if (shouldRefreshToken()) {
            refreshToken()?.accessToken ?: currentToken
        } else {
            currentToken
        }
    }

    /**
     * Check if token needs refresh
     */
    suspend fun shouldRefreshToken(): Boolean {
        val prefs = context.dataStore.data.first()
        val expiryTime = prefs[KEY_TOKEN_EXPIRY] ?: 0
        val lastRefresh = prefs[KEY_LAST_REFRESH] ?: 0
        val now = System.currentTimeMillis()

        // Don't refresh too frequently
        if (now - lastRefresh < MIN_REFRESH_INTERVAL_MS) {
            return false
        }

        // Refresh if expiring soon
        return (expiryTime - now) < TOKEN_REFRESH_THRESHOLD_MS
    }

    /**
     * Check if token is expired
     */
    suspend fun isTokenExpired(): Boolean {
        val prefs = context.dataStore.data.first()
        val expiryTime = prefs[KEY_TOKEN_EXPIRY] ?: 0
        return System.currentTimeMillis() >= expiryTime
    }

    /**
     * Refresh access token using refresh token
     */
    suspend fun refreshToken(): TokenResponse? {
        val prefs = context.dataStore.data.first()
        val refreshToken = prefs[KEY_REFRESH_TOKEN]

        if (refreshToken.isNullOrBlank()) {
            Timber.w("No refresh token available")
            clearAuthData()
            return null
        }

        return try {
            Timber.d("Attempting token refresh")
            val response = apiService.refreshToken(
                com.evolvesa.scanner.data.remote.RefreshTokenRequest(refreshToken)
            )

            if (response.isSuccessful && response.body() != null) {
                val tokenResponse = response.body()!!
                saveTokens(tokenResponse)
                Timber.i("Token refreshed successfully")
                tokenResponse
            } else {
                Timber.e("Token refresh failed: ${response.code()}")
                if (response.code() == 401) {
                    // Refresh token expired or invalid
                    clearAuthData()
                }
                null
            }
        } catch (e: Exception) {
            Timber.e(e, "Token refresh error")
            null
        }
    }

    /**
     * Save tokens after login or refresh
     */
    suspend fun saveTokens(tokenResponse: TokenResponse) {
        try {
            val jwt = JWT(tokenResponse.accessToken)
            val expiry = jwt.expiresAt?.time ?: (System.currentTimeMillis() + (tokenResponse.expiresIn * 1000))
            val userId = jwt.getClaim("sub").asString() 
                ?: jwt.getClaim("user_id").asString()
                ?: "unknown"

            context.dataStore.edit { prefs ->
                prefs[KEY_ACCESS_TOKEN] = tokenResponse.accessToken
                prefs[KEY_REFRESH_TOKEN] = tokenResponse.refreshToken
                prefs[KEY_TOKEN_EXPIRY] = expiry
                prefs[KEY_USER_ID] = userId
                prefs[KEY_LAST_REFRESH] = System.currentTimeMillis()
            }

            Timber.i("Tokens saved for user: $userId")
        } catch (e: Exception) {
            Timber.e(e, "Failed to parse and save tokens")
        }
    }

    /**
     * Save tokens from login
     */
    suspend fun login(accessToken: String, refreshToken: String, expiresIn: Int) {
        saveTokens(TokenResponse(accessToken, refreshToken, expiresIn, "Bearer"))
    }

    /**
     * Clear all auth data on logout
     */
    suspend fun logout() {
        clearAuthData()
        Timber.i("User logged out")
    }

    private suspend fun clearAuthData() {
        context.dataStore.edit { it.clear() }
    }

    /**
     * Get token info for debugging
     */
    suspend fun getTokenInfo(): TokenInfo {
        val prefs = context.dataStore.data.first()
        val token = prefs[KEY_ACCESS_TOKEN]
        val expiry = prefs[KEY_TOKEN_EXPIRY] ?: 0

        return TokenInfo(
            hasToken = !token.isNullOrBlank(),
            isExpired = System.currentTimeMillis() >= expiry,
            expiresIn = (expiry - System.currentTimeMillis()) / 1000,
            userId = prefs[KEY_USER_ID]
        )
    }

    data class TokenInfo(
        val hasToken: Boolean,
        val isExpired: Boolean,
        val expiresIn: Long, // seconds
        val userId: String?
    )
}
