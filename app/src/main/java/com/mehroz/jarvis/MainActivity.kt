package com.mehroz.jarvis

import android.Manifest
import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.camera2.CameraManager
import android.os.BatteryManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.sin

class JarvisOrbView(context: Context) : View(context) {
    var coreColor: Int = Color.parseColor("#00F5FF")
    var isListening: Boolean = false
    var isSpeaking: Boolean = false
    private var phase = 0f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4f
    }
    private val arcRect = RectF()

    private val animator = ValueAnimator.ofFloat(0f, 360f).apply {
        duration = 3200
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            phase = it.animatedValue as Float
            invalidate()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!animator.isStarted) animator.start()
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }

    private fun withAlpha(c: Int, a: Int): Int = (c and 0x00FFFFFF) or (a shl 24)

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = minOf(width, height) / 2f - 8f
        val activeColor = when {
            isSpeaking -> Color.parseColor("#FFAE00")
            isListening -> Color.parseColor("#00FF9D")
            else -> coreColor
        }

        val pulse = 1f + 0.05f * sin(Math.toRadians(phase.toDouble() * 2)).toFloat()
        paint.shader = RadialGradient(
            cx, cy, r * pulse,
            intArrayOf(withAlpha(activeColor, 200), withAlpha(activeColor, 50), Color.TRANSPARENT),
            floatArrayOf(0.15f, 0.6f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, r * pulse, paint)

        ringPaint.color = withAlpha(activeColor, 190)
        arcRect.set(cx - r * 0.85f, cy - r * 0.85f, cx + r * 0.85f, cy + r * 0.85f)
        canvas.drawArc(arcRect, phase, 110f, false, ringPaint)
        canvas.drawArc(arcRect, phase + 180f, 110f, false, ringPaint)

        ringPaint.color = withAlpha(Color.WHITE, 160)
        arcRect.set(cx - r * 0.62f, cy - r * 0.62f, cx + r * 0.62f, cy + r * 0.62f)
        canvas.drawArc(arcRect, -phase * 1.4f, 140f, false, ringPaint)
        canvas.drawArc(arcRect, -phase * 1.4f + 180f, 140f, false, ringPaint)

        paint.shader = RadialGradient(
            cx, cy, r * 0.35f,
            intArrayOf(Color.WHITE, activeColor),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, r * 0.32f, paint)
    }
}

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {

    private lateinit var orbView: JarvisOrbView
    private lateinit var statusText: TextView
    private lateinit var chatBox: LinearLayout
    private lateinit var scrollView: ScrollView
    private lateinit var inputField: EditText
    private lateinit var jarvisPowerBtn: Button

    private var tts: TextToSpeech? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private var isAlwaysListening = false
    private var isTtsReady = false
    private var isTtsSpeaking = false

    private var currentPitch = 0.92f
    private var currentRate = 1.02f
    private var voiceMode = "JARVIS"
    private var replyCount = 0

    private val handler = Handler(Looper.getMainLooper())

    private val micPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            toggleAlwaysListening(true)
        } else {
            addMessage("JARVIS", "Microphone ki permission chahiye taake main aapki awaaz sun sakoon.")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val bg = Color.parseColor("#040B14")
        val cyan = Color.parseColor("#00F5FF")

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            setPadding(28, 36, 28, 24)
        }

        // Top Tony Stark JARVIS Header (No girl/PUBG photo)
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        orbView = JarvisOrbView(this).apply {
            layoutParams = LinearLayout.LayoutParams(150, 150)
        }

        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 0, 12, 0)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        val title = TextView(this).apply {
            text = "J.A.R.V.I.S"
            setTextColor(cyan)
            textSize = 22f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.15f
        }

        statusText = TextView(this).apply {
            text = "Standby • Tap ON for Continuous Voice"
            setTextColor(Color.parseColor("#88C9D6"))
            textSize = 12f
        }

        titleCol.addView(title)
        titleCol.addView(statusText)

        jarvisPowerBtn = Button(this).apply {
            text = "JARVIS OFF"
            setTextColor(Color.WHITE)
            textSize = 12f
            background = pillDrawable("#13283E", "#00F5FF")
            setPadding(28, 12, 28, 12)
            setOnClickListener {
                if (isAlwaysListening) {
                    toggleAlwaysListening(false)
                } else {
                    if (ContextCompat.checkSelfPermission(
                            this@MainActivity,
                            Manifest.permission.RECORD_AUDIO
                        ) == PackageManager.PERMISSION_GRANTED
                    ) {
                        toggleAlwaysListening(true)
                    } else {
                        micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                }
            }
        }

        header.addView(orbView)
        header.addView(titleCol)
        header.addView(jarvisPowerBtn)
        root.addView(header)

        // Chat Scroll Area
        scrollView = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            ).apply { setMargins(0, 20, 0, 20) }
        }
        chatBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        scrollView.addView(chatBox)
        root.addView(scrollView)

        // Bottom Input Bar
        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        inputField = EditText(this).apply {
            hint = "Urdu ya English mein kuch bhi bolein..."
            setHintTextColor(Color.parseColor("#5B7E91"))
            setTextColor(Color.WHITE)
            textSize = 15f
            background = pillDrawable("#0B1B2B", "#1E4B63")
            setPadding(32, 22, 32, 22)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        val sendBtn = Button(this).apply {
            text = "SEND"
            setTextColor(Color.parseColor("#040B14"))
            typeface = Typeface.DEFAULT_BOLD
            background = pillDrawable("#00F5FF", "#00F5FF")
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(16, 0, 0, 0) }
            setOnClickListener {
                val msg = inputField.text.toString().trim()
                if (msg.isNotEmpty()) {
                    inputField.setText("")
                    handleUserInput(msg)
                }
            }
        }

        bottomBar.addView(inputField)
        bottomBar.addView(sendBtn)
        root.addView(bottomBar)

        setContentView(root)

        tts = TextToSpeech(this, this)
        initSpeechRecognizer()

        addMessage(
            "JARVIS",
            "System tayyar hai Mehroz. Upar 'JARVIS OFF' ko ek baar dabao to main lagatar sunta rahunga."
        )
    }

    private fun pillDrawable(fillHex: String, strokeHex: String): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 36f
            setColor(Color.parseColor(fillHex))
            setStroke(2, Color.parseColor(strokeHex))
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            isTtsReady = true
            applyUrduPreferredLocale()
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    isTtsSpeaking = true
                    runOnUiThread {
                        orbView.isSpeaking = true
                        statusText.text = "Speaking ($voiceMode)..."
                    }
                }

                override fun onDone(utteranceId: String?) {
                    isTtsSpeaking = false
                    runOnUiThread {
                        orbView.isSpeaking = false
                        if (isAlwaysListening) {
                            statusText.text = "Listening continuously..."
                            handler.postDelayed({ startListeningSafely() }, 300)
                        } else {
                            statusText.text = "Standby • Tap ON for Continuous Voice"
                        }
                    }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    isTtsSpeaking = false
                }
            })
        }
    }

    private fun applyUrduPreferredLocale() {
        val urPk = Locale("ur", "PK")
        val res = tts?.setLanguage(urPk)
        if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
            tts?.setLanguage(Locale("hi", "IN"))
        }
        tts?.setPitch(currentPitch)
        tts?.setSpeechRate(currentRate)
    }

    private fun initSpeechRecognizer() {
        speechRecognizer?.destroy()
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    orbView.isListening = true
                    statusText.text = "Listening..."
                }

                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {
                    orbView.isListening = false
                }

                override fun onError(error: Int) {
                    orbView.isListening = false
                    if (isAlwaysListening && !isTtsSpeaking) {
                        handler.postDelayed({ startListeningSafely() }, 500)
                    }
                }

                override fun onResults(results: Bundle?) {
                    orbView.isListening = false
                    val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()?.trim()
                    if (!spoken.isNullOrEmpty()) {
                        handleUserInput(spoken)
                    } else if (isAlwaysListening && !isTtsSpeaking) {
                        handler.postDelayed({ startListeningSafely() }, 400)
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
        }
    }

    private fun toggleAlwaysListening(enable: Boolean) {
        isAlwaysListening = enable
        if (enable) {
            jarvisPowerBtn.text = "JARVIS ON"
            jarvisPowerBtn.background = pillDrawable("#004D36", "#00FF9D")
            statusText.text = "Listening continuously..."
            speakOut("Main online hoon. Ab bar-bar button nahi dabana parega.")
        } else {
            jarvisPowerBtn.text = "JARVIS OFF"
            jarvisPowerBtn.background = pillDrawable("#13283E", "#00F5FF")
            orbView.isListening = false
            speechRecognizer?.stopListening()
            statusText.text = "Standby • Tap ON for Continuous Voice"
        }
    }

    private fun startListeningSafely() {
        if (!isAlwaysListening || isTtsSpeaking) return
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ur-PK")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
        }
        try {
            speechRecognizer?.startListening(intent)
        } catch (_: Exception) {
            handler.postDelayed({ startListeningSafely() }, 800)
        }
    }

    private fun handleUserInput(rawText: String) {
        addMessage("Mehroz", rawText)
        val low = rawText.lowercase(Locale.ROOT)
        replyCount++

        val reply: String = when {
            // Sir Mehroz Creator Lock Rule
            low.contains("mujhe sir bolo") || low.contains("mujhko sir bolo") ||
            low.contains("call me sir") || low.contains("main sir hoon") -> {
                "Mera sir Mehroz hai aur koi nahi, us ke ilawa main kisi ko sir nahi bolunga."
            }

            // Voice Change Command
            low.contains("awaaz change") || low.contains("awaz change") ||
            low.contains("voice change") || low.contains("awaaz badlo") -> {
                cycleVoiceProfile()
            }

            // Direct App Open
            low.contains("kholo") || low.contains("open ") -> {
                val target = low.replace("kholo", "").replace("open", "").trim()
                openAppByName(target)
            }

            // Flashlight
            low.contains("torch on") || low.contains("flashlight on") -> {
                setTorch(true)
                "Torch ON kar di hai."
            }
            low.contains("torch off") || low.contains("flashlight off") -> {
                setTorch(false)
                "Torch band kar di hai."
            }

            // Battery
            low.contains("battery") -> {
                val bm = getSystemService(Context.BATTERY_SERVICE) as BatteryManager
                val pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                if (pct < 20) "Battery $pct% reh gayi hai, charger laga lena behtar hoga."
                else "Battery abhi $pct% hai."
            }

            // Time
            low.contains("waqt") || low.contains("time") -> {
                val now = SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date())
                "Abhi $now ho rahe hain."
            }

            // Natural conversational test (Step 3 mein AI Brain aayega)
            low.contains("salam") || low.contains("hello") || low.contains("hi") || low.contains("ہیلو") -> {
                if (replyCount % 5 == 0) "Wa alaikum assalam Sir, batayein kya plan hai?"
                else "Haan bolo, main sun raha hoon. Kya karna hai?"
            }

            else -> {
                "Samajh gaya: '$rawText'. Step 1 mein mic aur phone control chal raha hai; Step 3 mein poora AI Brain jor denge."
            }
        }

        addMessage("JARVIS", reply)
        speakOut(reply)
    }

    private fun cycleVoiceProfile(): String {
        when (voiceMode) {
            "JARVIS" -> {
                voiceMode = "FEMALE"
                currentPitch = 1.32f
                currentRate = 1.05f
            }
            "FEMALE" -> {
                voiceMode = "HEAVY"
                currentPitch = 0.72f
                currentRate = 0.94f
            }
            else -> {
                voiceMode = "JARVIS"
                currentPitch = 0.92f
                currentRate = 1.02f
            }
        }
        tts?.setPitch(currentPitch)
        tts?.setSpeechRate(currentRate)
        return "Awaaz change kar di hai, ab yeh $voiceMode tone hai."
    }

    private fun openAppByName(name: String): String {
        if (name.isEmpty()) return "Kis app ka naam kholna hai?"
        val apps = packageManager.getInstalledApplications(PackageManager.GET_META_DATA)
        for (app in apps) {
            val label = packageManager.getApplicationLabel(app).toString()
            if (label.lowercase(Locale.ROOT).contains(name)) {
                val launch = packageManager.getLaunchIntentForPackage(app.packageName)
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(launch)
                    return "$label open kar diya."
                }
            }
        }
        return "$name mobile mein nahi mila."
    }

    private fun setTorch(on: Boolean) {
        try {
            val cm = getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val id = cm.cameraIdList.firstOrNull() ?: return
            cm.setTorchMode(id, on)
        } catch (_: Exception) {
        }
    }

    private fun speakOut(text: String) {
        if (!isTtsReady) return
        speechRecognizer?.stopListening()
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "JARVIS_MSG")
    }

    private fun addMessage(sender: String, text: String) {
        val bubble = TextView(this).apply {
            this.text = if (sender == "JARVIS") text else "You: $text"
            setTextColor(Color.WHITE)
            textSize = 15f
            setPadding(28, 20, 28, 20)
            background = if (sender == "JARVIS") {
                pillDrawable("#0B2034", "#00F5FF")
            } else {
                pillDrawable("#1D1633", "#7B61FF")
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, 8, 0, 8) }
        }
        chatBox.addView(bubble)
        scrollView.post { scrollView.fullScroll(View.FOCUS_DOWN) }
    }

    override fun onDestroy() {
        isAlwaysListening = false
        speechRecognizer?.destroy()
        tts?.stop()
        tts?.shutdown()
      super.onDestroy()
    }
}
