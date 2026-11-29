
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
        input.hint = "سؤالت درباره بازی رو بنویس..."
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

        addMessage("سلام قهرمان! ابتدا باید فایل مدل هوش مصنوعی را انتخاب کنی.")

        loadButton.setOnClickListener {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            intent.type = "*/*"
            intent.addCategory(Intent.CATEGORY_OPENABLE)
            startActivityForResult(intent, 100)
        }

        sendButton.setOnClickListener {
            val message = input.text.toString().trim()

            if (message.isNotEmpty() && modelReady) {
                input.text.clear()
                sendButton.isEnabled = false
                addMessage("شما: $message")
                addMessage("RoyaleAI: در حال فکر کردن...")

                executor.execute {
                    try {
                        val answer = conversation!!.sendMessage(message).toString()

                        runOnUiThread {
                            chatLayout.removeViewAt(chatLayout.childCount - 1)
                            addMessage("RoyaleAI: $answer")
                            sendButton.isEnabled = true
                        }
                    } catch (e: Exception) {
                        runOnUiThread {
                            chatLayout.removeViewAt(chatLayout.childCount - 1)
                            addMessage("خطا در پاسخ هوش مصنوعی: ${e.message}")
                            sendButton.isEnabled = true
                        }
                    }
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
                    val modelFile = File(filesDir, "royale-model.litertlm")

                    contentResolver.openInputStream(uri).use { inputStream ->
                        requireNotNull(inputStream) {
                            "فایل مدل قابل خواندن نیست."
                        }
                        modelFile.outputStream().use { output ->
                            inputStream.copyTo(output)
                        }
                    }

                    val newEngine = Engine(
                        EngineConfig(
                            modelPath = modelFile.absolutePath,
                            backend = Backend.CPU(),
                            cacheDir = cacheDir.absolutePath
                        )
                    )

                    newEngine.initialize()
                    engine = newEngine

                    val newConversation = newEngine.createConversation(
                        ConversationConfig(
                            systemInstruction = Contents.of(
                                "تو RoyaleAI هستی؛ مربی حرفه‌ای و فارسی‌زبان Clash Royale Ranked. " +
                                "پاسخ‌هایت دقیق، کاربردی و مختصر باشند. " +
                                "در تحلیل دک، دفاع، مدیریت اکسیر و تاکتیک مسابقه تخصص داشته باش."
                            )
                        )
                    )

                    conversation = newConversation
                    modelReady = true

                    runOnUiThread {
                        addMessage("مدل هوش مصنوعی با موفقیت بارگذاری شد!")
                        sendButton.isEnabled = true
                        loadButton.text = "مدل بارگذاری شد"
                    }

                } catch (e: Exception) {
                    runOnUiThread {
                        addMessage("بارگذاری مدل ناموفق بود: ${e.message}")
                        loadButton.isEnabled = true
                    }
                }
            }
        }
    }

    private fun addMessage(message: String) {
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
