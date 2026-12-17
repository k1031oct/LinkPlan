package com.example.data

import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

enum class OperationType(val value: String) {
    CREATE("create"),
    UPDATE("update"),
    DELETE("delete"),
    LIST("list"),
    GET("get"),
    WRITE("write"),
}

fun handleFirestoreError(
    exception: Throwable,
    operationType: OperationType,
    path: String?
): String {
    val causes = generateSequence(exception) { it.cause }
    val rootError = causes.firstOrNull { it is FirebaseFirestoreException }
        ?: causes.firstOrNull { it !is CancellationException }
        ?: exception

    val isAuthenticated = FirebaseAuth.getInstance().currentUser != null
    val sanitizedPath = sanitizeFirestorePath(path)
    val errorCode = (rootError as? FirebaseFirestoreException)?.code?.name ?: rootError::class.java.simpleName

    val errorInfoJson = JSONObject().apply {
        put("errorCode", errorCode)
        put("operationType", operationType.value)
        put("path", sanitizedPath)
        put("authenticated", isAuthenticated)
    }

    val jsonString = errorInfoJson.toString()
    Log.e("FirestoreError", "Firestore operation failed: $jsonString")
    return jsonString
}

private fun sanitizeFirestorePath(rawPath: String?): String {
    if (rawPath.isNullOrBlank()) return ""
    val segments = rawPath.split("/")
    return if (segments.size >= 2 && segments[0] == "users") {
        (listOf("users", "[redacted]") + segments.drop(2)).joinToString("/")
    } else {
        rawPath
    }
}

