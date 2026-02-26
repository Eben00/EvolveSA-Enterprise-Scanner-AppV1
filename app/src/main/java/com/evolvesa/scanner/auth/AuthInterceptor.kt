package com.evolvesa.scanner.auth

import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.Response
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * OkHttp Interceptor for JWT Authentication
 * 
 * Automatically:
 * - Adds Authorization header to requests
 * - Refreshes token if expired
 * - Retries request with new token
 * - Clears auth on 401 errors
 */
@Singleton
class AuthInterceptor @Inject constructor(
    private val authManager: AuthManager
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val originalRequest = chain.request()

        // Skip if no auth needed
        if (originalRequest.header("Authorization") == null && 
            !originalRequest.url.encodedPath.contains("/auth/")) {

            val token = runBlocking { authManager.getValidAccessToken() }

            if (!token.isNullOrBlank()) {
                val authenticatedRequest = originalRequest.newBuilder()
                    .header("Authorization", "Bearer $token")
                    .build()

                val response = chain.proceed(authenticatedRequest)

                // Handle 401 - token might be rejected by server
                if (response.code == 401) {
                    response.close()
                    Timber.w("Received 401, attempting token refresh")

                    // Try to refresh and retry once
                    val newToken = runBlocking { 
                        authManager.refreshToken()?.accessToken 
                    }

                    if (!newToken.isNullOrBlank()) {
                        val retryRequest = originalRequest.newBuilder()
                            .header("Authorization", "Bearer $newToken")
                            .build()
                        return chain.proceed(retryRequest)
                    } else {
                        // Refresh failed, clear auth
                        runBlocking { authManager.logout() }
                    }
                }

                return response
            }
        }

        return chain.proceed(originalRequest)
    }
}

/**
 * Network error handling interceptor
 */
class ErrorHandlingInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()

        try {
            val response = chain.proceed(request)

            if (!response.isSuccessful) {
                Timber.w("HTTP ${response.code} for ${request.url}")

                // Log error body for debugging
                response.peekBody(1024)?.let { body ->
                    Timber.w("Error response: ${body.string()}")
                }
            }

            return response
        } catch (e: java.net.SocketTimeoutException) {
            Timber.e(e, "Request timeout")
            throw NetworkException("Request timed out. Please try again.", e)
        } catch (e: java.net.UnknownHostException) {
            Timber.e(e, "No internet connection")
            throw NetworkException("No internet connection. Please check your network.", e)
        } catch (e: Exception) {
            Timber.e(e, "Network error")
            throw NetworkException("Network error: ${e.message}", e)
        }
    }
}

class NetworkException(message: String, cause: Throwable? = null) : Exception(message, cause)
