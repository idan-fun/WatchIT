package com.epgtoday.tv.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast

/**
 * Helper for Android TV / Google TV integration with TiviMate (`ar.tvplayer.tv`).
 *
 * TiviMate does not expose a public Android Intent or URI scheme to jump directly to a specific
 * channel from third-party apps. This helper checks if TiviMate is installed, copies the chosen
 * channel name to the clipboard for immediate search/paste, and launches TiviMate directly.
 */
object TiviMateLauncher {
    const val TIVIMATE_PACKAGE = "ar.tvplayer.tv"

    fun isInstalled(context: Context): Boolean {
        return resolveLaunchIntent(context) != null
    }

    fun launchWithChannel(context: Context, channelName: String): String {
        copyToClipboard(context, channelName)

        val launchIntent = resolveLaunchIntent(context)
        if (launchIntent != null) {
            return try {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(launchIntent)
                Toast.makeText(
                    context,
                    "Copied \"$channelName\" — search in TiviMate",
                    Toast.LENGTH_LONG
                ).show()
                "Opened TiviMate with \"$channelName\" copied to clipboard (TiviMate doesn't support direct channel deep-links)."
            } catch (_: Exception) {
                "Copied \"$channelName\" to clipboard, but couldn't launch TiviMate."
            }
        }

        Toast.makeText(
            context,
            "Copied \"$channelName\" (TiviMate not installed)",
            Toast.LENGTH_SHORT
        ).show()
        return "Copied \"$channelName\" to clipboard. TiviMate (ar.tvplayer.tv) was not detected on this device."
    }

    private fun resolveLaunchIntent(context: Context): Intent? {
        return try {
            val pm = context.packageManager
            pm.getLeanbackLaunchIntentForPackage(TIVIMATE_PACKAGE)
                ?: pm.getLaunchIntentForPackage(TIVIMATE_PACKAGE)
        } catch (_: Exception) {
            null
        }
    }

    private fun copyToClipboard(context: Context, text: String) {
        try {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            clipboard?.setPrimaryClip(ClipData.newPlainText("WatchIT Channel", text))
        } catch (_: Exception) {
            // Best-effort clipboard copy on TV devices
        }
    }
}
