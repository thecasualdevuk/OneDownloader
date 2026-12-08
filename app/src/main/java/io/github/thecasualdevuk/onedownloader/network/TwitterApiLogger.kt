package io.github.thecasualdevuk.onedownloader.network

import android.util.Log

/**
 * Simple logger wrapper for Twitter API debugging.
 * Uses Log.d, Log.w, Log.e internally.
 * In tests, use setMockLogger to intercept log calls.
 */
object TwitterApiLogger {
    private var mockHandler: ((tag: String, message: String) -> Unit)? = null
    
    fun setMockHandler(handler: ((tag: String, message: String) -> Unit)?) {
        mockHandler = handler
    }
    
    fun d(message: String) {
        mockHandler?.invoke(TAG, message) ?: Log.d(TAG, message)
    }
    
    fun w(message: String) {
        mockHandler?.invoke(TAG, message) ?: Log.w(TAG, message)
    }
    
    fun e(message: String) {
        mockHandler?.invoke(TAG, message) ?: Log.e(TAG, message)
    }
    
    fun e(message: String, throwable: Throwable?) {
        if (throwable != null) {
            mockHandler?.invoke(TAG, "$message: ${throwable.message}") ?: Log.e(TAG, message, throwable)
        } else {
            e(message)
        }
    }
    
    private const val TAG = "TwitterApi"
}