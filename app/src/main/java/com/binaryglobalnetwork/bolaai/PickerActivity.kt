package com.binaryglobalnetwork.bolaai

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle

/**
 * Activity tak terlihat, hanya numpang lewat buat memunculkan dialog sistem
 * (izin screenshot / picker galeri) karena Service tidak bisa memunculkan
 * dialog itu sendiri. Hasilnya diteruskan balik ke OverlayService.
 */
class PickerActivity : Activity() {

    companion object {
        const val MODE_SCREENSHOT = "screenshot"
        const val MODE_GALLERY = "gallery"
        const val EXTRA_MODE = "mode"
        private const val REQ_SCREENSHOT = 501
        private const val REQ_GALLERY = 502
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        when (intent.getStringExtra(EXTRA_MODE)) {
            MODE_SCREENSHOT -> {
                val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                startActivityForResult(mpm.createScreenCaptureIntent(), REQ_SCREENSHOT)
            }
            MODE_GALLERY -> {
                val galleryIntent = Intent(Intent.ACTION_GET_CONTENT).apply { type = "image/*" }
                startActivityForResult(galleryIntent, REQ_GALLERY)
            }
            else -> finish()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            REQ_SCREENSHOT -> {
                if (resultCode == Activity.RESULT_OK && data != null) {
                    OverlayService.instance?.startScreenCapture(resultCode, data)
                } else {
                    OverlayService.instance?.onAttachCancelled()
                }
            }
            REQ_GALLERY -> {
                if (resultCode == Activity.RESULT_OK && data?.data != null) {
                    OverlayService.instance?.onGalleryImagePicked(data.data!!)
                } else {
                    OverlayService.instance?.onAttachCancelled()
                }
            }
        }
        finish()
    }
}
