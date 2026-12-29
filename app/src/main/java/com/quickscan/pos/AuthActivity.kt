package com.quickscan.pos

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.quickscan.pos.databinding.ActivityAuthBinding

class AuthActivity : AppCompatActivity() {

    private lateinit var b: ActivityAuthBinding
    private lateinit var auth: AuthManager
    private var isRegisterMode = false

    private val googleSignInLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val task = GoogleSignIn.getSignedInAccountFromIntent(result.data)
            try {
                val account = task.getResult(ApiException::class.java)
                val idToken = account.idToken
                if (idToken.isNullOrBlank()) {
                    setGoogleLoading(false)
                    Toast.makeText(this, "Google sign-in failed (missing token)", Toast.LENGTH_SHORT).show()
                    return@registerForActivityResult
                }
                val credential = GoogleAuthProvider.getCredential(idToken, null)
                FirebaseAuth.getInstance().signInWithCredential(credential)
                    .addOnSuccessListener {
                        setGoogleLoading(false)
                        Toast.makeText(this, "Signed in with Google!", Toast.LENGTH_SHORT).show()
                        openMain()
                    }
                    .addOnFailureListener { e ->
                        setGoogleLoading(false)
                        Toast.makeText(this, e.localizedMessage ?: "Firebase Google auth failed", Toast.LENGTH_SHORT).show()
                    }
            } catch (e: ApiException) {
                setGoogleLoading(false)
                Toast.makeText(
                    this,
                    "Google Sign-In error (${e.statusCode}): Enable Google + SHA-1 in Firebase",
                    Toast.LENGTH_LONG
                ).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        auth = AuthManager(this)

        if (auth.isLoggedIn()) {
            openMain()
            return
        }

        b = ActivityAuthBinding.inflate(layoutInflater)
        setContentView(b.root)

        isRegisterMode = !auth.hasAccount()
        updateModeUi()

        b.btnAuthSwitch.setOnClickListener {
            isRegisterMode = !isRegisterMode
            updateModeUi()
        }

        b.btnAuthSubmit.setOnClickListener {
            val email = b.etAuthEmail.text.toString().trim()
            val password = b.etAuthPassword.text.toString()
            b.btnAuthSubmit.isEnabled = false
            b.btnAuthSubmit.text = "Please wait..."

            val callback: (Boolean, String) -> Unit = { ok, msg ->
                runOnUiThread {
                    b.btnAuthSubmit.isEnabled = true
                    updateModeUi()
                    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                    if (ok) openMain()
                }
            }

            if (isRegisterMode) {
                auth.register(email, password, callback)
            } else {
                auth.login(email, password, callback)
            }
        }

        b.btnGoogleSignIn.setOnClickListener {
            try {
                val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                    .requestIdToken(getString(R.string.default_web_client_id))
                    .requestEmail()
                    .build()
                val client = GoogleSignIn.getClient(this, gso)
                setGoogleLoading(true)
                googleSignInLauncher.launch(client.signInIntent)
            } catch (e: Exception) {
                setGoogleLoading(false)
                Toast.makeText(this, e.localizedMessage ?: "Google Sign-In unavailable", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun setGoogleLoading(loading: Boolean) {
        b.btnGoogleSignIn.isEnabled = !loading
        b.btnGoogleSignIn.text = if (loading) "Signing in..." else "Continue with Google"
    }

    private fun updateModeUi() {
        if (isRegisterMode) {
            b.tvAuthTitle.text = "Create Shop Account"
            b.tvAuthSub.text = "Protect your shop billing, QR & sales history"
            b.btnAuthSubmit.text = "Create Account"
            b.btnAuthSwitch.text = "Already have an account? Login"
        } else {
            b.tvAuthTitle.text = "Shop Owner Login"
            b.tvAuthSub.text = "Sign in to access your shop billing & data"
            b.btnAuthSubmit.text = "Login"
            b.btnAuthSwitch.text = "New here? Create Account"
        }
    }

    private fun openMain() {
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }
}
