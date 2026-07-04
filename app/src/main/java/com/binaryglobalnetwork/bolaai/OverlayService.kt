package com.binaryglobalnetwork.bolaai

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.util.Base64
import android.view.*
import android.view.GestureDetector
import android.widget.*
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.math.abs

class OverlayService : Service() {

    companion object {
        var instance: OverlayService? = null
        private const val PREFS = "bola_ai_prefs"
        private const val KEY_HISTORY = "history_json"
    }

    private lateinit var windowManager: WindowManager
    private lateinit var container: View
    private lateinit var ballView: View
    private lateinit var panelView: View
    private lateinit var sidebarView: View
    private lateinit var messagesLayout: LinearLayout
    private lateinit var historyListLayout: LinearLayout
    private lateinit var scrollView: ScrollView
    private lateinit var inputBox: EditText
    private lateinit var sendBtn: ImageButton
    private lateinit var attachBtn: ImageButton
    private lateinit var modelChipBtn: TextView
    private lateinit var emptyState: View
    private lateinit var imagePreviewRow: View
    private lateinit var previewImg: ImageView
    private lateinit var params: WindowManager.LayoutParams

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val client = OkHttpClient()
    private var conversation = mutableListOf<JSONObject>() // {role, content}
    private var currentConvId = generateId()
    private var currentTitle: String? = null
    private var pendingImageBase64: String? = null // "data:image/png;base64,...."

    private var isOpen = false
    private var sidebarOpen = false
    private var initialX = 0
    private var initialY = 0
    private var initialTouchX = 0f
    private var initialTouchY = 0f
    private var moved = false
    private var longPressTriggered = false
    private lateinit var gestureDetector: GestureDetector

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var selectedModelIndex = 0

    private val ballSizePx by lazy { dp(56) }
    private val panelWidthPx by lazy { dp(300) }
    private val panelHeightPx by lazy { dp(440) }

