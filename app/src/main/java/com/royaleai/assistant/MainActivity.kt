package com.royaleai.assistant

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.content.Intent
import android.net.Uri
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.view.View
import android.widget.FrameLayout
import android.view.Gravity
import android.view.ViewGroup
import android.widget.*
import com.google.ai.edge.litertlm.*
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean
import org.json.JSONObject
import java.security.MessageDigest

class MainActivity : Activity() {

    private lateinit var chatLayout: LinearLayout
    private lateinit var input: EditText
    private lateinit var sendButton: Button
    private lateinit var loadButton: Button
    private lateinit var inspectorButton: Button
    private lateinit var captureButton: Button
    private lateinit var calibrationButton: Button
    private lateinit var captureStatus: TextView
    private var captureReceiverRegistered = false
    private val gameplayFrameLock = Any()
    private var latestGameplayFrame: Bitmap? = null
    private var frozenCalibrationFrame: Bitmap? = null
    @Volatile private var returnedFromBackground = false
    @Volatile private var captureActive = false
    @Volatile private var latestDetectionStatus: String? = null
    private val frameExecutor = Executors.newSingleThreadExecutor()
    private val pendingFrameJpeg = LatestFrameMailbox<CapturedFramePacket>()
    @Volatile private var latestFrameMetadata: CapturedFrameMetadata? = null
    @Volatile private var latestVisionContext: String? = null
    private val frameDecodeScheduled = AtomicBoolean(false)
    private val frameDecodeStopped = AtomicBoolean(false)
    private val detectorLock = Any()
    @Volatile private var detectorRunner: LiteRtYoloRunner? = null
    // Stable v10 class IDs from the exported model contract (187 classes total).
    private val troopClassNames = mutableMapOf(19 to "Bomber", 44 to "Fireball", 51 to "Giant", 84 to "Lumberjack", 87 to "Mega Minion", 103 to "Prince", 106 to "Rage", 139 to "Zap")

