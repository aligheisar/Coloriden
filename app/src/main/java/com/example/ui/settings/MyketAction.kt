package com.example.ui.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.annotation.StringRes
import com.example.R

internal enum class MyketAction(private val host: String, @StringRes val label: Int) {
    REVIEW("comment", R.string.settings_myket_review),
    DETAILS("details", R.string.settings_myket_details),
    UPDATE("check-update", R.string.settings_myket_update);

    fun open(context: Context) {
        val listing = Uri.Builder()
            .scheme("myket")
            .authority(host)
            .appendQueryParameter("id", context.packageName)
            .build()

        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, listing).setPackage("ir.mservices.market"))
        } catch (_: ActivityNotFoundException) {
            val website = Uri.parse("https://myket.ir/app/${context.packageName}")
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, website))
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(context, R.string.settings_myket_unavailable, Toast.LENGTH_SHORT).show()
            }
        }
    }
}
