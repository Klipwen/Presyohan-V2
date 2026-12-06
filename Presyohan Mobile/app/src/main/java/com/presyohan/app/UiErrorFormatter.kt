package com.presyohan.app

import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlinx.coroutines.TimeoutCancellationException

/**
 * Single source of truth for converting raw exceptions (Ktor/Supabase timeouts, URLs,
 * Postgres/Postgrest errors, network drops) into short, friendly messages suitable for Toasts.
 */
object UiErrorFormatter {

    fun toUserMessage(error: Throwable?, fallback: String = "Something went wrong. Try again."): String {
        if (error == null) return fallback

        val chainMessages = buildList {
            var cur: Throwable? = error
            var depth = 0
            while (cur != null && depth < 5) {
                cur.message?.let { add(it) }
                cur = cur.cause
                depth++
            }
        }
        val combined = chainMessages.joinToString(" | ").lowercase()

        // 1. Timeout checks (prevents Ktor/Supabase "Request timeout [url=https://...]" leaks)
        if (hasCause<SocketTimeoutException>(error) ||
            hasCause<TimeoutCancellationException>(error) ||
            combined.contains("request timeout") ||
            combined.contains("request_timeout") ||
            combined.contains("timed out") ||
            combined.contains("timeout")
        ) {
            return "Request timed out. Try again."
        }

        // 2. Offline / DNS / connection refused checks
        if (hasCause<UnknownHostException>(error) ||
            hasCause<ConnectException>(error) ||
            hasCause<NoRouteToHostException>(error) ||
            hasCause<IOException>(error) ||
            combined.contains("unable to resolve host") ||
            combined.contains("failed to connect") ||
            combined.contains("network is unreachable") ||
            combined.contains("no address associated") ||
            combined.contains("connection reset") ||
            combined.contains("broken pipe") ||
            combined.contains("offline")
        ) {
            return "No internet connection."
        }

        // 3. Auth / Session checks
        if (combined.contains("jwt") ||
            combined.contains("not authenticated") ||
            combined.contains("unauthorized") ||
            combined.contains("session expired")
        ) {
            return "Session expired. Log in again."
        }

        // 4. Role / Permission checks
        if (combined.contains("permission denied") ||
            combined.contains("row-level security") ||
            combined.contains("forbidden") ||
            combined.contains("only owners") ||
            combined.contains("not allowed")
        ) {
            return "Not allowed for your role."
        }

        // 5. Never leak URLs, SQL, JSON, exception class names, or overly long text
        return fallback
    }

    private inline fun <reified T : Throwable> hasCause(error: Throwable): Boolean {
        var cur: Throwable? = error
        var depth = 0
        while (cur != null && depth < 5) {
            if (cur is T) return true
            cur = cur.cause
            depth++
        }
        return false
    }
}