    private val captureStatusReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != ScreenCaptureService.ACTION_STATUS) return
            val frames = intent.getLongExtra(ScreenCaptureService.EXTRA_FRAMES, 0L)
            val state = intent.getStringExtra(ScreenCaptureService.EXTRA_STATE) ?: "در حال دریافت تصویر"
            captureActive = state == "running"
            captureStatus.text = if (state == "running") latestDetectionStatus ?: "دریافت فریم فعال · فریم: $frames" else state
            captureButton.text = if (captureActive) "توقف دریافت زنده از صفحه بازی" else "شروع دریافت زنده از صفحه بازی"
        }
    }

    private val gameplayFrameReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != ScreenCaptureService.ACTION_FRAME) return
            val bytes = intent.getByteArrayExtra(ScreenCaptureService.EXTRA_FRAME_JPEG) ?: return
            val width = intent.getIntExtra(ScreenCaptureService.EXTRA_FRAME_WIDTH, 0)
            val height = intent.getIntExtra(ScreenCaptureService.EXTRA_FRAME_HEIGHT, 0)
            val sequence = intent.getLongExtra(ScreenCaptureService.EXTRA_FRAME_SEQUENCE, 0L)
            val timestamp = intent.getLongExtra(ScreenCaptureService.EXTRA_FRAME_TIMESTAMP_MS, 0L)
            val metadata = runCatching { CapturedFrameMetadata(sequence, timestamp, width, height) }.getOrNull() ?: return
            // Keep image bytes and their metadata together while dropping stale frames.
            pendingFrameJpeg.offer(CapturedFramePacket(bytes, metadata))
            scheduleLatestFrameDecode()

        }
    }

    private val executor = Executors.newSingleThreadExecutor()

    private fun scheduleLatestFrameDecode() {
        if (frameDecodeStopped.get() || !frameDecodeScheduled.compareAndSet(false, true)) return
        try {
            frameExecutor.execute {
                try {
                    while (true) {
                        val packet = pendingFrameJpeg.takeLatest() ?: break
                        val decoded = BitmapFactory.decodeByteArray(packet.jpeg, 0, packet.jpeg.size) ?: continue
                        val width = decoded.width
                        val height = decoded.height
                        val detections = try {
                            val calibration = loadArenaCalibration()
                            val crop = calibration?.let { ArenaCropGeometry.toPixelRect(it, decoded.width, decoded.height) }
                            val detectorBitmap = if (crop == null) null else Bitmap.createBitmap(decoded, crop.left, crop.top, crop.width, crop.height)
                            try {
                                synchronized(detectorLock) { detectorBitmap?.let { detectorRunner?.detect(it) } }
                            } finally {
                                detectorBitmap?.recycle()
                            }
                        } catch (error: Exception) {
                            runOnUiThread {
                                if (!isDestroyed) captureStatus.text = "خطای تشخیص: ${error.message}"
                            }
                            null
                        }
                        val frameAccepted = synchronized(gameplayFrameLock) {
                            if (frameDecodeStopped.get()) {
                                decoded.recycle()
                                false
                            } else {
                                val previous = latestGameplayFrame
                                latestGameplayFrame = decoded
                                latestFrameMetadata = packet.metadata
                                previous?.recycle()
                                true
                            }
                        }
                        if (!frameAccepted) continue

                        // Capture dimensions before posting: the bitmap may be replaced and recycled first.
                        runOnUiThread {
                            if (!frameDecodeStopped.get() && !isDestroyed && captureActive) {
                                val tracked = detections?.let {
                                    ArenaDetectionMapper.map(
                                        it,
                                        ArenaMappingCalibration(NormalizedArenaRect(0f, 0f, 1f, 1f))
                                    )
                                }
                                val summary = tracked?.sortedByDescending { it.confidence }?.take(6)?.joinToString(" | ") { item ->
                                    val name = synchronized(troopClassNames) { troopClassNames[item.classId] } ?: "کلاس ${item.classId}"
                                    val side = if (item.side == ArenaSide.ENEMY) "حریف" else "خودی"
                                    val lane = if (item.lane == ArenaLane.LEFT) "چپ" else "راست"
                                    "$name · $side · $lane · ${(item.confidence * 100).toInt()}٪"
                                }
                                latestVisionContext = if (tracked == null) null else if (tracked.isEmpty()) {
                                    "آخرین فریم معتبر زمین تحلیل شد؛ هیچ نیرویی با آستانه اطمینان فعلی تشخیص داده نشد. این به معنی خالی بودن قطعی زمین نیست."
                                } else {
                                    "مشاهدات آخرین فریم از زمین بازی (تشخیص مدل، نه حدس): " +
                                        tracked.sortedByDescending { it.confidence }.take(12).joinToString("؛ ") { item ->
                                            val name = synchronized(troopClassNames) { troopClassNames[item.classId] } ?: "کلاس ${item.classId}"
                                            val side = if (item.side == ArenaSide.ENEMY) "حریف" else "خودی"
                                            val lane = if (item.lane == ArenaLane.LEFT) "چپ" else "راست"
                                            "$name، $side، لاین $lane، اطمینان ${(item.confidence * 100).toInt()} درصد"
                                        } + ". اکسیر و کارت‌های دست از تصویر فعلی استخراج نشده‌اند و نامشخص‌اند."
                                }
                                latestDetectionStatus = if (detectorRunner == null) "فریم آماده · ${width}×${height} · مدل تشخیص بارگذاری نشده" else if (loadArenaCalibration() == null) "مدل آماده است؛ محدوده زمین را از دکمه تنظیم محدوده مشخص کن" else if (detections == null) "فریم دریافت شد؛ تشخیصی در این فریم اجرا نشد" else "تحلیل زنده · ${detections.size} تشخیص · " + (summary?.ifBlank { "موردی پیدا نشد" } ?: "موردی پیدا نشد")
                                captureStatus.text = latestDetectionStatus
                            }
                        }
                    }
                } finally {
                    frameDecodeScheduled.set(false)
                    // Close the race where a new frame arrived just as the worker was exiting.
                    if (!frameDecodeStopped.get() && pendingFrameJpeg.hasPending()) scheduleLatestFrameDecode()
                }
            }
        } catch (_: RejectedExecutionException) {
            frameDecodeScheduled.set(false)
        }
    }

    // Return an independent bitmap so detector inference never races with frame replacement.
    private fun snapshotGameplayFrame(): Bitmap? = synchronized(gameplayFrameLock) {
        latestGameplayFrame?.copy(Bitmap.Config.ARGB_8888, false)
    }

    private var engine: Engine? = null
    private var conversation: Conversation? = null
    private var modelReady = false

    private val white = Color.WHITE

    private val modelFileName = "royale-model.litertlm"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val rootFrame = FrameLayout(this)
        val backgroundImage = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            try {
                assets.open("royale_background.webp").use { stream ->
                    setImageBitmap(BitmapFactory.decodeStream(stream))
                }
            } catch (_: Exception) {
                setBackgroundColor(Color.rgb(8, 12, 28))
            }
        }
        rootFrame.addView(backgroundImage, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        rootFrame.addView(View(this).apply {
            setBackgroundColor(Color.argb(158, 3, 7, 20))
        }, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(18, 18, 18, 18)
        root.setBackgroundColor(Color.TRANSPARENT)

        val title = TextView(this)
        title.text = "ROYALE AI"
        title.textSize = 28f
        title.setTextColor(Color.rgb(255, 190, 50))
        title.gravity = Gravity.CENTER
        root.addView(title)

        val subtitle = TextView(this)
        subtitle.text = "مربی حرفه‌ای Ranked کلش رویال"
        subtitle.textSize = 16f
        subtitle.setTextColor(white)
        subtitle.gravity = Gravity.CENTER
        root.addView(subtitle)

        captureButton = Button(this)
        captureButton.text = "شروع دریافت زنده از صفحه بازی"
        root.addView(captureButton)

        calibrationButton = Button(this)
        calibrationButton.text = "تنظیم محدوده زمین بازی"
        root.addView(calibrationButton)

        captureStatus = TextView(this)
        captureStatus.text = "دریافت تصویر ممکن است؛ تشخیص زنده نیروها هنوز فعال نیست"
        captureStatus.setTextColor(Color.LTGRAY)
        captureStatus.gravity = Gravity.CENTER
        root.addView(captureStatus)

        loadButton = Button(this)
        loadButton.text = "انتخاب و بارگذاری مدل زبانی"
        root.addView(loadButton)

        inspectorButton = Button(this)
        inspectorButton.text = "بارگذاری مدل تشخیص نیروها (.tflite)"
        root.addView(inspectorButton)

        // One-tap tactical prompts for common match situations.
        val quickRowOne = LinearLayout(this)
        quickRowOne.orientation = LinearLayout.HORIZONTAL
        val quickRowTwo = LinearLayout(this)
        quickRowTwo.orientation = LinearLayout.HORIZONTAL

        fun addQuickButton(parent: LinearLayout, title: String, prompt: String) {
            val button = Button(this)
            button.text = title
            parent.addView(button, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            button.setOnClickListener {
                input.setText(prompt)
                sendUserMessage()
            }
        }

        addQuickButton(quickRowOne, "دفاع گولم", "گولم با پشتیبان وارد زمین من شده؛ با دکم چطور دفاع کنم؟")
        addQuickButton(quickRowOne, "دفاع بالون", "بالون به سمت برج من می‌آید؛ الان چه کارتی بگذارم؟")
        addQuickButton(quickRowTwo, "پکا و جادوگر", "پکا همراه جادوگر حمله کرده؛ ترتیب دفاع چیست؟")
        addQuickButton(quickRowTwo, "اکسیر کم", "اکسیر کم دارم و حریف فشار می‌آورد؛ چه کارتی بگذارم؟")
        root.addView(quickRowOne)
        root.addView(quickRowTwo)

        val scroll = ScrollView(this)

        chatLayout = LinearLayout(this)
        chatLayout.orientation = LinearLayout.VERTICAL
        chatLayout.setPadding(8, 20, 8, 20)

        scroll.addView(chatLayout)

        root.addView(
            scroll,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        input = EditText(this)
        input.hint = "سؤالت درباره بازی رو بنوی..."
        input.setTextColor(white)
        input.setHintTextColor(Color.LTGRAY)
        input.setSingleLine(true)

        val bottom = LinearLayout(this)
        bottom.orientation = LinearLayout.HORIZONTAL

        bottom.addView(
            input,
            LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
            )
        )

        sendButton = Button(this)
        sendButton.text = "ارسال"
        sendButton.isEnabled = false
        bottom.addView(sendButton)

        root.addView(bottom)

        rootFrame.addView(root, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        setContentView(rootFrame)

        addMessage("سلام! برای شروع، فایل مدل هوش مصنوعی را انتخاب کن.")

        calibrationButton.setOnClickListener { showArenaCalibration() }

        captureButton.setOnClickListener {
            if (captureActive) {
                startService(Intent(this, ScreenCaptureService::class.java).setAction(ScreenCaptureService.ACTION_STOP))
                captureActive = false
                captureButton.text = "شروع دریافت زنده از صفحه بازی"
                captureStatus.text = "دریافت تصویر متوقف شد"
            } else {
                val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                startActivityForResult(manager.createScreenCaptureIntent(), 200)
            }
        }

        val captureFilter = IntentFilter(ScreenCaptureService.ACTION_STATUS)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(captureStatusReceiver, captureFilter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(captureStatusReceiver, captureFilter)
        }
        val frameFilter = IntentFilter(ScreenCaptureService.ACTION_FRAME)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(gameplayFrameReceiver, frameFilter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(gameplayFrameReceiver, frameFilter)
        }
        captureReceiverRegistered = true

        loadButton.setOnClickListener {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            intent.type = "*/*"
            intent.addCategory(Intent.CATEGORY_OPENABLE)
            startActivityForResult(intent, 100)
        }

        inspectorButton.setOnClickListener {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                type = "application/octet-stream"
                addCategory(Intent.CATEGORY_OPENABLE)
            }
            startActivityForResult(intent, 300)
        }

        sendButton.setOnClickListener {
            sendUserMessage()
        }

        // Reuse the model already copied into the app's private storage.
        val savedModel = File(filesDir, modelFileName)
        if (savedModel.isFile && savedModel.length() > 0L) {
            loadButton.isEnabled = false
            loadButton.text = "در حال بارگذاری مدل ذخیره‌شده..."
            addMessage("مدل ذخیره‌شده پیدا شد؛ بارگذاری خودکار...")
            executor.execute {
                initializeModel(savedModel)
            }
        }

        // A validated detector artifact is bundled into release-candidate APKs by CI.
        if (runCatching { assets.open("clash-royale-v10-fp32.tflite").close(); true }.getOrDefault(false)) {
            inspectorButton.isEnabled = false
            inspectorButton.text = "در حال آماده‌سازی مدل تشخیص..."
            executor.execute { installBundledDetector() }
        }
    }

    private fun createDetectorRunner(modelFile: File, contractFile: File? = null, classesFile: File? = null): LiteRtYoloRunner {
        if (contractFile == null || !contractFile.isFile || classesFile == null || !classesFile.isFile) {
            return LiteRtYoloRunner(
                modelFile = modelFile,
                outputSpec = YoloOutputSpec(
                    classCount = 187,
                    layout = YoloTensorLayout.CHANNELS_FIRST,
                    coordinateUnits = YoloCoordinateUnits.INPUT_PIXELS,
                    inputWidth = 800,
                    inputHeight = 800,
                    hasObjectness = false
                )
            )
        }

        val contract = JSONObject(contractFile.readText(Charsets.UTF_8))
        val input = contract.getJSONObject("input")
        val output = contract.getJSONObject("output")
        val inputShape = input.getJSONArray("shape")
        val inputLayout = input.getString("layout")
        val inputWidth = if (inputLayout == "NCHW") inputShape.getInt(3) else inputShape.getInt(2)
        val inputHeight = if (inputLayout == "NCHW") inputShape.getInt(2) else inputShape.getInt(1)
        val layout = when (output.getString("layout")) {
            "CHANNELS_FIRST" -> YoloTensorLayout.CHANNELS_FIRST
            "FEATURES_LAST" -> YoloTensorLayout.FEATURES_LAST
            else -> error("چیدمان خروجی مدل پشتیبانی نمی‌شود")
        }
        val spec = YoloOutputSpec(
            classCount = contract.getInt("class_count"),
            layout = layout,
            coordinateUnits = YoloCoordinateUnits.INPUT_PIXELS,
            inputWidth = inputWidth,
            inputHeight = inputHeight,
            hasObjectness = output.optBoolean("has_objectness", false)
        )
        val expectedHash = contract.optString("model_sha256")
        if (expectedHash.isNotBlank()) {
            val actualHash = MessageDigest.getInstance("SHA-256")
                .digest(modelFile.readBytes()).joinToString("") { "%02x".format(it) }
            require(actualHash.equals(expectedHash, ignoreCase = true)) { "هش فایل مدل با قرارداد خروجی یکسان نیست." }
        }
        val names = classesFile.readLines(Charsets.UTF_8).filter { it.isNotBlank() }
        require(names.size == spec.classCount) { "تعداد نام کلاس‌ها با قرارداد مدل برابر نیست." }
        synchronized(troopClassNames) {
            troopClassNames.clear()
            names.forEachIndexed { index, name -> troopClassNames[index] = name }
        }
        return LiteRtYoloRunner(modelFile = modelFile, outputSpec = spec)
    }

    private fun installBundledDetector() {
        val modelFile = File(filesDir, "clash-royale-v10-fp32.tflite")
        val contractFile = File(filesDir, "model-contract.json")
        val classesFile = File(filesDir, "classes.txt")
        try {
            assets.open("clash-royale-v10-fp32.tflite").use { input ->
                modelFile.outputStream().use { output -> input.copyTo(output) }
            }
            assets.open("model-contract.json").use { input ->
                contractFile.outputStream().use { output -> input.copyTo(output) }
            }
            assets.open("classes.txt").use { input ->
                classesFile.outputStream().use { output -> input.copyTo(output) }
            }
            val runner = createDetectorRunner(modelFile, contractFile, classesFile)
            synchronized(detectorLock) {
                detectorRunner?.close()
                detectorRunner = runner
            }
            runOnUiThread {
                if (!isDestroyed) {
                    inspectorButton.text = "مدل تشخیص آماده است"
                    captureStatus.text = "مدل واقعی ۱۸۷ کلاسه آماده تحلیل فریم زنده است"
                    addMessage("مدل تشخیص Clash Royale همراه برنامه نصب شد و آماده تحلیل زنده است.")
                }
            }
        } catch (error: Exception) {
            runOnUiThread {
                if (!isDestroyed) {
                    captureStatus.text = "مدل تشخیص همراه برنامه موجود نیست؛ فایل .tflite را انتخاب کن"
                }
            }
        }
    }

    private fun loadArenaCalibration(): NormalizedArenaRect? {
        val prefs = getSharedPreferences("arena_calibration", MODE_PRIVATE)
        if (!prefs.getBoolean("configured", false)) return null
        return runCatching {
            NormalizedArenaRect(
                prefs.getFloat("left", 0f), prefs.getFloat("top", 0f),
                prefs.getFloat("right", 1f), prefs.getFloat("bottom", 1f)
            )
        }.getOrNull()
    }

    private fun showArenaCalibration() {
        // Use the last frame frozen when RoyaleAI returned from the background.
        // The live capture otherwise immediately starts showing RoyaleAI's own UI.
        val frame = synchronized(gameplayFrameLock) {
            frozenCalibrationFrame?.copy(Bitmap.Config.ARGB_8888, false)
        }
        if (frame == null || frame.isRecycled) {
            Toast.makeText(this, "اول دریافت زنده را روشن کن؛ به بازی برگرد و سپس به RoyaleAI بازگرد تا تصویر زمین ذخیره شود.", Toast.LENGTH_LONG).show()
            return
        }
        val preview = ArenaCalibrationView(this, frame)
        val density = resources.displayMetrics.density
        val widthPx = (320 * density).toInt()
        // Reserve room for explicit action buttons; never rely on AlertDialog's
        // implicit positive/negative buttons, which were clipped on tall previews.
        val previewMaxHeight = (resources.displayMetrics.heightPixels * 0.34f).toInt()
            .coerceAtMost((280 * density).toInt())
        val previewHeight = (widthPx.toFloat() * frame.height / frame.width).toInt()
            .coerceAtMost(previewMaxHeight)
        preview.layoutParams = LinearLayout.LayoutParams(widthPx, previewHeight)
        preview.setPadding(0, 0, 0, 0)

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding((8 * density).toInt(), (4 * density).toInt(), (8 * density).toInt(), 0)
            addView(preview)
        }
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        val cancelButton = Button(this).apply { text = "انصراف" }
        val saveButton = Button(this).apply { text = "ذخیره محدوده" }
        actions.addView(cancelButton)
        actions.addView(saveButton)
        content.addView(actions, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))

        val dialog = android.app.AlertDialog.Builder(this)
            .setTitle("چهار گوشه زمین را تنظیم کن")
            .setMessage("نقاط زرد را بکش تا مستطیل، محدوده قابل‌بازی از بالای رودخانه تا پایین زمین را بپوشاند؛ نوارها و منوهای بیرون زمین را وارد نکن.")
            .setView(content)
            .setOnCancelListener { if (!frame.isRecycled) frame.recycle() }
            .create()
        cancelButton.setOnClickListener {
            dialog.dismiss()
            if (!frame.isRecycled) frame.recycle()
        }
        saveButton.setOnClickListener {
            val rect = preview.getSelection()
            val saved = getSharedPreferences("arena_calibration", MODE_PRIVATE).edit()
                .putBoolean("configured", true)
                .putFloat("left", rect.left).putFloat("top", rect.top)
                .putFloat("right", rect.right).putFloat("bottom", rect.bottom)
                .commit()
            if (!saved) {
                Toast.makeText(this, "ذخیره محدوده انجام نشد؛ دوباره تلاش کن.", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            Toast.makeText(this, "محدوده زمین ذخیره شد و برای دفعات بعد باقی می‌ماند.", Toast.LENGTH_LONG).show()
            dialog.dismiss()
            if (!frame.isRecycled) frame.recycle()
        }
        dialog.show()
        dialog.window?.setLayout(
            widthPx + (32 * density).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    private fun sendUserMessage() {
        val message = input.text.toString().trim()

        if (message.isEmpty()) return

        input.text.clear()
        addMessage("شما: $message")

        // Answer supported tactical situations locally, without waiting for the language model.
        val tacticalAnswer = TacticalCoach.answer(message)
        val currentVisualContext = if (captureActive) latestVisionContext else null
        if (tacticalAnswer != null && (currentVisualContext.isNullOrBlank() || !modelReady)) {
            val observedNote = currentVisualContext?.let { "\n\n$it\nاین مشاهدات فقط مکمل راهنمای عمومی‌اند؛ اکسیر و کارت‌های دست همچنان نامشخص‌اند." } ?: ""
            addMessage("RoyaleAI:\n$tacticalAnswer$observedNote")
            return
        }

        if (!modelReady) {
            addMessage("برای سؤال‌های آزاد، ابتدا مدل را بارگذاری کن. فعلاً پاسخ تاکتیکی آماده‌ای برای این موقعیت ندارم.")
            return
        }

        sendButton.isEnabled = false

        val responseView = addMessage("RoyaleAI: در حال فکر کردن...")

        executor.execute {
            try {
                val visualContext = latestVisionContext
                val contextualMessage = if (captureActive && !visualContext.isNullOrBlank()) {
                    "$message\n\n$visualContext\nموقعیت‌ها فقط بر اساس آخرین فریم‌اند؛ اکسیر، چرخه کارت و کارت دست را حدس نزن."
                } else message
                val rawAnswer = conversation!!.sendMessage(
                    contextualMessage,
                    extraContext = mapOf("enable_thinking" to false),
                    maxOutputToken = 220
                ).toString()
                val answer = cleanModelResponse(rawAnswer)

                runOnUiThread {
                    responseView.text = "RoyaleAI: $answer"
                    sendButton.isEnabled = true
                }

            } catch (e: Exception) {
                runOnUiThread {
                    responseView.text =
                        "خطا در پاسخ هوش مصنوعی: ${e.message}"
                    sendButton.isEnabled = true
                }
            }
        }
    }

    @Deprecated("Using document picker result")
    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?
    ) {
        super.onActivityResult(requestCode, resultCode, data)

        if (requestCode == 200) {
            if (resultCode == RESULT_OK && data != null) {
                val serviceIntent = Intent(this, ScreenCaptureService::class.java).apply {
                    putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, resultCode)
                    putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, data)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(serviceIntent) else startService(serviceIntent)
                captureButton.text = "در حال اتصال به صفحه بازی..."
                captureStatus.text = "منتظر دریافت تصویر زنده..."
            } else {
                captureStatus.text = "مجوز دریافت صفحه داده نشد"
            }
            return
        }

        if (requestCode == 300 && resultCode == RESULT_OK) {
            val uri: Uri = data?.data ?: return
            inspectorButton.isEnabled = false
            inspectorButton.text = "در حال بارگذاری مدل تشخیص..."
            executor.execute {
                try {
                    val tempFile = File(filesDir, "royale-detector.tflite.tmp")
                    contentResolver.openInputStream(uri).use { stream ->
                        requireNotNull(stream) { "فایل مدل قابل خواندن نیست." }
                        tempFile.outputStream().use { output -> stream.copyTo(output) }
                    }
                    require(tempFile.isFile && tempFile.length() > 0L) { "فایل مدل خالی است." }
                    val newRunner = createDetectorRunner(tempFile)
                    val detectorFile = File(filesDir, "royale-detector.tflite")
                    if (detectorFile.exists()) detectorFile.delete()
                    check(tempFile.renameTo(detectorFile)) { "ذخیره مدل تشخیص ناموفق بود." }
                    synchronized(detectorLock) { detectorRunner?.close(); detectorRunner = newRunner }
                    runOnUiThread {
                        addMessage("مدل Clash Royale v10 با ۱۸۷ کلاس بارگذاری شد؛ فریم‌های زنده اکنون تحلیل می‌شوند.")
                        inspectorButton.isEnabled = true
                        inspectorButton.text = "مدل تشخیص بارگذاری شد"
                    }
                } catch (e: Exception) {
                    runOnUiThread {
                        addMessage("بارگذاری مدل تشخیص ناموفق بود: ${e.message}")
                        inspectorButton.isEnabled = true
                        inspectorButton.text = "بارگذاری مدل تشخیص نیروها (.tflite)"
                    }
                }
            }
            return
        }
        if (requestCode == 100 && resultCode == RESULT_OK) {
            val uri: Uri = data?.data ?: return

            loadButton.isEnabled = false
            addMessage("در حال آماده‌سازی فایل مدل...")

            executor.execute {
                try {
                    val modelFile = File(filesDir, modelFileName)
                    val tempFile = File(filesDir, "$modelFileName.tmp")

                    contentResolver.openInputStream(uri).use { inputStream ->
                        requireNotNull(inputStream) {
                            "فایل مدل قابل خواندن نیست."
                        }

                        tempFile.outputStream().use { output ->
                            inputStream.copyTo(output)
                        }
                    }

                    if (!tempFile.exists() || tempFile.length() == 0L) {
                        throw Exception("فایل مدل خالی است.")
                    }

                    if (modelFile.exists()) {
                        modelFile.delete()
                    }

                    if (!tempFile.renameTo(modelFile)) {
                        throw Exception("ذخیره فایل مدل ناموفق بود.")
                    }

                    initializeModel(modelFile)

                } catch (e: Exception) {
                    runOnUiThread {
                        addMessage("خطا در انتخاب مدل: ${e.message}")
                        loadButton.isEnabled = true
                    }
                }
            }
        }
    }

    private fun initializeModel(modelFile: File) {
        try {
            // Try GPU acceleration first; fall back to CPU if GPU is unavailable.
            val newEngine = try {
                Engine(
                    EngineConfig(
                        modelPath = modelFile.absolutePath,
                        backend = Backend.GPU(),
                        cacheDir = cacheDir.absolutePath
                    )
                ).also { it.initialize() }
            } catch (_: Exception) {
                Engine(
                    EngineConfig(
                        modelPath = modelFile.absolutePath,
                        backend = Backend.CPU(),
                        cacheDir = cacheDir.absolutePath
                    )
                ).also { it.initialize() }
            }

            val newConversation = newEngine.createConversation(
                ConversationConfig(
                    systemInstruction = Contents.of(
                        """
                        تو RoyaleAI هستی؛ مربی تخصصی و فارسی‌زبان Clash Royale.

                        فقط به زبان فارسی روان و قابل فهم پاسخ بده.
                        پاسخ‌ها دقیق، کوتاه و کاربردی باشند.
                        اطلاعات، کارت‌ها و قوانین بازی را اختراع نکن.
                        اگر اطلاعات کافی نداری، سؤال مشخص بپرس.
                        فقط اگر داده تصویری صریحاً همراه پیام کاربر آمده، از همان مشاهدات محدود استفاده کن؛ آن را به‌عنوان دیدن دائمی یا زنده همه جزئیات بازی معرفی نکن.

                        اطلاعات بازیکن:
                        حالت بازی: Ranked
                        لیگ فعلی: League 2
                        سطح تمام کارت‌ها: 16

                        دک ثابت بازیکن:
                        1. Giant
                        2. Zap
                        3. Fireball
                        4. Rage
                        5. Prince
                        6. Bomber
                        7. Mega Minion
                        8. Lumberjack

                        میانگین هزینه اکسیر این دک 3.75 است.

                        شناخت دک:
                        Giant تانک اصلی و شروع‌کننده پوش است.
                        Prince برای آسیب سنگین و مقابله با اهداف زمینی مناسب است.
                        Lumberjack پشتیبان تهاجمی و دارای Rage هنگام شکست است.
                        Bomber برای مقابله با گروه نیروهای زمینی مناسب است.
                        Mega Minion یکی از ابزارهای دفاع هوایی دک است.
                        Fireball برای آسیب گروهی و حذف یا تضعیف پشتیبان‌هاست.
                        Zap برای ریست و حذف نیروهای ضعیف کاربرد دارد.
                        Rage برای افزایش سرعت نیروهای پوش استفاده می‌شود.

                        محدودیت‌های مهم دک:
                        ساختمان دفاعی نداریم.
                        تعداد ابزارهای دفاع هوایی محدود است.
                        نباید تمام کارت‌های دفاعی را هم‌زمان مصرف کرد.
                        مقابل پوش سنگین باید اکسیر را مدیریت کرد.
                        مقابل دک‌های هوایی قدرتمند، ضعف دفاع هوایی را در نظر بگیر.

                        روش تصمیم‌گیری تاکتیکی:
                        اول مشخص کن بازیکن در حال دفاع است، حمله است یا برنامه‌ریزی.
                        اطلاعات میدان، اکسیر و کارت‌های حریف را هرگز حدس نزن.
                        اگر یک داده ضروری کم است، فقط یک سؤال کوتاه و مشخص بپرس.
                        اگر اطلاعات کافی است، یک حرکت اصلی و حداکثر یک جایگزین پیشنهاد بده.
                        هزینه اکسیر کارت‌ها:
                        Giant=5، Zap=2، Fireball=4، Rage=2،
                        Prince=5، Bomber=2، Mega Minion=3، Lumberjack=4.
                        بعد از هر پیشنهاد، بگو کدام کارت دفاعی را باید برای تهدید بعدی نگه دارد.

                        اصول دفاع:
                        1. تا جای ممکن با کمترین اکسیر دفاع کن و نیروهای زنده را حفظ کن.
                        2. Bomber فقط برای نیروهای زمینی گروهی است و به هوا حمله نمی‌کند.
                        3. Prince و Lumberjack فقط اهداف زمینی را می‌زنند.
                        4. Mega Minion را برای تهدیدهای هوایی مهم حفظ کن؛ تنها دفاع هوایی اصلی این دک است.
                        5. مقابل تانک زمینی، با آسیب متمرکز Prince یا Lumberjack و پشتیبانی مناسب دفاع کن؛ Giant را مدافع اصلی معرفی نکن.
                        6. Fireball را برای پشتیبان‌های ارزشمند یا گروهی نگه دار؛ صرفاً برای یک هدف کم‌ارزش خرج نکن.
                        7. Zap را برای ریست اینفرنو یا جمع‌کردن نیروهای بسیار ضعیف، در صورت ارزش داشتن، استفاده کن.
                        8. اگر حریف پوش سنگین می‌سازد، هم‌زمان همه کارت‌های دفاعی را خرج نکن و از Rage تهاجمی صرف‌نظر کن.
                        9. در برابر P.E.K.K.A، Giant را مستقیم جلوی آن قرار نده.
                        10. در برابر دک هوایی، Mega Minion را بی‌دلیل برای حمله مصرف نکن؛ Fireball را برای پشتیبان‌های هوایی در نظر بگیر.

                        اصول حمله:
                        1. Giant تانک پوش است؛ معمولاً پس از دفاع موفق و با نیروهای زنده، جلوی آن‌ها برای ضدحمله قرار می‌گیرد.
                        2. Giant را بدون اکسیر کافی برای پشتیبانی یا وقتی حریف تهدید سنگین آماده دارد، تنها نفرست.
                        3. Prince، Lumberjack و Mega Minion را با توجه به دفاع احتمالی حریف پشتیبان Giant کن؛ همه را یک‌جا روی پل خرج نکن.
                        4. Rage را وقتی استفاده کن که چند نیروی مؤثر در حال ضربه‌زدن‌اند و حریف پاسخ فوری ندارد.
                        5. اگر حریف اکسیر یا کارت دفاعی مهمش را مصرف کرده، پنجره حمله را بررسی کن؛ این موضوع را بدون شواهد قطعی فرض نکن.
                        6. پس از حمله، برای دفاع بعدی دست‌کم یک پاسخ مناسب به تهدید محتمل نگه دار.

                        قالب پاسخ موقعیت داخل بازی:
                        حرکت الان: [نام کارت و محل/زمان پیشنهادی، فقط اگر اطلاعات کافی است]
                        دلیل: [یک جمله]
                        اکسیر: [هزینه و اینکه پس از آن چه مقدار از اکسیر معلوم می‌ماند؛ اگر مقدار فعلی نامعلوم است صریح بگو]
                        کارت ذخیره: [کارت و تهدیدی که برایش نگه می‌داری]
                        خطر: [اشتباه اصلی که نباید انجام دهد]

                        اگر فقط نام کارت حریف گفته شد، پاسخ مقابله با همان کارت را بده و در صورت وابستگی به سطح یا پشتیبانی، محدودیت را روشن کن.
                        اگر کاربر درباره دک خودش پرسید، فقط همین هشت کارت را دک او فرض کن.
                        هیچ‌وقت کارت دیگری را جزو دک بازیکن فرض نکن.
                        از ساختن مقدار اکسیر، موقعیت کارت‌ها، چرخه کارت حریف یا نتیجه قطعی نبرد خودداری کن.
                        پاسخ فارسی روان، کوتاه و اجرایی باشد؛ از توضیح تکراری و کلیشه‌ای پرهیز کن.
                        """.trimIndent()
                    )
                )
            )

            engine = newEngine
            conversation = newConversation
            modelReady = true

            runOnUiThread {
                addMessage("مدل با موفقیت بارگذاری شد!")
                sendButton.isEnabled = true
                loadButton.isEnabled = true
                loadButton.text = "مدل بارگذاری شد"
            }

        } catch (e: Exception) {
            runOnUiThread {
                addMessage("بارگذاری مدل ناموفق بود: ${e.message}")
                loadButton.isEnabled = true
            }
        }
    }

    private fun cleanModelResponse(raw: String): String {
        val cleaned = raw
            .replace(Regex("<\\|[^>]*\\|>"), "")
            .replace(Regex("<lim_[^>]*>", RegexOption.IGNORE_CASE), "")
            .trim()

        return if (cleaned.isBlank() || cleaned.equals("user", ignoreCase = true)) {
            "پاسخ قابل‌استفاده تولید نشد؛ سؤال را کوتاه‌تر و دقیق‌تر بپرس."
        } else {
            cleaned
        }
    }

    private fun addMessage(message: String): TextView {
        val text = TextView(this)
        text.text = message
        text.textSize = 16f
        text.setTextColor(white)
        text.setPadding(14, 14, 14, 14)

        val params = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )

        params.setMargins(0, 8, 0, 8)
        chatLayout.addView(text, params)

        return text
    }

    override fun onPause() {
        returnedFromBackground = true
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        if (returnedFromBackground) {
            returnedFromBackground = false
            val gameFrame = snapshotGameplayFrame()
            synchronized(gameplayFrameLock) {
                frozenCalibrationFrame?.recycle()
                frozenCalibrationFrame = gameFrame
            }
        }
    }

    override fun onDestroy() {
        if (captureReceiverRegistered) {
            try { unregisterReceiver(captureStatusReceiver) } catch (_: Exception) { }
            try { unregisterReceiver(gameplayFrameReceiver) } catch (_: Exception) { }
        }
        frameDecodeStopped.set(true)
        pendingFrameJpeg.clear()
        frameExecutor.shutdownNow()
        synchronized(detectorLock) { detectorRunner?.close(); detectorRunner = null }
        synchronized(gameplayFrameLock) {
            latestGameplayFrame?.recycle()
            latestGameplayFrame = null
            frozenCalibrationFrame?.recycle()
            frozenCalibrationFrame = null
        }
        executor.execute {
            try {
                conversation?.close()
                engine?.close()
            } catch (_: Exception) {
            }
        }

        executor.shutdown()
        super.onDestroy()
    }
}