    private val models = listOf(
        "llama-3.3-70b-versatile",
        "llama-3.1-8b-instant",
        "meta-llama/llama-4-scout-17b-16e-instruct"
    )
    private val modelDisplayNames = listOf("Llama 3.3 70B", "Llama 3.1 8B", "Llama 4 Scout")
    private val visionModelIndex = 2

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        startForegroundServiceWithNotification()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        setupOverlayView()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    /* ================= NOTIFIKASI FOREGROUND (wajib buat Android) ================= */
    private fun startForegroundServiceWithNotification() {
        val channelId = "bola_ai_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId, "Bola AI", NotificationManager.IMPORTANCE_MIN
            )
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(channel)
        }

        val stopIntent = Intent(this, OverlayService::class.java).apply { action = "STOP" }
        val stopPending = PendingIntent.getService(
            this, 0, stopIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notif = NotificationCompat.Builder(this, channelId)
            .setContentTitle("Bola AI aktif")
            .setContentText("Mengambang di atas aplikasi lain")
            .setSmallIcon(android.R.drawable.presence_online)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Keluar", stopPending)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                1, notif,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(1, notif)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "STOP") stopSelf()
        return START_STICKY
    }

    /* ================= SETUP OVERLAY WINDOW ================= */
    private fun setupOverlayView() {
        val inflater = LayoutInflater.from(this)
        container = inflater.inflate(R.layout.overlay_container, null)
        ballView = container.findViewById(R.id.ballView)
        panelView = container.findViewById(R.id.panelView)
        sidebarView = container.findViewById(R.id.sidebarView)
        messagesLayout = container.findViewById(R.id.messagesLayout)
        historyListLayout = container.findViewById(R.id.historyListLayout)
        scrollView = container.findViewById(R.id.scrollView)
        inputBox = container.findViewById(R.id.inputBox)
        sendBtn = container.findViewById(R.id.sendBtn)
        attachBtn = container.findViewById(R.id.attachBtn)
        modelChipBtn = container.findViewById(R.id.modelChipBtn)
        emptyState = container.findViewById(R.id.emptyState)
        imagePreviewRow = container.findViewById(R.id.imagePreviewRow)
        previewImg = container.findViewById(R.id.previewImg)
        val closeBtn = container.findViewById<ImageButton>(R.id.closeBtn)
        val quitBtn = container.findViewById<ImageButton>(R.id.quitBtn)
        val historyBtn = container.findViewById<ImageButton>(R.id.historyBtn)
        val newChatBtn = container.findViewById<TextView>(R.id.newChatBtn)
        val removeImgBtn = container.findViewById<ImageButton>(R.id.removeImgBtn)

        modelChipBtn.text = "${modelDisplayNames[selectedModelIndex]}  ▾"
        modelChipBtn.setOnClickListener { showModelMenu(modelChipBtn) }

        val layoutFlag = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY

        params = WindowManager.LayoutParams(
            ballSizePx, ballSizePx,
            layoutFlag,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        )
        params.gravity = Gravity.TOP or Gravity.START
        params.x = dp(16)
        params.y = dp(200)

        windowManager.addView(container, params)

        setupDrag()

        closeBtn.setOnClickListener { closePanel() }
        quitBtn.setOnClickListener { stopSelf() }
        sendBtn.setOnClickListener { sendMessage() }

        historyBtn.setOnClickListener { toggleSidebar() }
        newChatBtn.setOnClickListener { startNewConversation() }
        removeImgBtn.setOnClickListener { clearPendingImage() }

        attachBtn.setOnClickListener { showAttachMenu(attachBtn) }
    }

    /* ================= MENU PILIH MODEL ================= */
    private fun showModelMenu(anchor: View) {
        val inflater = LayoutInflater.from(this)
        val popupView = inflater.inflate(R.layout.model_popup, null)
        val popup = PopupWindow(popupView, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true)
        popup.elevation = dp(10).toFloat()

        val checks = listOf(
            popupView.findViewById<TextView>(R.id.check0),
            popupView.findViewById<TextView>(R.id.check1),
            popupView.findViewById<TextView>(R.id.check2)
        )
        checks.forEachIndexed { i, cv -> cv.visibility = if (i == selectedModelIndex) View.VISIBLE else View.GONE }

        val options = listOf(
            popupView.findViewById<View>(R.id.modelOpt0),
            popupView.findViewById<View>(R.id.modelOpt1),
            popupView.findViewById<View>(R.id.modelOpt2)
        )
        options.forEachIndexed { i, opt ->
            opt.setOnClickListener {
                selectedModelIndex = i
                modelChipBtn.text = "${modelDisplayNames[i]}  ▾"
                popup.dismiss()
            }
        }

        popup.showAsDropDown(anchor, 0, dp(4), Gravity.TOP)
    }

    /* ================= MENU LAMPIRAN (POPUP) ================= */
    private fun showAttachMenu(anchor: View) {
        val inflater = LayoutInflater.from(this)
        val popupView = inflater.inflate(R.layout.attach_popup, null)

        val popup = PopupWindow(
            popupView,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            true
        )
        popup.elevation = dp(8).toFloat()

        popupView.findViewById<View>(R.id.optScreenshot).setOnClickListener {
            popup.dismiss()
            launchPicker(PickerActivity.MODE_SCREENSHOT)
        }
        popupView.findViewById<View>(R.id.optFile).setOnClickListener {
            popup.dismiss()
            launchPicker(PickerActivity.MODE_GALLERY)
        }

        popup.showAsDropDown(anchor, 0, -dp(300), Gravity.TOP)
    }

    private fun launchPicker(mode: String) {
        val intent = Intent(this, PickerActivity::class.java).apply {
            putExtra(PickerActivity.EXTRA_MODE, mode)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startActivity(intent)
    }

    fun onAttachCancelled() {
        // Tidak melakukan apa-apa, sekadar biar dialognya nutup dengan wajar
    }

    fun onGalleryImagePicked(uri: Uri) {
        try {
            val input = contentResolver.openInputStream(uri) ?: return
            val bytes = input.readBytes()
            input.close()
            val base64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
            setPendingImage("data:image/jpeg;base64,$base64")
        } catch (e: Exception) {
            addBubble("Gagal membuka gambar: ${e.message}", false)
        }
    }

    /* ================= SCREENSHOT (MediaProjection) ================= */
    fun startScreenCapture(resultCode: Int, data: Intent) {
        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        mediaProjection = mpm.getMediaProjection(resultCode, data)

        val metrics = resources.displayMetrics
        val width = metrics.widthPixels
        val height = metrics.heightPixels
        val density = metrics.densityDpi

        imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)

        // Sembunyikan bola/panel sesaat biar tidak ikut kefoto
        container.visibility = View.INVISIBLE

        virtualDisplay = mediaProjection?.createVirtualDisplay(
            "BolaAI-Screenshot", width, height, density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader?.surface, null, null
        )

        imageReader?.setOnImageAvailableListener({ reader ->
            val image = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                val plane = image.planes[0]
                val buffer = plane.buffer
                val pixelStride = plane.pixelStride
                val rowStride = plane.rowStride
                val rowPadding = rowStride - pixelStride * width

                val bitmap = Bitmap.createBitmap(
                    width + rowPadding / pixelStride, height, Bitmap.Config.ARGB_8888
                )
                bitmap.copyPixelsFromBuffer(buffer)
                val cropped = Bitmap.createBitmap(bitmap, 0, 0, width, height)

                val stream = ByteArrayOutputStream()
                cropped.compress(Bitmap.CompressFormat.JPEG, 80, stream)
                val base64 = Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP)

                scope.launch {
                    container.visibility = View.VISIBLE
                    setPendingImage("data:image/jpeg;base64,$base64")
                }
            } finally {
                image.close()
                stopScreenCapture()
            }
        }, null)
    }

    private fun stopScreenCapture() {
        virtualDisplay?.release()
        imageReader?.close()
        mediaProjection?.stop()
        virtualDisplay = null
        imageReader = null
        mediaProjection = null
    }

    /* ================= PREVIEW GAMBAR ================= */
    private fun setPendingImage(dataUrl: String) {
        pendingImageBase64 = dataUrl
        try {
            val base64Part = dataUrl.substringAfter(",")
            val bytes = Base64.decode(base64Part, Base64.NO_WRAP)
            val bmp = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            previewImg.setImageBitmap(bmp)
        } catch (_: Exception) {}
        imagePreviewRow.visibility = View.VISIBLE
        // Otomatis pindah ke model vision
        selectedModelIndex = visionModelIndex
        modelChipBtn.text = "${modelDisplayNames[visionModelIndex]}  ▾"
    }

    private fun clearPendingImage() {
        pendingImageBase64 = null
        imagePreviewRow.visibility = View.GONE
    }

    /* ================= DRAG BOLA ================= */
    private fun setupDrag() {
        gestureDetector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onLongPress(e: MotionEvent) {
                if (isOpen) return
                longPressTriggered = true
                ballView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                showDeleteMenu()
            }
        })

        ballView.setOnTouchListener { _, event ->
            if (isOpen) return@setOnTouchListener false
            gestureDetector.onTouchEvent(event)

            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    moved = false
                    longPressTriggered = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (longPressTriggered) return@setOnTouchListener true
                    val dx = (event.rawX - initialTouchX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()
                    if (abs(dx) > 8 || abs(dy) > 8) moved = true
                    params.x = initialX + dx
                    params.y = initialY + dy
                    windowManager.updateViewLayout(container, params)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!longPressTriggered) {
                        if (!moved) togglePanel() else snapToEdge()
                    }
                    true
                }
                else -> false
            }
        }
    }

    /* ================= POPUP HAPUS (LONG-PRESS) ================= */
    private fun showDeleteMenu() {
        val inflater = LayoutInflater.from(this)
        val popupView = inflater.inflate(R.layout.delete_popup, null)
        val popup = PopupWindow(popupView, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true)
        popup.elevation = dp(10).toFloat()

        popupView.findViewById<View>(R.id.optDelete).setOnClickListener {
            popup.dismiss()
            stopSelf()
        }
        popupView.findViewById<View>(R.id.optCancel).setOnClickListener {
            popup.dismiss()
        }

        try {
            popup.showAtLocation(container, Gravity.NO_GRAVITY, params.x, params.y + ballSizePx + dp(4))
        } catch (_: Exception) {
            popup.showAsDropDown(ballView)
        }
    }

    private fun snapToEdge() {
        val screenWidth = resources.displayMetrics.widthPixels
        val middle = params.x + ballSizePx / 2
        params.x = if (middle < screenWidth / 2) dp(8) else screenWidth - ballSizePx - dp(8)
        windowManager.updateViewLayout(container, params)
    }

    /* ================= TOGGLE PANEL ================= */
    private fun togglePanel() {
        isOpen = !isOpen
        if (isOpen) openPanel() else closePanel()
    }

    private fun openPanel() {
        isOpen = true
        ballView.visibility = View.GONE
        panelView.visibility = View.VISIBLE

        params.width = panelWidthPx
        params.height = panelHeightPx
        params.flags = 0 // hilangkan FLAG_NOT_FOCUSABLE supaya keyboard bisa fokus ke EditText

        val screenWidth = resources.displayMetrics.widthPixels
        if (params.x + panelWidthPx > screenWidth) params.x = screenWidth - panelWidthPx - dp(8)
        if (params.x < 0) params.x = dp(8)

        windowManager.updateViewLayout(container, params)
    }

    private fun closePanel() {
        isOpen = false
        panelView.visibility = View.GONE
        ballView.visibility = View.VISIBLE
        sidebarView.visibility = View.GONE
        sidebarOpen = false

        params.width = ballSizePx
        params.height = ballSizePx
        params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE

        windowManager.updateViewLayout(container, params)
    }

    /* ================= SIDEBAR HISTORY ================= */
    private fun toggleSidebar() {
        sidebarOpen = !sidebarOpen
        sidebarView.visibility = if (sidebarOpen) View.VISIBLE else View.GONE
        if (sidebarOpen) refreshHistoryList()
    }

    private fun loadAllHistory(): JSONArray {
        val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_HISTORY, "[]") ?: "[]"
        return try { JSONArray(raw) } catch (_: Exception) { JSONArray() }
    }

    private fun saveAllHistory(arr: JSONArray) {
        getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_HISTORY, arr.toString()).apply()
    }

    private fun refreshHistoryList() {
        historyListLayout.removeAllViews()
        val all = loadAllHistory()

        if (all.length() == 0) {
            val tv = TextView(this)
            tv.text = "Belum ada riwayat percakapan."
            tv.setTextColor(0xFF8792A8.toInt())
            tv.textSize = 11.5f
            tv.setPadding(dp(12), dp(20), dp(12), dp(20))
            tv.gravity = Gravity.CENTER
            historyListLayout.addView(tv)
            return
        }

        val items = mutableListOf<JSONObject>()
        for (i in 0 until all.length()) items.add(all.getJSONObject(i))
        items.sortByDescending { it.optLong("updatedAt") }

        items.forEach { conv ->
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            row.setPadding(dp(10), dp(9), dp(10), dp(9))
            val rowBg = GradientDrawable()
            rowBg.cornerRadius = dp(10).toFloat()
            rowBg.setColor(if (conv.optString("id") == currentConvId) 0x1F3EA8FF else 0x00000000)
            row.background = rowBg

            val title = TextView(this)
            title.text = conv.optString("title", "Percakapan baru")
            title.setTextColor(0xFFEAF0FF.toInt())
            title.textSize = 12f
            title.maxLines = 1
            val titleLp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            title.layoutParams = titleLp

            val delBtn = TextView(this)
            delBtn.text = "🗑️"
            delBtn.textSize = 13f
            delBtn.setPadding(dp(8), 0, dp(4), 0)

            row.addView(title)
            row.addView(delBtn)

            row.setOnClickListener { loadConversation(conv.optString("id")) }
            delBtn.setOnClickListener {
                val updated = JSONArray()
                for (i in 0 until all.length()) {
                    val c = all.getJSONObject(i)
                    if (c.optString("id") != conv.optString("id")) updated.put(c)
                }
                saveAllHistory(updated)
                if (conv.optString("id") == currentConvId) startNewConversation()
                refreshHistoryList()
            }

            historyListLayout.addView(row)
        }
    }

    private fun loadConversation(id: String) {
        val all = loadAllHistory()
        for (i in 0 until all.length()) {
            val c = all.getJSONObject(i)
            if (c.optString("id") == id) {
                currentConvId = id
                currentTitle = c.optString("title")
                conversation.clear()
                messagesLayout.removeAllViews()
                val msgs = c.optJSONArray("messages") ?: JSONArray()
                for (j in 0 until msgs.length()) {
                    val m = msgs.getJSONObject(j)
                    conversation.add(m)
                    val role = m.optString("role")
                    val content = m.opt("content")
                    if (content is JSONArray) {
                        var text = ""
                        for (k in 0 until content.length()) {
                            val part = content.getJSONObject(k)
                            if (part.optString("type") == "text") text = part.optString("text")
                        }
                        addBubble(text, role == "user")
                    } else {
                        addBubble(content.toString(), role == "user")
                    }
                }
                break
            }
        }
        sidebarView.visibility = View.GONE
        sidebarOpen = false
    }

    private fun startNewConversation() {
        currentConvId = generateId()
        currentTitle = null
        conversation.clear()
        messagesLayout.removeAllViews()
        emptyState.visibility = View.VISIBLE
        clearPendingImage()
        sidebarView.visibility = View.GONE
        sidebarOpen = false
    }

    private fun persistConversation() {
        if (conversation.isEmpty()) return
        if (currentTitle == null) {
            val firstUser = conversation.firstOrNull { it.optString("role") == "user" }
            var raw = firstUser?.opt("content")
            var text = if (raw is JSONArray) {
                var t = "Gambar"
                for (k in 0 until raw.length()) {
                    val part = raw.getJSONObject(k)
                    if (part.optString("type") == "text") t = part.optString("text")
                }
                t
            } else {
                raw?.toString() ?: "Percakapan baru"
            }
            currentTitle = text.take(40)
        }

        val all = loadAllHistory()
        val updated = JSONArray()
        var found = false
        for (i in 0 until all.length()) {
            val c = all.getJSONObject(i)
            if (c.optString("id") == currentConvId) {
                found = true
                updated.put(buildConvJson())
            } else {
                updated.put(c)
            }
        }
        if (!found) updated.put(buildConvJson())
        saveAllHistory(updated)
    }

    private fun buildConvJson(): JSONObject {
        val msgs = JSONArray()
        conversation.forEach { msgs.put(it) }
        return JSONObject()
            .put("id", currentConvId)
            .put("title", currentTitle ?: "Percakapan baru")
            .put("messages", msgs)
            .put("updatedAt", System.currentTimeMillis())
    }

    /* ================= CHAT KE GROQ ================= */
    private fun addBubble(text: String, isUser: Boolean) {
        emptyState.visibility = View.GONE
        val tv = TextView(this)
        tv.text = text
        tv.setPadding(dp(10), dp(8), dp(10), dp(8))
        tv.setTextColor(0xFFEAF0FF.toInt())
        tv.textSize = 13f
        val bg = GradientDrawable()
        bg.cornerRadius = dp(12).toFloat()
        bg.setColor(if (isUser) 0xFF1F2A44.toInt() else 0xFF161C2B.toInt())
        tv.background = bg

        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        lp.setMargins(dp(4), dp(4), dp(4), dp(4))
        lp.gravity = if (isUser) Gravity.END else Gravity.START
        tv.layoutParams = lp

        messagesLayout.addView(tv)
        scrollView.post { scrollView.fullScroll(View.FOCUS_DOWN) }
    }

    private fun sendMessage() {
        val text = inputBox.text.toString().trim()
        val imageToSend = pendingImageBase64
        if (text.isEmpty() && imageToSend == null) return
        inputBox.setText("")
        addBubble(text, true)

        val userMsg = if (imageToSend != null) {
            val contentArr = JSONArray()
            contentArr.put(JSONObject().put("type", "text").put("text", text.ifBlank { "Tolong jelaskan gambar ini." }))
            contentArr.put(
                JSONObject().put("type", "image_url")
                    .put("image_url", JSONObject().put("url", imageToSend))
            )
            clearPendingImage()
            JSONObject().put("role", "user").put("content", contentArr)
        } else {
            JSONObject().put("role", "user").put("content", text)
        }
        conversation.add(userMsg)

        val typingBubble = TextView(this)
        typingBubble.text = "..."
        typingBubble.setTextColor(0xFF8792A8.toInt())
        typingBubble.setPadding(dp(10), dp(6), dp(10), dp(6))
        messagesLayout.addView(typingBubble)
        scrollView.post { scrollView.fullScroll(View.FOCUS_DOWN) }

        val selectedModel = models[selectedModelIndex]

        scope.launch {
            val reply = withContext(Dispatchers.IO) { callGroq(selectedModel) }
            messagesLayout.removeView(typingBubble)
            if (reply.startsWith("__ERROR__")) {
                addBubble("Gagal menghubungi AI: " + reply.removePrefix("__ERROR__"), false)
            } else {
                addBubble(reply, false)
                conversation.add(JSONObject().put("role", "assistant").put("content", reply))
                persistConversation()
            }
        }
    }

    private fun callGroq(model: String): String {
        val apiKey = BuildConfig.GROQ_API_KEY
        if (apiKey.isBlank()) return "__ERROR__GROQ_API_KEY belum diset di gradle.properties"

        val messagesArray = JSONArray()
        messagesArray.put(
            JSONObject().put("role", "system")
                .put("content", "Kamu adalah asisten AI yang ramah. Selalu jawab dalam Bahasa Indonesia yang natural.")
        )
        conversation.forEach { messagesArray.put(it) }

        val body = JSONObject()
            .put("model", model)
            .put("messages", messagesArray)
            .put("temperature", 0.7)
            .put("max_tokens", 1024)

        val request = Request.Builder()
            .url("https://api.groq.com/openai/v1/chat/completions")
            .addHeader("Authorization", "Bearer $apiKey")
            .addHeader("Content-Type", "application/json")
            .post(RequestBody.create("application/json".toMediaType(), body.toString()))
            .build()

        return try {
            client.newCall(request).execute().use { resp ->
                val bodyStr = resp.body?.string() ?: "{}"
                val json = JSONObject(bodyStr)
                if (!resp.isSuccessful) {
                    val errMsg = json.optJSONObject("error")?.optString("message") ?: "HTTP ${resp.code}"
                    return "__ERROR__$errMsg"
                }
                json.getJSONArray("choices").getJSONObject(0)
                    .getJSONObject("message").getString("content")
            }
        } catch (e: IOException) {
            "__ERROR__${e.message}"
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        instance = null
        stopScreenCapture()
        if (::container.isInitialized) {
            try { windowManager.removeView(container) } catch (_: Exception) {}
        }
        scope.cancel()
    }
}

private fun generateId(): String =
    System.currentTimeMillis().toString(36) + (0..5).map { ('a'..'z').random() }.joinToString("")
