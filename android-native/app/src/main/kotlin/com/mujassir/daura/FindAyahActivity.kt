package com.mujassir.daura

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * "Find Ayah" in other apps: in the share sheet for text, and in the menu of selected text. It shows nothing itself: it
 * hands the words to the app, which finds the ayah, and closes. This way the app opens in its own window and not inside
 * the app the words came from.
 */
class FindAyahActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val words = when (intent?.action) {
            Intent.ACTION_SEND -> intent.getCharSequenceExtra(Intent.EXTRA_TEXT)
            Intent.ACTION_PROCESS_TEXT -> intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)
            else -> null
        }?.toString()
        startActivity(
            Intent(this, MainActivity::class.java).setAction(ACTION).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                // Shared without text, the app still opens, and says that there was nothing to look for.
                .putExtra(Intent.EXTRA_TEXT, words.orEmpty()),
        )
        finish()
    }

    companion object {
        /** Words to find the ayah of, in [Intent.EXTRA_TEXT], for [MainActivity]. */
        const val ACTION = "com.mujassir.daura.FIND_AYAH"
    }
}
