package com.quickscan.pos

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import androidx.appcompat.app.AppCompatActivity

class SplashActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_splash)

        val logo = findViewById<View>(R.id.ivSplashLogo)
        val title = findViewById<View>(R.id.tvSplashTitle)
        val tagline = findViewById<View>(R.id.tvSplashTagline)

        logo.alpha = 0f
        logo.scaleX = 0.75f
        logo.scaleY = 0.75f
        title.alpha = 0f
        tagline.alpha = 0f

        logo.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(500)
            .start()

        title.animate().alpha(1f).setStartDelay(200).setDuration(450).start()
        tagline.animate().alpha(1f).setStartDelay(350).setDuration(450).start()

        Handler(Looper.getMainLooper()).postDelayed({
            startActivity(Intent(this, MainActivity::class.java))
            finish()
        }, 1400)
    }
}
