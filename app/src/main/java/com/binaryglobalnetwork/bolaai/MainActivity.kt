package com.binaryglobalnetwork.bolaai

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat

class MainActivity : AppCompatActivity() {

    private val overlayPermissionCode = 1001
    private val notifPermissionCode = 1002

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val statusText = findViewById<TextView>(R.id.statusText)
        val actionBtn = findViewById<Button>(R.id.actionBtn)

        fun refreshUi() {
            if (hasOverlayPermission()) {
                statusText.text = "✅ Izin sudah diberikan.\nBola AI siap dijalankan mengambang di atas aplikasi lain."
                actionBtn.text = "Mulai Bola AI"
            } else {
                statusText.text = "Bola AI butuh izin \"Tampil di atas aplikasi lain\" supaya bisa mengambang seperti chat heads."
                actionBtn.text = "Berikan Izin"
            }
        }

        actionBtn.setOnClickListener {
            if (hasOverlayPermission()) {
                requestNotifPermissionIfNeeded()
                startService(Intent(this, OverlayService::class.java))
                moveTaskToBack(true)
            } else {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                startActivityForResult(intent, overlayPermissionCode)
            }
        }

        refreshUi()
    }

    override fun onResume() {
        super.onResume()
        val statusText = findViewById<TextView>(R.id.statusText)
        val actionBtn = findViewById<Button>(R.id.actionBtn)
        if (hasOverlayPermission()) {
            statusText.text = "✅ Izin sudah diberikan.\nBola AI siap dijalankan mengambang di atas aplikasi lain."
            actionBtn.text = "Mulai Bola AI"
        }
    }

    private fun hasOverlayPermission(): Boolean =
        Settings.canDrawOverlays(this)

    private fun requestNotifPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),
                notifPermissionCode
            )
        }
    }
}
