package com.nathan.neondeck

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity

/** Fallback when "Appear on top" is off: same native lock as a show-when-locked activity. */
class LockActivity : AppCompatActivity() {
    private lateinit var lock: LockView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        else @Suppress("DEPRECATION") window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        lock = LockView(this) { open() }
        setContentView(lock)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) { override fun handleOnBackPressed() {} })
    }

    override fun onResume() {
        super.onResume()
        if (!LockState.locked(this)) { finish(); return }
        lock.wake(); lock.hideBars()
    }

    override fun onPause() {
        super.onPause()
        if (LockState.locked(this)) lock.postDelayed({ if (LockState.locked(this)) show(this) }, 250)
    }

    private fun open() {
        LockState.setLocked(this, false)
        finish()
        @Suppress("DEPRECATION") overridePendingTransition(0, 0)   // opens instantly
    }

    companion object {
        fun show(c: Context) {
            c.startActivity(Intent(c, LockActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        }
    }
}
