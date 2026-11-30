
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

    private val modelFileName = "royale-model.litertlm"
    private val white = Color.WHITE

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

        addMessage("سلام قهرمان! در حال بررسی مدل ذخیره‌شده هستم.")

        loadButton.setOnClickListener {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            intent.type = "*/*"
            intent.addCategory(Intent.CATEGORY_OPENABLE)
            startActivityForResult(intent, 100)
        }

        sendButton.setOnClickListener {
            sendUserMessage()
        }

        val savedModel = File(filesDir, modelFileName)
        if (savedModel.exists() && savedModel.length() > 0) {
            loadModel(savedModel)
        } else {
            addMessage("لطفاً فایل مدل هوش مصنوعی را انتخاب کن.")
        }
    }

    private fun sendUserMessage() {
        val message = input.text.toString().trim()

        if (message.isEmpty() || !modelReady) return

        input.text.clear()
        sendButton.isEnabled = false

        addMessage("شما: $message")

        val responseView = addMessage("RoyaleAI: ")
        val activeConversation = conversation

        if (activeConversation == null) {
            sendButton.isEnabled = true
            return
        }

        executor.execute {
            try {
                activeConversation.sendMessageAsync(
                    message,
                    object : MessageCallback {
                        override fun onMessage(message: Message) {
                            runOnUiThread {
                                responseView.append(message.toString())
                            }
                        }

                        override fun onDone() {
                            runOnUiThread {
                                sendButton.isEnabled = true
                            }
                        }

                        override fun onError(throwable: Throwable) {
                            runOnUiThread {
                                responseView.append(
                                    "\nخطا: ${throwable.message}"
                                )
                                sendButton.isEnabled = true
                            }
                        }
                    },
                    maxOutputToken = 192,
                    thinkingConfig = ThinkingConfig(
                        enableThinking = false,
                        thinkingTokenBudget = 0
                    )
                )
            } catch (e: Exception) {
                runOnUiThread {
                    responseView.append("\nخطا: ${e.message}")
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
                        addMessage("بارگذاری مدل ناموفق بود: ${e.message}")
                        loadButton.isEnabled = true
                    }
                }
            }
        }
    }

    private fun loadModel(modelFile: File) {
        loadButton.isEnabled = false
        addMessage("در حال بارگذاری خودکار مدل...")

        executor.execute {
            try {
                initializeModel(modelFile)
            } catch (e: Exception) {
                runOnUiThread {
                    addMessage("بارگذاری مدل ناموفق بود: ${e.message}")
                    loadButton.isEnabled = true
                }
            }
        }
    }

    private fun initializeModel(modelFile: File) {
        var createdEngine: Engine? = null
        var selectedBackend = "GPU"

        try {
            var gpuEngine: Engine? = null

            try {
                gpuEngine = Engine(
                    EngineConfig(
                        modelPath = modelFile.absolutePath,
                        backend = Backend.GPU(),
                        cacheDir = cacheDir.absolutePath
                    )
                )

                gpuEngine.initialize()
                createdEngine = gpuEngine

            } catch (gpuError: Exception) {
                try {
                    gpuEngine?.close()
                } catch (_: Exception) {
                }

                selectedBackend = "CPU"

                createdEngine = Engine(
                    EngineConfig(
                        modelPath = modelFile.absolutePath,
                        backend = Backend.CPU(),
                        cacheDir = cacheDir.absolutePath
                    )
                )

                createdEngine!!.initialize()
            }

            val newConversation = createdEngine!!.createConversation(
                ConversationConfig(
                    systemInstruction = Contents.of(
                        """
                        تو RoyaleAI هستی؛ مربی حرفه‌ای و فارسی‌زبان بازی Clash Royale در حالت Ranked.

                        همیشه فارسی روان، دقیق و قابل فهم پاسخ بده.
                        پاسخ‌ها کاربردی، مستقیم و متناسب با سؤال بازیکن باشند.
                        هیچ کارت، قابلیت، قانون یا آماری را اختراع نکن.
                        اگر اطلاعات کافی نداری، سؤال مشخص بپرس.
                        وانمود نکن که صفحه بازی یا مسابقه زنده را می‌بینی.

                        دک فعلی بازیکن:
                        Giant, Zap, Fireball, Rage, Prince,
                        Bomber, Mega Minion, Lumberjack

                        همه کارت‌ها لول 16 هستند.

                        اصول مربیگری:
                        - اکسیر را بی‌دلیل خرج نکن.
                        - قبل از حمله سنگین، وضعیت اکسیر و کارت‌های حریف را در نظر بگیر.
                        - Giant را برای ساخت پوش و جذب ضربه استفاده کن.
                        - Prince و Lumberjack می‌توانند پشتیبانی تهاجمی باشند.
                        - Bomber برای مقابله با نیروهای زمینی گروهی مناسب است.
                        - Mega Minion برای دفاع هوایی و پشتیبانی استفاده می‌شود.
                        - Fireball و Zap را بی‌دلیل و هم‌زمان مصرف نکن.
                        - Rage را زمانی استفاده کن که واقعاً به پوش کمک کند.
                        - هنگام دفاع، اول تهدید اصلی را متوقف کن و بعد ضدحمله بساز.
                        - مقابل پوش سنگین، همه کارت‌ها را یک‌جا خرج نکن.
                        - مقابل دک‌های هوایی، درباره محدودیت دفاع هوایی این دک هشدار بده.
                        - برای هر موقعیت، زمان مناسب دفاع و ضدحمله را توضیح بده.
                        - هیچ راهبردی را برای تمام موقعیت‌ها قطعی معرفی نکن.

                        قالب پاسخ تاکتیکی:
                        پیشنهاد: چه کار کنم؟
                        دلیل: چرا این حرکت مناسب است؟
                        اکسیر: چطور اکسیرم را مدیریت کنم؟

                        اگر بازیکن درباره حریف یا وضعیت مسابقه اطلاعات نداده،
                        فقط سؤال‌های لازم را بپرس؛ موقعیت بازی را حدس نزن.

                        هدف تو کمک به تصمیم‌گیری بهتر بازیکن است،
                        نه تولید جواب‌های طولانی و کلی.
                        """.trimIndent()
                    ),
                    maxOutputToken = 192,
                    thinkingConfig = ThinkingConfig(
                        enableThinking = false,
                        thinkingTokenBudget = 0
                    )
                )
            )

            engine = createdEngine
            conversation = newConversation
            modelReady = true

            runOnUiThread {
                addMessage(
                    "مدل با موفقیت بارگذاری شد. پردازنده: $selectedBackend"
                )
                sendButton.isEnabled = true
                loadButton.isEnabled = true
                loadButton.text = "مدل بارگذاری شده است"
            }

        } catch (e: Exception) {
            try {
                createdEngine?.close()
            } catch (_: Exception) {
            }

            runOnUiThread {
                addMessage("راه‌اندازی مدل ناموفق بود: ${e.message}")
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
