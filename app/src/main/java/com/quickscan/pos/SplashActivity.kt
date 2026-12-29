package com.quickscan.pos

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import androidx.appcompat.app.AppCompatActivity

class SplashActivity : AppCompatActivity() {

    private var scanBeamAnim: ObjectAnimator? = null
    private var glowAnimX: ObjectAnimator? = null
    private var glowAnimY: ObjectAnimator? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_splash)

        val glow = findViewById<View>(R.id.viewGlowRing)
        val logo = findViewById<View>(R.id.ivSplashLogo)
        val beam = findViewById<View>(R.id.viewScanBeam)
        val title = findViewById<View>(R.id.tvSplashTitle)
        val tagline = findViewById<View>(R.id.tvSplashTagline)
        val progress = findViewById<View>(R.id.viewProgressFill)

        // Initial states
        logo.alpha = 0f
        logo.scaleX = 0.55f
        logo.scaleY = 0.55f
        title.alpha = 0f
        title.translationY = 34f
        tagline.alpha = 0f
        tagline.translationY = 20f
        progress.pivotX = 0f
        progress.scaleX = 0f

        // 1. Logo pop-in with bounce
        logo.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(550)
            .setInterpolator(OvershootInterpolator(1.6f))
            .start()

        // 2. Pulsing glow ring
        glow.animate()
            .alpha(1f)
            .setStartDelay(180)
            .setDuration(400)
            .start()
        glowAnimX = ObjectAnimator.ofFloat(glow, View.SCALE_X, 0.88f, 1.16f).apply {
            duration = 850
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
            start()
        }
        glowAnimY = ObjectAnimator.ofFloat(glow, View.SCALE_Y, 0.88f, 1.16f).apply {
            duration = 850
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
            start()
        }

        // 3. Laser scan beam sweeping across the barcode logo
        beam.animate().alpha(0.95f).setStartDelay(320).setDuration(200).start()
        val sweepDp = 28f * resources.displayMetrics.density
        scanBeamAnim = ObjectAnimator.ofFloat(beam, View.TRANSLATION_Y, -sweepDp, sweepDp).apply {
            startDelay = 300
            duration = 560
            repeatMode = ValueAnimator.REVERSE
            repeatCount = 2
            interpolator = AccelerateDecelerateInterpolator()
            start()
        }

        // 4. Title slide-up + fade-in
        title.animate()
            .alpha(1f)
            .translationY(0f)
            .setStartDelay(280)
            .setDuration(480)
            .setInterpolator(DecelerateInterpolator())
            .start()

        // 5. Tagline staggered slide-up
        tagline.animate()
            .alpha(1f)
            .translationY(0f)
            .setStartDelay(480)
            .setDuration(450)
            .setInterpolator(DecelerateInterpolator())
            .start()

        // 6. Sleek bottom loading bar
        progress.animate()
            .scaleX(1f)
            .setStartDelay(200)
            .setDuration(1750)
            .setInterpolator(AccelerateDecelerateInterpolator())
            .start()

        // Navigate smoothly to AuthActivity (auto-opens MainActivity if already logged in)
        Handler(Looper.getMainLooper()).postDelayed({
            val next = if (AuthManager(this).isLoggedIn()) MainActivity::class.java else AuthActivity::class.java
            startActivity(Intent(this, next))
            @Suppress("DEPRECATION")
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
            finish()
        }, 2050)
    }

    override fun onDestroy() {
        super.onDestroy()
        scanBeamAnim?.cancel()
        glowAnimX?.cancel()
        glowAnimY?.cancel()
    }
}
