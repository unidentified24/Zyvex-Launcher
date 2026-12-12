package com.velixio.zyvex

import android.app.AlertDialog
import android.text.InputType
import android.widget.EditText

internal fun HomeActivity.updateCredentialDialog(saved: () -> Unit) {
    val field = EditText(this).apply {
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        isSaveEnabled = false
        setSingleLine()
        hint = "GitHub access token"
    }
    val content = vertical().apply { setPadding(dp(22), dp(7), dp(22), dp(3)); addView(field) }
    val dialog = AlertDialog.Builder(this, dialogTheme()).setTitle("Connect GitHub")
        .setMessage("Create a fine-grained personal access token for unidentified24/Zyvex-Launcher with read-only Contents permission. ZYVEX stores it encrypted on this phone.")
        .setView(content).setNegativeButton("Cancel", null).setPositiveButton("Connect", null).show()
    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
        val token = field.text.toString().trim()
        val result = runCatching { Updates.setCredential(applicationContext, token) }
        if (result.isFailure) {
            field.error = "Use a valid GitHub token. If it still fails, check Android's device security settings."
            return@setOnClickListener
        }
        field.text.clear()
        dialog.dismiss()
        saved()
        Updates.check(applicationContext) {
            runOnUiThread { if (!isDestroyed && screen == "settings" && section == "Updates") saved() }
        }
    }
}
