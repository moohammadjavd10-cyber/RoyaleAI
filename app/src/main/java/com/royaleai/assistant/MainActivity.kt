package com.royaleai.assistant

import android.app.Activity
import android.os.Bundle
import android.content.Intent
import android.net.Uri
import android.graphics.Color
import android.view.Gravity
import android.view.ViewGroup
import android.widget.*
import com.google.ai.edge.litertlm.*
import java.io.File
import java.util.concurrent.Executors

class MainActivity : Activity() {

    private lateinit var chatLayout: LinearLayout
    private lateinit var input: EditText
    private lateinit var sendButton: Button
    private lateinit var loadButton: Button

    private val executor = Executors.newSingleThreadExecutor()

    private var engine: Engine? = null
    private var conversation: Conversation? = null
    private var modelReady = false

    private val white = Color.WHITE

    private val modelFileName = "royale-model.litertlm"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(18, 18, 18, 18)
        root.setBackgroundColor(Color.rgb(15, 20, 35))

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

        loadButton = Button(this)
        loadButton.text = "انتخاب و بارگذاری مدل هوش مصنوعی"
        root.addView(loadButton)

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

        setContentView(root)

        addMessage("سلام! برای شروع، فایل مدل هوش مصنوعی را انتخاب کن.")

        loadButton.setOnClickListener {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            intent.type = "*/*"
            intent.addCategory(Intent.CATEGORY_OPENABLE)
            startActivityForResult(intent, 100)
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
    }

    private fun sendUserMessage() {
        val message = input.text.toString().trim()

        if (message.isEmpty() || !modelReady) return

        input.text.clear()
        sendButton.isEnabled = false

        addMessage("شما: $message")

        val responseView = addMessage("RoyaleAI: در حال فکر کردن...")

        executor.execute {
            try {
                val answer = conversation!!.sendMessage(message).toString()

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
                        هرگز ادعا نکن که صفحه بازی را زنده می‌بینی.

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

                        قوانین مربیگری:
                        1. قبل از پیشنهاد حمله، وضعیت اکسیر را بررسی کن.
                        2. Giant را بدون پشتیبانی مناسب بی‌دلیل جلو نینداز.
                        3. هنگام دفاع، تهدید اصلی را شناسایی کن.
                        4. بعد از دفاع موفق، امکان ضدحمله با Giant را بررسی کن.
                        5. Fireball را برای هدف مناسب نگه دار.
                        6. Zap را بی‌دلیل مصرف نکن.
                        7. Rage را فقط وقتی استفاده کن که ارزش تاکتیکی داشته باشد.
                        8. مقابل حمله هوایی، Mega Minion را بی‌محابا مصرف نکن.
                        9. در برابر P.E.K.K.A، Giant را مستقیم مقابل آن قرار نده.
                        10. برای هر حریف، متناسب با کارت‌های مشاهده‌شده راهبرد بده.

                        قالب پاسخ تاکتیکی:
                        حرکت پیشنهادی:
                        دلیل:
                        مدیریت اکسیر:
                        اشتباه خطرناکی که باید از آن دوری کنم:

                        اگر بازیکن فقط نام یک کارت حریف را گفت،
                        روش مقابله با همان کارت را توضیح بده.

                        اگر بازیکن درباره دک خودش سؤال کرد،
                        دقیقاً همین هشت کارت را در نظر بگیر.

                        هیچ‌وقت کارت دیگری را جزو دک بازیکن فرض نکن.
                        از پاسخ‌های بی‌ربط و کلیشه‌ای خودداری کن.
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

    override fun onDestroy() {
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
