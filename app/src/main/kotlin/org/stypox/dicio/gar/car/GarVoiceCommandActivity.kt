package org.stypox.dicio.gar.car

import android.app.Activity
import android.app.KeyguardManager
import android.content.Intent
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import cc.aaro.gar.assist.GarAssist
import dagger.hilt.android.EntryPointAccessors
import org.stypox.dicio.MainActivity
import org.stypox.dicio.gar.GarEntryPoint
import org.stypox.dicio.gar.sheet.GarSheet
import org.stypox.dicio.gar.voicelog.GarVoiceLog
import org.stypox.dicio.gar.voicelog.GarVoiceStart

/**
 * GAR, gar/DESIGN.md "Driving and Bluetooth hands-free". A Bluetooth device's voice button: the
 * car's steering-wheel button, a headset's. Android's hands-free profile turns the press into
 * `startActivity(VOICE_COMMAND)` and then waits 5 s for the app to accept it on the link; it
 * doesn't go through the assistant session. This activity has no window. It opens the link at
 * once (which accepts the press), starts the session the way [GarCarRules.buttonRoute] says and
 * finishes.
 */
class GarVoiceCommandActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val now = SystemClock.uptimeMillis()
        if (now - lastPress < DUPLICATE_MILLIS) {
            Log.w(TAG, "Ignoring a second press")
            finish()
            return
        }
        lastPress = now
        GarHandsFree.buttonPressed()

        val keyguard = getSystemService(KeyguardManager::class.java)
        val route = GarCarRules.buttonRoute(
            garOnScreen = MainActivity.isInForeground > 0,
            locked = keyguard?.isKeyguardLocked == true,
            screenOn = getSystemService(PowerManager::class.java)?.isInteractive == true,
            activeAssistant = GarAssist.isActiveAssistant(this),
            sheetReady = GarAssist.isServiceReady,
            fullAppWanted = GarSheet.fullAppWanted(this),
        )
        Log.d(TAG, "Voice button: $route")
        when (route) {
            ButtonRoute.HEADLESS -> listenHeadless(keyguard?.isDeviceLocked == true)
            ButtonRoute.SHEET -> if (!GarAssist.showAssistSession(GarAssist.SOURCE_ASSIST)) {
                startMain(wakeScreen = false)
            }
            ButtonRoute.FULL_APP -> startMain(wakeScreen = false)
            ButtonRoute.FULL_APP_WAKE -> startMain(wakeScreen = true)
        }
        finish()
    }

    /** Listens and answers out loud with nothing on screen, as MainActivity's assist path does. */
    private fun listenHeadless(deviceLocked: Boolean) {
        val entryPoint = EntryPointAccessors.fromApplication(
            applicationContext, GarEntryPoint::class.java
        )
        val evaluator = entryPoint.skillEvaluator()
        val stt = entryPoint.sttInputDevice()
        // over the lock screen, build on nothing said while it was unlocked
        if (deviceLocked) {
            evaluator.forgetInteractions()
        }
        GarVoiceLog.listen(GarVoiceStart.CAR_BUTTON) {
            stt.tryLoad(evaluator::processInputEvent)
        }
    }

    private fun startMain(wakeScreen: Boolean) {
        startActivity(
            Intent(this, MainActivity::class.java)
                .setAction(Intent.ACTION_VOICE_COMMAND)
                .putExtra(EXTRA_WAKE_SCREEN, wakeScreen)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    companion object {
        private const val TAG = "GarVoiceCommand"
        private const val DUPLICATE_MILLIS = 500L

        /**
         * MainActivity extra: show over the lock screen and turn the screen on, as for the wake
         * word, so the mic works for an app that isn't the assistant.
         */
        const val EXTRA_WAKE_SCREEN = "cc.aaro.gar.extra.WAKE_SCREEN"

        @Volatile
        private var lastPress = 0L
    }
}
