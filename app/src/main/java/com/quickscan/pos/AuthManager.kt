package com.quickscan.pos

import android.content.Context
import com.google.firebase.auth.FirebaseAuth

class AuthManager(context: Context) {
    private val prefs = context.getSharedPreferences("scanpay_auth_prefs", Context.MODE_PRIVATE)
    private val firebaseAuth: FirebaseAuth? = try { FirebaseAuth.getInstance() } catch (_: Exception) { null }

    fun isLoggedIn(): Boolean =
        firebaseAuth?.currentUser != null || prefs.getBoolean("guest_logged_in", false)

    fun isCloudUser(): Boolean = firebaseAuth?.currentUser != null

    fun currentUid(): String? = firebaseAuth?.currentUser?.uid

    fun currentEmail(): String =
        firebaseAuth?.currentUser?.email ?: prefs.getString("current_email", "Offline Mode") ?: "Offline Mode"

    fun hasAccount(): Boolean = firebaseAuth?.currentUser != null || prefs.getBoolean("had_account", false)

    fun register(email: String, password: String, onResult: (Boolean, String) -> Unit) {
        val cleanEmail = email.trim().lowercase()
        if (!android.util.Patterns.EMAIL_ADDRESS.matcher(cleanEmail).matches()) {
            onResult(false, "Enter a valid email address")
            return
        }
        if (password.length < 6) {
            onResult(false, "Password must be at least 6 characters")
            return
        }
        val auth = firebaseAuth ?: run {
            onResult(false, "Firebase not initialized")
            return
        }
        auth.createUserWithEmailAndPassword(cleanEmail, password)
            .addOnSuccessListener {
                prefs.edit()
                    .putBoolean("guest_logged_in", false)
                    .putBoolean("had_account", true)
                    .putString("current_email", cleanEmail)
                    .apply()
                onResult(true, "Account created & cloud sync enabled!")
            }
            .addOnFailureListener { e ->
                onResult(false, e.localizedMessage ?: "Registration failed")
            }
    }

    fun login(email: String, password: String, onResult: (Boolean, String) -> Unit) {
        val cleanEmail = email.trim().lowercase()
        if (!android.util.Patterns.EMAIL_ADDRESS.matcher(cleanEmail).matches()) {
            onResult(false, "Enter a valid email address")
            return
        }
        if (password.length < 6) {
            onResult(false, "Password must be at least 6 characters")
            return
        }
        val auth = firebaseAuth ?: run {
            onResult(false, "Firebase not initialized")
            return
        }
        auth.signInWithEmailAndPassword(cleanEmail, password)
            .addOnSuccessListener {
                prefs.edit()
                    .putBoolean("guest_logged_in", false)
                    .putBoolean("had_account", true)
                    .putString("current_email", cleanEmail)
                    .apply()
                onResult(true, "Logged in! Syncing cloud data...")
            }
            .addOnFailureListener { e ->
                onResult(false, e.localizedMessage ?: "Login failed")
            }
    }

    fun continueAsGuest() {
        prefs.edit()
            .putString("current_email", "Offline Mode")
            .putBoolean("guest_logged_in", true)
            .apply()
    }

    fun logout() {
        try { firebaseAuth?.signOut() } catch (_: Exception) {}
        prefs.edit()
            .putBoolean("guest_logged_in", false)
            .apply()
    }
}
