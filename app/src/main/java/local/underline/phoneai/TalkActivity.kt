package local.underline.phoneai

import android.Manifest
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.text.InputType
import android.util.Base64
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.concurrent.Executors

/**
 * 1.5 — the whole app on one screen, voice first (look from ParticleOrb and Ui).
 *
 * Goals: no switching between screens, talking by voice like with a person, and files and photos can be attached.
 * So: the app opens listening; Claude answers aloud; when the answer
 * ends it listens again (turn-taking); tapping the light or the mic while it speaks stops the voice and listens (barge-in by
 * touch); every job happens here — talk, interpret, camera, attachments, task helper, map, code line — no new screen.
 *
 * Official guides (read 2026-11-29/30):
 *  - SpeechRecognizer reference: createSpeechRecognizer, "the caller MUST invoke destroy()", main thread; RECORD_AUDIO.
 *  - TextToSpeech reference: UtteranceProgressListener onStart/onDone; setAudioAttributes.
 *  - "Manage audio focus", https://developer.android.com/media/optimize/audio-focus — AudioFocusRequest with
 *    AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK for short speech, abandonAudioFocusRequest() when done.
 *  - "Photo picker", https://developer.android.com/training/data-storage/shared/photopicker — PickVisualMedia contract
 *    (no storage permission). Files: "Access documents ... from shared storage" — OpenDocument, no permission.
 *  - Anthropic Vision and PDF support pages (Talk.kt) for what is sent.
 *  - Reduced motion: ParticleOrb stops moving when the system turns animations off.
 * 2.4: voice barge-in while the phone speaks is tried with our own echo-cancelled recorder (BargeIn.kt) on phones that
 * report an echo canceller; before 2.4 it was NOT done because the recognizer would hear the phone's own
 * voice; touch stops it instead. Not verified on the Fold7.
 */
class TalkActivity : ComponentActivity() {
    private lateinit var orb: ParticleOrb
    private lateinit var caption: TextView
    private lateinit var captionScroll: ScrollView
    private lateinit var chips: LinearLayout
    private lateinit var chipsScroll: HorizontalScrollView
    private lateinit var mic: android.widget.ImageButton
    private lateinit var preview: PreviewView
    private lateinit var actionRow: LinearLayout

    /** 2.2: live signals for the particle layer (see Signals.kt). */
    val signals = Signals()
    private val barge = BargeIn()
    /** Signals may arrive on the speech threads; the light is changed on the screen thread. */
    private val orbSignals = Signals.Listener { s -> if (::orb.isInitialized) orb.post { orb.onSignals(s) } }
    private var pcm16 = true

    /** 3.1: state and work that survive fold/unfold (TalkModel). */
    private val model by lazy { androidx.lifecycle.ViewModelProvider(this)[TalkModel::class.java] }
    private val said get() = model.said
    private val pending get() = model.pending
    /** Run on the screen thread with the current screen (a re-made one after fold/unfold). */
    private fun ui(block: TalkActivity.() -> Unit) = model.post(block)
    private var state = Talk.State.IDLE
    // LightWords: the app is about to speak (set before the voice starts), and a line shown but not said aloud.
    private var voiceComing = false
    private var lightNote: String? = null
    private lateinit var camButton: android.widget.ImageButton
    // The things to try on the resting screen, and "the next sentence is the place" after Suggest.WHERE.
    private lateinit var suggestRow: android.view.ViewGroup
    private var placeNext = false
    private var captionsOn = false
    private var autoListen = true
    private var interpretTo: Lang?
        get() = model.interpretTo
        set(v) { model.interpretTo = v }
    private var otherTurn: Boolean
        get() = model.otherTurn
        set(v) { model.otherTurn = v }
    private var capture: ImageCapture? = null
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var focus: AudioFocusRequest? = null
    private val worker get() = model.worker

    private val askMic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) listen() else say("마이크 없이도 아래 칸에 글로 쓸 수 있어요.", speakIt = false)
    }
    private val askCamera = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) cameraOn() else say("카메라를 쓰지 않기로 했어요.", speakIt = false)
    }
    private val pickPhoto = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { u -> u?.let { attach(it) } }
    private val pickFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { u -> u?.let { attach(it) } }
    private val pickTasks = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { us -> if (us.isNotEmpty()) tasks(us) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(this)
        // 3.9 부엉이 곁에: the screen is visible now, so the service may start (the boot receiver starts it after a restart).
        if (GuardService.isOn(this)) GuardService.start(this)
        worker.execute { elevenKey = try { ElevenVoice.box(applicationContext).load() != null } catch (e: Throwable) { false }; ui { voiceHintOnce() } }
        captionsOn = savedInstanceState?.getBoolean(K_CAP)
            ?: (getSystemService(android.view.accessibility.CaptioningManager::class.java)?.isEnabled == true)
        if (said.isEmpty()) savedInstanceState?.getStringArray(K_SAID)?.let { a ->
            val u = savedInstanceState.getBooleanArray(K_USER) ?: BooleanArray(0)
            a.indices.forEach { said += Talk.Said(u.getOrElse(it) { true }, a[it]) }
        }
        // 3.3: a fresh start (the system had closed the app) picks the conversation up again from the sealed store.
        if (said.isEmpty() && savedInstanceState == null) {
            val store = ChatStore(applicationContext)
            worker.execute { val back = store.load(); if (back.isNotEmpty()) ui { if (said.isEmpty()) { said += back; renderCaption() } } }
        }
        signals.reducedMotion = { !android.animation.ValueAnimator.areAnimatorsEnabled() }
        signals.add(orbSignals)   // the light reads the live levels (the assistant's voice lifts the speaking wave)
        build()
        model.attach(this)
        loadRules()
        if (savedInstanceState == null && CrashLog.read(this) != null) { said += Talk.Said(false, "지난번에 앱이 갑자기 꺼졌어요. 더 보기 > 설정 > 기록 > 지난번 꺼진 까닭에서 볼 수 있어요."); renderCaption() }
        // After fold/unfold: show what was waiting to be sent, the interpreting buttons, and the camera again.
        renderChips()
        interpretTo?.let { to -> showActions(listOf("상대 차례" to { otherTurn = true; stopVoice(); startListening() }, "통역 끝" to { interpretTo = null; model.turns.clear(); actionRow.visibility = View.GONE })) }
        if (model.cameraWasOn && ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) cameraOn()
        tts = TextToSpeech(this) { s ->
            ttsReady = s == TextToSpeech.SUCCESS && (tts?.setLanguage(Locale.KOREAN) ?: TextToSpeech.LANG_NOT_SUPPORTED) >= 0
            tts?.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {
                    // 3.7: first sound of an answer → how long since the person stopped speaking (Latency).
                    if (id == "s0") { val end = model.turnEndAt; if (end > 0) { model.turnEndAt = 0; Latency.record(applicationContext, android.os.SystemClock.elapsedRealtime() - end) } }
                    ui { setState(Talk.State.SPEAKING) }
                }
                override fun onDone(id: String?) { if (id == LAST) ui { spoke() } }
                // Each word about to be spoken lifts the wave; called only if the engine sends timing, from any thread.
                override fun onRangeStart(id: String?, start: Int, end: Int, frame: Int) { orb.post { orb.pulse() } }
                override fun onBeginSynthesis(id: String?, sampleRateInHz: Int, audioFormat: Int, channelCount: Int) {
                    pcm16 = audioFormat == android.media.AudioFormat.ENCODING_PCM_16BIT
                }
                override fun onAudioAvailable(id: String?, audio: ByteArray?) { if (audio != null) signals.speak(audio, pcm16) }
                @Deprecated("Deprecated in Java") override fun onError(id: String?) { ui { spoke() } }
            })
        }
        errandIntent(intent)
        // Opens listening right away, once, not again after fold/unfold.
        if (savedInstanceState == null && intent?.action != GuardService.ACT_LIVE && intent?.action != GuardService.ACT_ANSWER) orb.post {
            // Past 80 % of the month's cap, say so once before listening.
            if (Meter(this).level() >= 1) { said += Talk.Said(false, Meter(this).line()); renderCaption() }
            startListening()
        }
    }

    // ---------------- screen ----------------

    private lateinit var typeRow: LinearLayout
    private lateinit var typeBox: EditText

    private fun build() {
        orb = ParticleOrb(this).apply {
            // Name and state ("인공지능, 듣는 중"), announced as they change while the phone is silent
            // (polite live region, LightWords), and what a double tap does now ("말하기", "보내기", ...).
            contentDescription = LightWords.describe(Talk.State.IDLE)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            Ui.clickLabel(this) { LightWords.action(state) }
            onShown = { describeLight() }
            isClickable = true
            setOnClickListener { gather(); micPressed() }   // the beads come to the finger, then the next shape
            // 3.4 (Tier 2 Context_Menus: "accessible by typical mouse and trackpad right-click"): right-click opens 더 보기.
            setOnContextClickListener { more(); true }
            // 2.2: where the finger touched (barge-in point) for the particle layer. Read by the light itself (no touch
            // listener over the click, so the click and its accessibility action stay as they are).
            onTouchDown = { x, y -> signals.touch(x, y) }
        }
        preview = PreviewView(this).apply { visibility = View.GONE; contentDescription = "카메라 미리 보기" }
        caption = Ui.body(this).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            getSharedPreferences("voice", MODE_PRIVATE).getFloat("caption_sp", 0f).takeIf { it > 0f }?.let { setTextSize(TypedValue.COMPLEX_UNIT_SP, it) }
        }
        captionScroll = ScrollView(this).apply { addView(caption); visibility = if (captionsOn) View.VISIBLE else View.GONE }
        chips = Ui.rowOf(this)
        chipsScroll = HorizontalScrollView(this).apply { addView(chips); visibility = View.GONE }
        actionRow = Ui.rowOf(this).apply { visibility = View.GONE }
        typeBox = EditText(this).apply {
            // Body large. A text field is named by its hint (Android "Principles for improving app accessibility
            // (Views)", editable elements: "you can use the android:hint attribute"), not a content description, which
            // TalkBack would read instead of what the person typed.
            hint = "무엇이든 써요"; Ui.type(this, Ui.Type.BODY_LARGE)
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEND
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            maxLines = 4
            setOnEditorActionListener { _, id, _ -> if (id == android.view.inputmethod.EditorInfo.IME_ACTION_SEND) { typeSend(); true } else false }
            setOnKeyListener { _, code, ev ->
                val enter = (code == android.view.KeyEvent.KEYCODE_ENTER || code == android.view.KeyEvent.KEYCODE_NUMPAD_ENTER) && !ev.isShiftPressed
                when {
                    enter && ev.action == android.view.KeyEvent.ACTION_UP -> { typeSend(); true }
                    enter -> true
                    code == android.view.KeyEvent.KEYCODE_ESCAPE && ev.action == android.view.KeyEvent.ACTION_UP -> { typeFold(); true }
                    else -> false
                }
            }
        }
        typeRow = Ui.rowOf(this).apply {
            visibility = View.GONE
            addView(typeBox, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(Ui.button(this@TalkActivity, "보내기") { typeSend() })
        }

        val stage = FrameLayout(this).apply {
            addView(preview, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(orb, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        // Things to try before the first question (tonal pills, 48dp, label large).
        // The chips wrap onto two lines so all six show at once (a sideways row hid the call, order and booking ones).
        suggestRow = Ui.FlowRow(this, Ui.dp(this, 8), Ui.dp(this, 8)).apply {
            Suggest.CHIPS.forEach { s -> addView(Ui.button(this@TalkActivity, s) { tryThis(s) }) }
        }
        mic = Ui.roundIcon(this, R.drawable.ic_mic, "말하기", true) { micPressed() }.apply {
            // 3.7: long-press = 라이브 대화 on/off (also by saying "라이브 시작/끝"). The menu stays at five rows;
            // a proper live button is still to be designed. The long-press is named for TalkBack too.
            setOnLongClickListener { if (model.live) stopLive() else startLive(); true }
            androidx.core.view.ViewCompat.replaceAccessibilityAction(this, androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_LONG_CLICK, "라이브 대화 켜고 끄기", null)
        }
        val bar = Ui.rowOf(this).apply {
            background = Ui.glass(this@TalkActivity)
            val p = Ui.dp(this@TalkActivity, 6); setPadding(p, p, p, p)
            // A toggle says its state ("카메라, 꺼짐"), as the Android principles page does with stateDescription.
            camButton = Ui.roundIcon(this@TalkActivity, R.drawable.ic_camera, "카메라", false) { cameraToggle() }.apply { stateDescription = "꺼짐" }
            addView(camButton)
            addView(Ui.roundIcon(this@TalkActivity, R.drawable.ic_handover, "사진이나 파일 붙이기", false) { attachMenu() })
            addView(View(this@TalkActivity), LinearLayout.LayoutParams(0, 1, 1f))
            addView(Ui.roundIcon(this@TalkActivity, R.drawable.ic_more, "더 보기: 길 찾기, 글로 쓰기, 설정", false) { more() })
            addView(mic)
        }
        val root = Ui.column(this).apply {
            addView(stage, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(captionScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this@TalkActivity, 160)))
            addView(actionRow, Ui.gap(this@TalkActivity))
            addView(chipsScroll, Ui.gap(this@TalkActivity))
            addView(typeRow, Ui.gap(this@TalkActivity))
            addView(suggestRow, Ui.gap(this@TalkActivity))
            addView(bar, Ui.gap(this@TalkActivity))
        }
        Ui.insets(this, root)
        setContentView(root)
        renderCaption()
    }

    /** The light's description and whether its changes are announced now (LightWords: only while the phone is silent). */
    private fun describeLight() {
        val quiet = !LightWords.announce(state, voiceComing)
        // Off first when going quiet, on last when speaking again, so the change itself is announced only when allowed.
        if (quiet) orb.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_NONE
        orb.contentDescription = LightWords.describe(state, orb.shown, lightNote)
        if (!quiet) orb.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }

    private fun setState(s: Talk.State, note: String? = null) {
        state = s
        // 3.7 add-on 3: the phone must not lock mid-conversation. While a conversation is going (listening, thinking, speaking)
        // or live mode is on, the screen stays on; idle again → the phone may sleep as usual. Android "Keep the screen on":
        // FLAG_KEEP_SCREEN_ON on the activity's window, cleared when no longer needed.
        if (Talk.keepAwake(s, model.live)) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // Voice barge-in: listen for a person only while the phone speaks (BargeIn.kt).
        if (s == Talk.State.SPEAKING && bargeOn()) barge.start { ui { if (state == Talk.State.SPEAKING) { hush(); orb.postDelayed({ startListening() }, 150) } } }
        else if (s != Talk.State.SPEAKING) barge.stop()
        signals.phase(when (s) {
            Talk.State.IDLE -> Signals.Phase.IDLE; Talk.State.LISTENING -> Signals.Phase.LISTENING
            Talk.State.THINKING -> Signals.Phase.THINKING; Talk.State.SPEAKING -> Signals.Phase.SPEAKING
        })
        // One shape per state: sphere at rest, ring while listening, whirl while thinking, wave while speaking.
        orb.setMode(when (s) {
            Talk.State.IDLE -> ParticleOrb.Mode.IDLE; Talk.State.LISTENING -> ParticleOrb.Mode.LISTENING
            Talk.State.THINKING -> ParticleOrb.Mode.THINKING; Talk.State.SPEAKING -> ParticleOrb.Mode.SPEAKING
        })
        // The voice button is named by what it does now; the light carries the state (LightWords), so one
        // change is announced once, not by both.
        if (s != Talk.State.SPEAKING) voiceComing = false
        lightNote = note
        mic.contentDescription = LightWords.action(s)
        describeLight()
        mic.setImageResource(if (s == Talk.State.LISTENING) R.drawable.ic_send else R.drawable.ic_mic)
    }

    private fun renderCaption() {
        caption.text = said.takeLast(6).joinToString("\n\n") { (if (it.user) "나 · " else "") + it.text + if (it.note.isEmpty()) "" else " ${it.note}" }
        captionScroll.post { captionScroll.fullScroll(View.FOCUS_DOWN) }
        renderSuggest()
    }

    /** The things to try show only on the resting screen - before the person's first sentence, with no
     *  typing row and no action buttons open. */
    private fun renderSuggest() {
        if (!::suggestRow.isInitialized) return
        val resting = said.none { it.user } && typeRow.visibility != View.VISIBLE && actionRow.visibility != View.VISIBLE
        suggestRow.visibility = if (resting) View.VISIBLE else View.GONE
    }

    /** A tap on a thing to try (or on 길 찾기 in the menu) starts the conversation with that sentence. */
    private fun tryThis(s: String) {
        hush(); autoListen = true
        heard(s)
    }

    /** Adds a line to the conversation and, unless told not to, says it aloud (or shows it if the phone cannot speak). */
    private fun say(text: String, speakIt: Boolean = true, lang: Locale = Locale.KOREAN) {
        said += Talk.Said(false, text)
        renderCaption()
        // A line that is not said aloud reaches a screen reader through the light when captions are hidden
        // (with captions on, the caption's own live region reads it).
        if (!speakIt) { setState(Talk.State.IDLE, note = if (captionsOn) null else text); return }
        speak(Talk.speakable(text), lang)
    }

    // ---------------- voice ----------------

    // 3.7: in live mode voice barge-in is on (still only with a working echo canceller, BargeIn's stricter rule).
    private fun bargeOn() = BargeIn.supported() && (model.live || getSharedPreferences("voice", MODE_PRIVATE).getBoolean("barge", BargeIn.DEFAULT_ON)) &&
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun micPressed() {
        when (state) {
            Talk.State.SPEAKING -> { hush(); startListening() }   // barge-in by touch
            Talk.State.LISTENING -> { recognizer?.stopListening() }
            // 3.1: pressing while thinking cancels; the late answer is dropped, the stream is closed.
            Talk.State.THINKING -> { model.ticket++; recognizer?.cancel(); stopVoice(); autoListen = false; say(ClaudeApi.CANCELLED, speakIt = false) }
            Talk.State.IDLE -> startListening()
        }
    }

    private fun startListening() {
        autoListen = true
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            why(Manifest.permission.RECORD_AUDIO, "마이크를 쓸게요", "말로 묻고 대답하려면 마이크가 필요해요. 듣는 말은 휴대폰의 말 알아듣기로 글이 되고, 그 글만 대답에 써요. 녹음은 남기지 않아요.",
                { askMic.launch(Manifest.permission.RECORD_AUDIO) }) { say("마이크 없이도 더 보기에서 글로 쓸 수 있어요.", speakIt = false) }
            return
        }
        listen()
    }

    /** 3.6: what was heard so far in this turn, while the phone waits to see if the person goes on. */
    private var heardSoFar = ""
    private var extraTries = 0
    private val giveUp = Runnable { recognizer?.cancel(); recognizer?.destroy(); recognizer = null; finishTurn() }

    private fun finishTurn() {
        val t = heardSoFar.trim(); heardSoFar = ""; extraTries = 0
        orb.removeCallbacks(giveUp)
        if (t.isBlank()) { setState(Talk.State.IDLE); return }
        heard(t)
    }

    private fun listen(more: Boolean = false) {
        if (!more) { heardSoFar = ""; extraTries = 0 }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) { captionsOn = true; captionScroll.visibility = View.VISIBLE; say("이 휴대폰에서는 말 알아듣기를 쓸 수 없어요. 더 보기에서 글로 써 주세요.", false); return }
        val lang = if (interpretTo != null && otherTurn) interpretTo!!.tag else "ko-KR"
        recognizer?.destroy()
        val r = SpeechRecognizer.createSpeechRecognizer(this)
        recognizer = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(p: Bundle?) {
                personTalking = false
                setState(Talk.State.LISTENING)
                // Waiting for "more": if the person does not start again soon, the turn is over.
                if (more) orb.postDelayed(giveUp, Talk.Listen.MORE_WAIT_MS)
            }
            override fun onBeginningOfSpeech() { orb.removeCallbacks(giveUp); personTalking = true }
            override fun onRmsChanged(v: Float) { orb.setLevel(v); signals.mic(v) }   // the ring swells with the voice
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() { model.turnEndAt = android.os.SystemClock.elapsedRealtime(); setState(Talk.State.THINKING) }
            override fun onPartialResults(b: Bundle?) {}
            override fun onEvent(t: Int, b: Bundle?) {}
            override fun onError(e: Int) {
                r.destroy(); if (recognizer === r) recognizer = null
                if (more) { finishTurn(); return }   // no more words came: use what was already heard
                // Silence ends the turn-taking loop, so the phone does not keep listening on its own.
                // 3.7 live: silence or a busy recognizer does not end the conversation — listen again.
                if (model.live && e != SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) { setState(Talk.State.IDLE); orb.postDelayed({ if (model.live && state == Talk.State.IDLE) listen() }, if (e == SpeechRecognizer.ERROR_NO_MATCH || e == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) 150L else 800L); return }
                if (e == SpeechRecognizer.ERROR_NO_MATCH || e == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) { autoListen = false; setState(Talk.State.IDLE) }
                else { setState(Talk.State.IDLE); say("말 알아듣기가 멈췄어요. 빛을 누르면 다시 들어요.", speakIt = false) }
            }
            override fun onResults(b: Bundle?) {
                r.destroy(); if (recognizer === r) recognizer = null
                val text = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                heardSoFar = (heardSoFar + " " + text).trim()
                // 3.6: the recognizer stopped, but the words do not sound finished (no sentence ending) → listen a little
                // longer and join the pieces, at most twice (Talk.Listen.maybeMore).
                if (interpretTo == null && extraTries < Talk.Listen.MAX_MORE && Talk.Listen.maybeMore(heardSoFar)) { extraTries++; listen(more = true); return }
                finishTurn()
            }
        })
        // 3.6: so the phone does not cut the person off, wait longer before deciding the person has finished
        // (Talk.Listen; the recognizer may not honour these hints — see there).
        r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, Talk.Listen.COMPLETE_SILENCE_MS)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, Talk.Listen.POSSIBLY_COMPLETE_SILENCE_MS)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, Talk.Listen.MINIMUM_MS))
    }

    // ---------------- 3.9 ElevenLabs voice (ElevenVoice) ----------------

    @Volatile private var elevenKey = false          // a key is in the box (read once on the worker)
    private var elevenAnswer = false                 // the answer being said goes through ElevenLabs

    private val eleven by lazy {
        ElevenVoice(this, object : ElevenVoice.Events {
            override fun started() { ui { voiceComing = true; describeLight(); setState(Talk.State.SPEAKING) } }
            override fun finished(ok: Boolean, rest: List<String>) { ui {
                if (!elevenAnswer) return@ui
                elevenAnswer = false
                if (ok) { spoke(); return@ui }
                // the voice company could not speak (no internet, key, quota…): the phone's voice says what is left
                val t = tts
                if (t == null || !ttsReady || rest.isEmpty()) { spoke(); return@ui }
                speakBegin(t, Locale.KOREAN)
                rest.forEachIndexed { i, p -> t.speak(Talk.speakable(p), TextToSpeech.QUEUE_ADD, null, if (i == rest.lastIndex) LAST else "e$i") }
            } }
        })
    }

    /** 3.9.1: the voice that speaks a Korean answer right now, said plainly. */
    private fun voiceNowLine(): String = when {
        !ElevenVoice.chosen(this) -> "지금 목소리: 휴대폰 목소리(직접 고름)"
        !elevenKey -> "지금 목소리: 휴대폰 목소리(일레븐랩 열쇠 없음)"
        !online() -> "지금 목소리: 휴대폰 목소리(인터넷 없음)"
        else -> "지금 목소리: ${ElevenVoice.voiceName(this)}(일레븐랩)"
    }

    /** 3.9.1: no key yet → say once, plainly, how to get the owl voice (never a silent fallback). */
    private fun voiceHintOnce() {
        val p = getSharedPreferences("voice", MODE_PRIVATE)
        if (elevenKey || !ElevenVoice.chosen(this) || p.getBoolean("eleven_hint_seen", false)) return
        p.edit().putBoolean("eleven_hint_seen", true).apply()
        said += Talk.Said(false, "일레븐랩 열쇠를 넣으면 부엉이 목소리로 말해요(설정 > 목소리와 말투 > 일레븐랩스 열쇠). 그 전에는 휴대폰 목소리예요."); renderCaption()
    }

    private fun stopVoice() { tts?.stop(); if (elevenAnswer) { elevenAnswer = false; eleven.stop() } }

    /** Korean answers go through ElevenLabs when the person chose it, a key and a voice are set, and the internet is there. */
    private fun useEleven(lang: Locale) = lang.language == "ko" && ElevenVoice.chosen(this) && elevenKey && ElevenVoice.voiceId(this) != null && online()

    private fun speak(text: String, lang: Locale) {
        if (useEleven(lang) && text.isNotBlank()) {
            stopVoice(); elevenAnswer = true; eleven.begin(); elevenAnswer = true
            Voices.sentences(Talk.speakable(text)).forEach { eleven.add(it) }
            eleven.end(); return
        }
        val t = tts
        if (t == null || !ttsReady || text.isBlank()) {
            if (!captionsOn) { captionsOn = true; captionScroll.visibility = View.VISIBLE }
            setState(Talk.State.IDLE); return
        }
        voiceComing = true; describeLight()   // no announcement over the app's own voice
        speakBegin(t, lang)
        // 2.1: one sentence at a time with a short breath between (playSilentUtterance), like a person speaking.
        val parts = Voices.sentences(text)
        parts.forEachIndexed { i, p ->
            if (i > 0) t.playSilentUtterance(Voices.SENTENCE_PAUSE_MS, TextToSpeech.QUEUE_ADD, "gap$i")
            t.speak(p, TextToSpeech.QUEUE_ADD, null, if (i == parts.lastIndex) LAST else "s$i")
        }
    }

    /** Language, voice and audio focus for an answer, and stop whatever was being said. */
    private fun speakBegin(t: TextToSpeech, lang: Locale) {
        t.setLanguage(lang)
        voiceFor(lang)?.let { t.voice = it }
        // 3.8: speed and pitch the person (or 총괄 by voice, AppSettings) chose; 1.0 is normal (TextToSpeech.setSpeechRate/setPitch).
        getSharedPreferences("voice", MODE_PRIVATE).let { p -> t.setSpeechRate(p.getFloat("rate", 1f)); t.setPitch(p.getFloat("pitch", 1f)) }
        val am = getSystemService(AudioManager::class.java)
        // 3.1 audio focus change: when another app takes the sound (a call, navigation, music), stop.
        // "Manage audio focus", https://developer.android.com/media/optimize/audio-focus: automatic ducking "isn't useful
        // when playing spoken content … the app should pause instead" → setWillPauseWhenDucked(true) with a listener.
        // TextToSpeech cannot pause mid-sentence, so it stops; the words stay in the caption.
        focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setWillPauseWhenDucked(true)
            .setOnAudioFocusChangeListener({ change -> if (change < 0) focusLost() }, android.os.Handler(mainLooper))
            .build().also { am?.requestAudioFocus(it) }
        t.stop()
    }

    /**
     * 3.1 streaming: one sentence as soon as it has arrived (index 0 starts the answer). The turn ends only with
     * [streamEnd], which queues the LAST marker, so listening does not start between sentences.
     */
    private fun streamSay(i: Int, sentence: String) {
        if (i == 0) elevenAnswer = false
        if (i == 0 && useEleven(Locale.KOREAN)) { stopVoice(); eleven.begin(); elevenAnswer = true }
        if (elevenAnswer) { Talk.speakable(sentence).takeIf { it.isNotBlank() }?.let { eleven.add(it) }; return }
        val t = tts ?: return
        if (!ttsReady) return
        val p = Talk.speakable(sentence)
        if (p.isBlank()) return
        if (i == 0) speakBegin(t, Locale.KOREAN) else t.playSilentUtterance(Voices.SENTENCE_PAUSE_MS, TextToSpeech.QUEUE_ADD, "gap$i")
        t.speak(p, TextToSpeech.QUEUE_ADD, null, "s$i")
    }

    private fun streamEnd(spokeAny: Boolean) {
        if (elevenAnswer) { eleven.end(); return }
        val t = tts
        if (t == null || !ttsReady || !spokeAny) {
            if (t == null || !ttsReady) { if (!captionsOn) { captionsOn = true; captionScroll.visibility = View.VISIBLE } }
            setState(Talk.State.IDLE); return
        }
        t.playSilentUtterance(1, TextToSpeech.QUEUE_ADD, LAST)
    }

    private fun voiceList(): List<Pair<Voices.V, android.speech.tts.Voice>> = (try { tts?.voices } catch (e: Exception) { null }).orEmpty().map { v ->
        Voices.V(v.name, v.locale, v.quality, v.latency, v.isNetworkConnectionRequired,
            TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in v.features) to v
    }

    /** The most natural installed voice for the language (or the person's pick). */
    private fun voiceFor(lang: Locale): android.speech.tts.Voice? {
        val all = voiceList()
        val prefs = getSharedPreferences("voice", MODE_PRIVATE)
        val best = Voices.pick(all.map { it.first }, lang, prefs.getBoolean("network", false), prefs.getString("pick_" + lang.language, null))
        return all.firstOrNull { it.first == best }?.second
    }

    private fun chooseVoice() {
        val prefs = getSharedPreferences("voice", MODE_PRIVATE)
        val net = prefs.getBoolean("network", false)
        val list = Voices.ranked(voiceList().map { it.first }, Locale.KOREAN, net)
        val items = (list.map { Voices.label(it) } + (if (net) "인터넷 목소리 끄기" else "인터넷 목소리도 보기 (말할 글이 목소리 회사 서버로 가요)")).toTypedArray()
        AlertDialog.Builder(this).setTitle("목소리 고르기 · 한국어").setItems(items) { _, i ->
            if (i == list.size) { prefs.edit().putBoolean("network", !net).apply(); chooseVoice(); return@setItems }
            prefs.edit().putString("pick_ko", list[i].name).putString("provider", "phone").apply()   // 3.9.1: a picked phone voice is what speaks
            speak("이 목소리로 말할게요. 어떠세요?", Locale.KOREAN)
        }.setNegativeButton("닫기", null).show()
    }

    /**
     * 3.2: the person cut in, or another app took the sound. Stop speaking AND drop the answer that is
     * still streaming in (new ticket), so no later sentence is queued after the stop.
     */
    private fun hush() { model.ticket++; stopVoice(); dropFocus() }

    private fun elevenKeyDialog() = TalkDialogs.secret(this, "일레븐랩스 열쇠", "일레븐랩스 목소리를 쓰는 사용자 본인의 API 열쇠예요. 이 휴대폰 안에만 잠가 두고, 말할 문장만 일레븐랩스로 가요.", "sk_…") { k ->
        worker.execute { val ok = try { ElevenVoice.box(applicationContext).save(k); true } catch (e: Throwable) { false }; elevenKey = ok || elevenKey
            ui { say(if (ok) "일레븐랩스 열쇠를 잠가 뒀어요. 기본은 부엉이 남자 목소리예요. 다른 목소리는 목소리 이름에서 골라요." else "열쇠를 저장하지 못했어요.", speakIt = false) } }
    }

    /** Pick the ElevenLabs voice by its name in the person's own voice list. */
    private fun elevenVoiceDialog() = TalkDialogs.secret(this, "일레븐랩스 목소리", "내 목소리 목록에서 고를 이름이에요(예: 부엉이).", ElevenVoice.voiceName(this) ?: ElevenVoice.OWL_VOICE_NAME, hidden = false) { name ->
        worker.execute {
            val key = try { ElevenVoice.box(applicationContext).load() } catch (e: Throwable) { null }
            val list = key?.let { ElevenVoice.voices(it, name) }
            val v = list?.let { ElevenVoice.pick(it, name) }
            ui {
                when {
                    key == null -> say("먼저 일레븐랩스 열쇠를 넣어 주세요.", speakIt = false)
                    list == null -> say("목소리 목록을 받지 못했어요. 인터넷과 열쇠를 봐 주세요.", speakIt = false)
                    v == null -> say("‘$name’ 목소리를 찾지 못했어요.", speakIt = false)
                    else -> { ElevenVoice.setVoice(this, v.first, v.second)
                        getSharedPreferences("voice", MODE_PRIVATE).edit().putString("provider", "elevenlabs").apply()
                        speak("이제 ${v.second} 목소리로 말할게요.", Locale.KOREAN) }
                }
            }
        }
    }

    private fun focusLost() {
        if (state != Talk.State.SPEAKING) return
        autoListen = false
        hush()
        if (!captionsOn) { captionsOn = true; captionScroll.visibility = View.VISIBLE }
        setState(Talk.State.IDLE)
    }

    private fun dropFocus() { focus?.let { getSystemService(AudioManager::class.java)?.abandonAudioFocusRequest(it) }; focus = null }

    /** The answer finished: give the turn back (listen again) like a person would. */
    private var mapPending: MapRouter.Action? = null

    private fun spoke() {
        mapPending?.let { a -> orb.postDelayed({ if (mapPending === a) { mapPending = null; actionRow.visibility = View.GONE; openMapApp(a) } }, 3000) }
        dropFocus()
        tts?.setLanguage(Locale.KOREAN)
        if (autoListen && !isFinishing) startListening() else setState(Talk.State.IDLE)
    }

    // ---------------- what was said → a job, here ----------------

    private fun heard(raw: String) {
        // 3.9: when the person says they did not call the app, stop any voice, no answer, no bubble, back to waiting.
        if (Owl.dismiss(raw)) { stopVoice(); autoListen = model.live; if (model.live) startListening() else setState(Talk.State.IDLE); return }
        mapPending = null
        said += Talk.Said(true, raw, Talk.note(pending))
        renderCaption()
        // 3.9 별명 부엉이: "부엉아" alone → an answer and listening; "부엉아, 길 찾아 줘" → the request after the name.
        val text = Owl.wake(raw)?.let { rest ->
            if (rest.isEmpty()) {
                if (!hasWindowFocus()) try { startActivity(Intent(this, TalkActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)) } catch (e: Throwable) {}
                // Called by name, the light becomes the owl as it answers.
                showWord(ShapeWords.Pick(Owl.NAME))
                autoListen = true; say("네, ${Owl.NAME} 여기 있어요. 말씀하세요."); return
            }
            if (Owl.nameIsShape(rest)) "${Owl.NAME} $rest" else rest   // "부엉이 모양 보여 줘" asks for the owl shape
        } ?: raw
        // 3.7: "라이브 시작/끝" by voice.
        when (Live.command(text)) {
            Live.Cmd.START -> { if (!model.live) startLive(); return }
            Live.Cmd.STOP -> { if (model.live) stopLive() else say("라이브는 꺼져 있어요."); return }
            null -> {}
        }
        // The voice here is 총괄; 3.9.1: "총괄 찾아 줘" / "총괄 불러 줘" also opens the door page that finds the
        // current coordinator session.
        if (CoordinatorDoor.asks(text)) { openDoor(); return }
        // 3.7 add-on 2: "앱 고쳐 줘 …" → show the exact words, confirm once, then wake the Claude Code task.
        if (FixRoutine.asks(text)) { fixApp(text); return }
        // 3.9: "총괄에게 전해 줘 …" → the same task wake-up path, labelled as a message for 총괄 (one confirm).
        Owl.courier(text)?.let { m -> fixApp(Owl.courierText(m), title = "총괄에게 전할 말", done = "총괄에게 전했어요."); return }
        // After "어디로 갈까요?" the next sentence is the place (or drops it); a way request without a place asks first.
        if (placeNext) {
            placeNext = false
            if (Suggest.dropsIt(text)) { say("알겠어요.", speakIt = true); return }
            mapFor(Suggest.wayTo(text)); return
        }
        if (interpretTo == null && Suggest.asksWhere(text)) { placeNext = true; say(Suggest.WHERE); return }
        interpretTo?.let { to -> if (!text.contains("그만") && !text.contains("통역 끝")) { interpret(text, to); return } else { interpretTo = null; say("통역을 마쳤어요."); return } }
        // 3.8: the light changes shape on request: "고양이 모양 보여 줘", "하트로 바뀌어 봐". A table word is drawn
        // at once, even with no internet; any other word goes to Claude, whose reply carries the shape (ShapeWords).
        ShapeWords.asked(text)?.let { w ->
            if (ShapeWords.emojiFor(w) != null && showWord(ShapeWords.Pick(w))) { say("$w 모양이에요."); return }
            if (!online()) { say("$w 모양은 인터넷이 없어서 아직 그릴 수 없어요."); return }
        }
        // 3.9 call helper: during a call the other side's words come here; "○○에 전화해서 …" starts one.
        if (callGoal != null) { callTurn(text); return }
        CallHelper.parse(text)?.let { callFor(it); return }
        // 3.9: an errand in a real app — order, book, call a ride. An open question from the last
        // errand takes this sentence as its answer.
        errandGoal?.let { g -> errandGoal = null; errand("$g (사용자 답: $text)"); return }
        if (Errand.asks(text)) { errand(text); return }
        // 3.8: "change the voice" — with internet 총괄 changes it by tool (AppSettings); without
        // internet the voice list opens at once.
        if (!online() && Regex("목소리.{0,12}(바꿔|바꾸|골라|고르)").containsMatchIn(text)) { chooseVoice(); return }
        val p = Picker.pick(text)
        when (p.job) {
            Picker.Job.INTERPRET -> if (p.lang != null) {
                interpretTo = p.lang; otherTurn = false
                showActions(listOf("상대 차례" to { otherTurn = true; stopVoice(); startListening() }, "통역 끝" to { interpretTo = null; model.turns.clear(); actionRow.visibility = View.GONE }))
                orb.showShape(Shapes.Kind.PERSON)   // 3.0: talking with another person → the light shows a person
                // 3.9.1: turns now alternate by themselves online and offline, so the start line is shorter.
                say("${p.lang.name} 통역을 시작할게요. 한국어로 말하면 ${Ui.josa(p.lang.name, "으로로")} 옮기고, 이어서 상대 말을 들을게요.")
                offlineStatus(p.lang)
            } else ask(text)
            Picker.Job.CAMERA -> if (capture != null) ask(text) else { cameraToggle(on = true); say("카메라를 켰어요. 궁금한 것을 비추고 다시 물어봐 주세요.") }
            Picker.Job.TASK -> { say("달력 파일이나 메모 파일을 골라 주세요.", speakIt = true); autoListen = false; pickTasks.launch(arrayOf("text/calendar", "text/plain", "text/*")) }
            Picker.Job.MAP -> mapFor(text)
            Picker.Job.CODE -> {
                val line = Modes.queueLine(text, "", Instant.now().truncatedTo(ChronoUnit.SECONDS).toString())
                showActions(listOf("총괄에게 보내기" to { shareLine(line) }))
                say("코드 일감 한 줄을 만들었어요. 아래 단추로 클로드 앱의 총괄 대화에 보내 주세요.")
            }
            Picker.Job.CONTROL -> when {
                // 3.6: honest answers first — what control can do, and what it cannot.
                Control.asksWhatCan(text) -> { say(Control.canSay() + " " + controlStateLine()) }
                Control.cannot(text) != null -> {
                    showActions(listOf("빠른 설정 열기" to { control(Control.Action(Control.Kind.QUICK_SETTINGS)) }))
                    say(Control.cannot(text)!!)
                }
                ControlService.state(this) != ControlService.Companion.State.ON && Control.parse(text)?.kind != Control.Kind.OPEN_APP -> controlHelp()
                MultiStep.looksMulti(text) || Control.parse(text) == null -> planSteps(text)
                else -> control(Control.parse(text)!!)
            }
            else -> ask(text)
        }
    }

    /** 3.1 permission rationale: say why first (TalkDialogs.why). */
    private fun why(perm: String, title: String, reason: String, ask: () -> Unit, no: () -> Unit) {
        autoListen = false
        TalkDialogs.why(this, perm, title, reason, ask, no)
    }

    // ---------------- phone control (2.0) ----------------

    private fun controlStateLine(): String = when (ControlService.state(this)) {
        ControlService.Companion.State.ON -> "지금 조종이 켜져 있어요."
        ControlService.Companion.State.TURNED_ON_NOT_RUNNING -> "설정에서는 켜져 있는데 아직 이어지지 않았어요."
        ControlService.Companion.State.OFF -> "지금은 조종이 꺼져 있어요."
    }

    /** 3.6: control is not running → why, and the way to turn it on, on one card with shortcut buttons (TalkDialogs). */
    private fun controlHelp() {
        autoListen = false
        val st = ControlService.state(this)
        say(controlStateLine() + " 켜는 길을 보여 드릴게요.", speakIt = true)
        TalkDialogs.controlHelp(this, st == ControlService.Companion.State.TURNED_ON_NOT_RUNNING)
    }

    private fun control(a: Control.Action) {
        if (a.kind == Control.Kind.OPEN_APP) { openApp(a); return }
        val svc = ControlService.instance
        if (svc == null) { controlHelp(); return }
        val go = {
            ControlService.log(this, "시킴: " + Control.describe(a))
            say(Control.describe(a) + ".", speakIt = false)
            autoListen = false
            val front = a.kind == Control.Kind.CLICK || a.kind == Control.Kind.SCROLL_DOWN || a.kind == Control.Kind.SCROLL_UP || a.kind == Control.Kind.SCREENSHOT
            if (front) moveTaskToBack(true)
            orb.postDelayed({ val r = svc.run(a, signals); said += Talk.Said(false, r); renderCaption() }, if (front) 700L else 50L)
            Unit
        }
        if (a.sensitive) confirm(a, go) else go()
    }

    // ---------------- multi-step phone control (2.5) ----------------

    private fun planSteps(text: String) {
        if (ControlService.instance == null) { control(Control.Action(Control.Kind.HOME)); return }   // explains how to turn it on
        autoListen = false
        withKey { key, meter ->
            val r = ClaudeApi.post(key, MultiStep.body(text), 60_000)
            if (r.model.isNotEmpty() || r.usage.output > 0) meter.record(r.model.ifEmpty { Router.SONNET_MED.id }, r.usage)
            val plan = if (r.ok) MultiStep.parse(r.text) else MultiStep.Plan(emptyList(), r.text)
            ui {
                if (plan.steps.isEmpty()) { say(plan.ask); return@ui }
                val lines = plan.steps.mapIndexed { i, st -> "${i + 1}. ${MultiStep.say(st)}" + if (st.sensitive) " (확인 필요)" else "" }
                said += Talk.Said(false, lines.joinToString("\n")); renderCaption()
                ControlService.log(this, "계획: " + lines.joinToString(" / "))
                say("${plan.steps.size}단계로 할게요. 순서를 확인해 주세요.", speakIt = true)
                AlertDialog.Builder(this).setTitle("이 순서로 할까요?").setMessage(lines.joinToString("\n"))
                    .setPositiveButton("해 줘") { _, _ -> confirmEach(plan.steps, 0) { runSteps(plan.steps, 0) } }
                    .setNegativeButton("하지 마") { _, _ -> ControlService.log(this, "취소: 계획"); say("하지 않을게요.") }
                    .setCancelable(false).show().let(Ui::m3)
            }
        }
    }

    /** Each money/message/call/delete step gets its own tap, before anything runs (see MultiStep note). */
    private fun confirmEach(steps: List<MultiStep.Step>, i: Int, then: () -> Unit) {
        val j = (i until steps.size).firstOrNull { steps[it].sensitive } ?: return then()
        signals.phase(Signals.Phase.CONFIRM)
        AlertDialog.Builder(this).setTitle("${j + 1}단계를 할까요?").setMessage(MultiStep.say(steps[j]) + "\n돈·문자·전화·지우기가 걸린 단계예요.")
            .setPositiveButton("해 줘") { _, _ -> ControlService.log(this, "확인: " + MultiStep.say(steps[j])); confirmEach(steps, j + 1, then) }
            .setNegativeButton("하지 마") { _, _ -> ControlService.log(this, "취소: " + MultiStep.say(steps[j])); say("하지 않을게요.") }
            .setCancelable(false).show().let(Ui::m3)
    }

    private fun runSteps(steps: List<MultiStep.Step>, i: Int) {
        val svc = ControlService.instance ?: run { say("조종 기능이 꺼졌어요."); return }
        if (i == steps.size) { ControlService.log(this, "끝: 모든 단계"); speak("다 했어요.", Locale.KOREAN); return }
        val st = steps[i]
        signals.phase(Signals.Phase.CONTROL)
        when (st.act) {
            MultiStep.Do.OPEN_APP -> { openApp(Control.Action(Control.Kind.OPEN_APP, st.arg)); if (!isFinishing) Unit }
            MultiStep.Do.TAP -> svc.run(Control.Action(Control.Kind.CLICK, st.arg), signals)
            MultiStep.Do.TYPE -> svc.type(st.arg)
            MultiStep.Do.SCROLL_DOWN -> svc.run(Control.Action(Control.Kind.SCROLL_DOWN), signals)
            MultiStep.Do.SCROLL_UP -> svc.run(Control.Action(Control.Kind.SCROLL_UP), signals)
            MultiStep.Do.BACK -> svc.run(Control.Action(Control.Kind.BACK), signals)
            MultiStep.Do.HOME -> svc.run(Control.Action(Control.Kind.HOME), signals)
        }
        if (i == 0 && st.act != MultiStep.Do.OPEN_APP) moveTaskToBack(true)
        // Check the screen after each step; an unplanned screen stops the run (spoken, since the app may be behind).
        orb.postDelayed({
            if (svc.screenHas(st.expect)) runSteps(steps, i + 1)
            else {
                ControlService.log(this, "멈춤: ${i + 1}단계 뒤 ${Josa.after("‘${st.expect}’", "이가")} 안 보임")
                speak("계획에 없던 화면이 나와서 ${i + 1}단계 뒤에 멈췄어요. 이어서 할 일은 앱으로 돌아와 다시 말해 주세요.", Locale.KOREAN)
            }
        }, 1200L)
    }

    // ---------------- 3.9 errands in real apps (Errand) ----------------

    private var errandGoal: String? = null

    /**
     * One errand: the 총괄 works the apps step by step on the worker thread (Errand.run), shows each step in a notification
     * with 멈춤, and before the last button asks once through a notification ("눌러 줘" / "그만") — the app is behind the other
     * app then, so the notification is the way to reach the person; their tap brings this screen up for a moment and then goes
     * back. No notification permission → it stops at the last step instead of pressing.
     */
    private fun errand(goal: String) {
        val svc = ControlService.instance ?: run { controlHelp(); return }
        autoListen = false
        Companion.errandStop = false
        say("할게요. 단계마다 알림에 보여 드리고, 마지막 결제·주문·예약 단추 앞에서 꼭 물어볼게요.", speakIt = true)
        withKey { key, meter ->
            val nm = getSystemService(android.app.NotificationManager::class.java)
            nm?.createNotificationChannel(android.app.NotificationChannel(ERRAND_CH, "심부름 진행", android.app.NotificationManager.IMPORTANCE_HIGH))
            fun pi(action: String, code: Int) = android.app.PendingIntent.getActivity(this, code,
                Intent(this, TalkActivity::class.java).setAction(action).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)
            fun note(title: String, text: String, ask: Boolean) {
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED && android.os.Build.VERSION.SDK_INT >= 33) return
                val b = androidx.core.app.NotificationCompat.Builder(this, ERRAND_CH).setSmallIcon(R.drawable.ic_control)
                    .setContentTitle(title).setContentText(text).setStyle(androidx.core.app.NotificationCompat.BigTextStyle().bigText(text))
                    .setOnlyAlertOnce(!ask).setOngoing(true).setPriority(androidx.core.app.NotificationCompat.PRIORITY_HIGH)
                if (ask) b.addAction(0, "눌러 줘", pi(ACT_YES, 11)).addAction(0, "그만", pi(ACT_NO, 12))
                else b.addAction(0, "멈춤", pi(ACT_STOP, 13))
                try { nm?.notify(ERRAND_ID, b.build()) } catch (e: SecurityException) {}
            }
            val screen = object : Errand.Screen {
                override fun read() = svc.nodes()
                override fun open(app: String): Boolean {
                    val apps = packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                    val i = Control.matchApp(app, apps.map { it.loadLabel(packageManager).toString() })
                    if (i < 0) return false
                    val ai = apps[i].activityInfo
                    return try { svc.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setClassName(ai.packageName, ai.name)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); Thread.sleep(1800); true } catch (e: Throwable) { false }
                }
                override fun tap(index: Int) = svc.tapAt(index).also { Thread.sleep(1200) }
                override fun type(index: Int, text: String) = svc.typeAt(index, text).also { Thread.sleep(500) }
                override fun scroll(down: Boolean) = svc.scrollOnce(down).also { Thread.sleep(700) }
                override fun back() = svc.backOnce().also { Thread.sleep(900) }
            }
            val brain = object : Errand.Brain {
                override fun next(goal: String, log: List<String>, screen: String): Errand.Step? {
                    val t = ClaudeApi.streamTurn(key, Errand.body(goal, log, screen), {}, 60_000, cancelled = { Companion.errandStop })
                    if (t.reply.model.isNotEmpty() || t.reply.usage.output > 0) meter.record(t.reply.model.ifEmpty { Router.SONNET_MED.id }, t.reply.usage)
                    return Errand.step(t.toolUses.firstOrNull())
                }
            }
            val person = object : Errand.Person {
                override fun progress(line: String, n: Int) { note("총괄이 하는 중 ($n/${Errand.MAX_STEPS})", line, false); ui { said += Talk.Said(false, "· $line"); renderCaption() } }
                override fun confirmFinal(button: String, screen: List<Errand.Node>): Boolean {
                    val words = screen.filter { it.text.isNotBlank() }.take(20).joinToString(" · ") { it.text.take(30) }
                    errandAnswer = null
                    val gate = java.util.concurrent.CountDownLatch(1); errandGate = gate
                    note("마지막 단계: ‘${button.take(20)}’ 누를까요?", words, true)
                    if (ContextCompat.checkSelfPermission(this@TalkActivity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED && android.os.Build.VERSION.SDK_INT >= 33) return false
                    gate.await(120, java.util.concurrent.TimeUnit.SECONDS)
                    val yes = errandAnswer == true
                    ControlService.log(this@TalkActivity, (if (yes) "확인: " else "취소: ") + "심부름 마지막 단계 ‘${button.take(20)}’")
                    if (yes) Thread.sleep(900)   // the person's tap brought this app up; it went back, let the other app settle
                    return yes
                }
                override fun stopped() = Companion.errandStop
                override fun now() = System.currentTimeMillis()
            }
            ui { moveTaskToBack(true) }
            Thread.sleep(600)
            val r = try { Errand.run(goal, screen, brain, person) } catch (e: Throwable) { Errand.Result(false, "심부름을 하다 막혔어요.", 0, emptyList()) }
            try { nm?.cancel(ERRAND_ID) } catch (e: Throwable) {}
            ControlService.log(this, "심부름 끝: " + r.said)
            ui {
                if (!r.done && r.said.endsWith("?")) errandGoal = goal
                speak(r.said, Locale.KOREAN)
            }
        }
    }

    /** The notification buttons of an errand come back here (stop, or the answer to the last step). */
    private fun errandIntent(i: Intent?) {
        when (i?.action) {
            ACT_STOP -> { Companion.errandStop = true; if (::caption.isInitialized) say("멈출게요.", speakIt = false) }
            GuardService.ACT_ANSWER -> {
                // 3.9: the person answered → 총괄's voice reads the line, then the talk goes on (live).
                getSystemService(android.app.NotificationManager::class.java)?.cancel(GuardService.RING_ID)
                val line = i.getStringExtra(GuardService.EXTRA_LINE).orEmpty()
                val go = { if (line.isNotBlank()) { autoListen = true; say(line) }; if (!model.live) startLive() }
                if (::caption.isInitialized) go() else orb.post { go() }
            }
            GuardService.ACT_LIVE -> { if (::caption.isInitialized) { if (!model.live) startLive() } else orb.post { if (!model.live) startLive() } }
            ACT_CALL_GO -> { if (::caption.isInitialized) callStart() }
            ACT_CALL_MINE -> { stopVoice(); callGoal = null; autoListen = false; speakerOn(false)
                try { getSystemService(android.app.NotificationManager::class.java)?.cancel(CALL_ID) } catch (e: Throwable) {}
                if (::caption.isInitialized) say("이제 직접 말씀하세요. 저는 멈췄어요.", speakIt = false) }
            ACT_CALL_END -> { stopVoice(); if (::caption.isInitialized) callEnd(hang = true) }
            ACT_YES, ACT_NO -> { errandAnswer = i.action == ACT_YES; errandGate?.countDown(); if (i.action == ACT_YES) moveTaskToBack(true) }
            else -> return
        }
    }

    // ---------------- 3.9 call helper (CallHelper) ----------------

    private var callGoal: String? = null
    private val callTurns = mutableListOf<Pair<Boolean, String>>()

    private fun callFor(a: CallHelper.Ask) {
        autoListen = false
        val number = a.number ?: a.who?.let { contactNumber(it) }
        if (number == null) { say(if (a.who != null) "${a.who} 번호를 찾지 못했어요. 번호로 말해 주세요. 연락처 읽기 권한이 꺼져 있을 수도 있어요." else "어디로 걸지 번호를 말해 주세요."); return }
        signals.phase(Signals.Phase.CONFIRM)
        say("전화를 걸기 전에 한 번 확인할게요.", speakIt = true)
        AlertDialog.Builder(this).setTitle("이 번호로 걸까요?")
            .setMessage("${a.who ?: ""} $number\n할 말: ${a.goal}\n\n상대가 받으면 알림의 ‘상대가 받았어요’를 눌러 주세요. 제가 먼저 인공지능 비서라고 밝히고 말할게요. 녹음은 하지 않아요. 언제든 ‘제가 받을게요’나 ‘끊기’를 누르면 돼요.")
            .setPositiveButton("걸기") { _, _ ->
                ControlService.log(this, "확인: 통화 도우미 $number")
                callGoal = a.goal; callTurns.clear()
                callNote("통화 도우미 · ${a.who ?: number}", "상대가 받으면 ‘상대가 받았어요’를 눌러 주세요.", started = false)
                val can = ContextCompat.checkSelfPermission(this, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
                try { startActivity(Intent(if (can) Intent.ACTION_CALL else Intent.ACTION_DIAL, Uri.parse("tel:$number"))) }
                catch (e: Throwable) { callGoal = null; say("전화를 걸지 못했어요.") }
            }
            .setNegativeButton("하지 마") { _, _ -> say("걸지 않을게요.") }
            .setCancelable(false).show().let(Ui::m3)
    }

    private fun contactNumber(name: String): String? = try {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) null
        else contentResolver.query(android.provider.ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(android.provider.ContactsContract.CommonDataKinds.Phone.NUMBER),
            "${android.provider.ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?", arrayOf("%$name%"), null)?.use { c ->
            if (c.moveToFirst()) c.getString(0)?.filter { it.isDigit() || it == '+' } else null
        }
    } catch (e: Throwable) { null }

    private fun callNote(title: String, text: String, started: Boolean) {
        if (android.os.Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = getSystemService(android.app.NotificationManager::class.java) ?: return
        nm.createNotificationChannel(android.app.NotificationChannel(ERRAND_CH, "심부름 진행", android.app.NotificationManager.IMPORTANCE_HIGH))
        fun pi(action: String, code: Int) = android.app.PendingIntent.getActivity(this, code,
            Intent(this, TalkActivity::class.java).setAction(action).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)
        val b = androidx.core.app.NotificationCompat.Builder(this, ERRAND_CH).setSmallIcon(R.drawable.ic_call)
            .setContentTitle(title).setContentText(text).setOngoing(true).setPriority(androidx.core.app.NotificationCompat.PRIORITY_HIGH)
        if (!started) b.addAction(0, "상대가 받았어요", pi(ACT_CALL_GO, 21))
        b.addAction(0, "제가 받을게요", pi(ACT_CALL_MINE, 22)).addAction(0, "끊기", pi(ACT_CALL_END, 23))
        try { nm.notify(CALL_ID, b.build()) } catch (e: SecurityException) {}
    }

    private fun speakerOn(on: Boolean) = try {
        val am = getSystemService(AudioManager::class.java)
        if (on) am?.availableCommunicationDevices?.firstOrNull { it.type == android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }?.let { am.setCommunicationDevice(it) }
        else am?.clearCommunicationDevice()
        Unit
    } catch (e: Throwable) {}

    /** The other side answered: say who we are, then the first line. */
    private fun callStart() {
        val goal = callGoal ?: return
        speakerOn(true)
        callNote("통화 도우미 · 말하는 중", "제가 받을게요 / 끊기", started = true)
        val hello = CallHelper.disclose()
        callTurns += false to hello
        said += Talk.Said(false, "📞 $hello"); renderCaption()
        autoListen = true
        callTurn(null, first = hello)   // the greeting and the first line are said together (a new speak would cut the greeting)
    }

    /** One turn: what the other side said (null = nothing yet) → the next short line, checked, said over the speaker. */
    private fun callTurn(heardText: String?, first: String? = null) {
        val goal = callGoal ?: return
        heardText?.let { callTurns += true to it; said[said.lastIndex] = Talk.Said(false, "상대 · $it"); renderCaption() }
        worker.execute {
            val key = try { KeyBox(this).load() } catch (e: Exception) { null } ?: run { ui { say("클로드 열쇠가 없어서 말할 수 없어요. 직접 말씀해 주세요.") }; return@execute }
            val r = ClaudeApi.post(key, CallHelper.body(goal, callTurns.toList()), 30_000)
            if (r.model.isNotEmpty() || r.usage.output > 0) Meter(this).record(r.model.ifEmpty { Router.SONNET_MED.id }, r.usage)
            ui {
                if (callGoal == null) return@ui
                if (!r.ok) { if (first != null) speak(first, Locale.KOREAN); say("말을 만들지 못했어요. 직접 말씀해 주세요.", speakIt = false); return@ui }
                val line = CallHelper.guard(r.text)
                callTurns += false to line
                said += Talk.Said(false, "📞 $line"); renderCaption()
                autoListen = !CallHelper.ends(r.text)
                speak(if (first != null) "$first $line" else line, Locale.KOREAN)
                if (CallHelper.ends(r.text)) orb.postDelayed({ callEnd(hang = true) }, 4000)
            }
        }
    }

    private fun callEnd(hang: Boolean) {
        if (callGoal == null && !hang) return
        callGoal = null; autoListen = false
        speakerOn(false)
        try { getSystemService(android.app.NotificationManager::class.java)?.cancel(CALL_ID) } catch (e: Throwable) {}
        if (hang) {
            val ok = try {
                ContextCompat.checkSelfPermission(this, Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED &&
                    @Suppress("DEPRECATION") (getSystemService(android.telecom.TelecomManager::class.java)?.endCall() == true)
            } catch (e: Throwable) { false }
            say(if (ok) "통화를 끊었어요." else "통화 화면에서 끊어 주세요.", speakIt = false)
        }
        ControlService.log(this, "통화 도우미 끝")
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); errandIntent(intent) }

    /** Money, messages, calls: one tap to confirm, every time. */
    private fun confirm(a: Control.Action, go: () -> Unit) {
        autoListen = false
        signals.phase(Signals.Phase.CONFIRM)
        say("돈이나 문자, 전화가 걸린 일이라 한 번 확인할게요. ${Control.describe(a)}. 맞으면 해 줘를 눌러 주세요.")
        AlertDialog.Builder(this).setTitle("이대로 할까요?").setMessage(Control.describe(a))
            .setPositiveButton("해 줘") { _, _ -> go() }
            .setNegativeButton("하지 마") { _, _ -> ControlService.log(this, "취소: " + Control.describe(a)); say("하지 않을게요.") }
            .setCancelable(false).show().let(Ui::m3)
    }

    private fun openApp(a: Control.Action) {
        val pm = packageManager
        val apps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        val i = Control.matchApp(a.arg, apps.map { it.loadLabel(pm).toString() })
        if (i < 0) { say("${a.arg} 앱을 찾지 못했어요."); return }
        val ai = apps[i].activityInfo
        val go = {
            ControlService.log(this, Control.describe(a) + " → ${apps[i].loadLabel(pm)}")
            autoListen = false
            startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setClassName(ai.packageName, ai.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            Unit
        }
        if (a.sensitive) confirm(a, go) else go()
    }

    private fun showActions(acts: List<Pair<String, () -> Unit>>) {
        actionRow.removeAllViews()
        acts.forEach { (l, f) -> actionRow.addView(Ui.button(this, l) { f() }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = Ui.dp(this@TalkActivity, 8) }) }
        actionRow.visibility = View.VISIBLE
        renderSuggest()
    }

    private fun withKey(job: (String, Meter) -> Unit) {
        setState(Talk.State.THINKING)
        orb.showIcon(R.drawable.ic_ask)          // what is being done, then the thinking whirl
        worker.execute {
            val key = try { KeyBox(this).load() } catch (e: Exception) { null }
            val meter = Meter(this)
            when {
                key == null -> ui { say("아직 클로드 열쇠가 없어요. 더 보기에서 설정을 눌러 넣어 주세요."); autoListen = false }
                meter.level() == 2 -> ui { say("이번 달 열쇠 요금 한도에 닿았어요. 더 보기의 사용량에서 한도를 올리면 다시 돼요."); autoListen = false }
                else -> job(key, meter)
            }
        }
    }

    /** A spoken question (with any attachments and, when the camera is on, the current frame). */
    private fun ask(text: String, hidden: Boolean = false) {
        val atts = pending.toList()
        pending.clear(); renderChips()
        // hidden: the app itself asks (live scene change) — no line of the person's to drop from the history.
        val history = if (hidden) said.toList() else said.dropLast(1)
        val cam = capture
        val mine = model.ticket
        fun gone() = model.ticket != mine
        withKey { key, meter ->
            val all = atts.toMutableList()
            // 3.7 add-on (Claude docs "reduce latency": "Pre-resizing is recommended for lower latency"): in live mode the
            // camera frame goes small (Talk.Live.FRAME_EDGE).
            if (cam != null) frame(cam, if (model.live) Talk.Live.FRAME_EDGE else ClaudeVision.LONG_EDGE)?.let { all += Talk.Attachment("카메라 장면", Talk.Attachment.Kind.IMAGE, it) }
            val route = Talk.choose(text, all.isNotEmpty(), history.sumOf { it.text.length })
            // Live without the coordinator's rules → the fastest model (Talk.Live.pick); with the rules → the usual choice.
            val choice = Talk.Live.pick(model.live, Coordinator.token(this) != null, checkNotNull(route.choice))
            // 3.1: the answer streams in (Anthropic "Streaming Messages"); each whole sentence is read out as it arrives,
            // and the caption grows with the text, so the person hears the start long before the end is written.
            val cut = Stream.Sentences()
            var n = 0
            var shown = false
            val live = StringBuilder()
            fun line(s: String) = ui {
                if (gone()) return@ui
                if (!shown) { said += Talk.Said(false, s); shown = true } else said[said.lastIndex] = Talk.Said(false, s)
                renderCaption()
            }
            // 3.7: the coordinator inside — with the person's GitHub read key, the workspace rule files go into the system
            // prompt (read once per conversation, cached) and Claude may read more files with read_file (Coordinator).
            val gh = Coordinator.token(this)
            var rules = model.rules
            if (gh != null && rules == null) {
                rules = try { Coordinator.load(gh) } catch (e: Throwable) { null }
                model.rules = rules
                rules?.let { Coordinator.readLine(it) }?.let { l -> ui { said += Talk.Said(false, l); renderCaption() } }
            }
            // 3.7.2: 총괄 identity always (Coordinator.system(null) without the key); after the persona so tone settings cannot
            // replace who the app is.
            val system = Persona.system(Talk.SYSTEM, Persona.load(this)) + Coordinator.system(rules) + (if (model.live) Talk.LIVE else "") + ShapeWords.PROMPT + AppSettings.PROMPT + FileTools.PROMPT + CalendarTool.PROMPT +
                Perms.prompt(android.os.Build.VERSION.SDK_INT) { PermState.on(this, it) } + Talk.memory(history)
            // 3.8: settings by voice always (AppSettings); the workspace reader only with the GitHub key and rules read.
            val tools = AppSettings.tools().also { t -> t.put(CalendarTool.tool()) }.also { t -> FileTools.tools().let { f -> for (i in 0 until f.length()) t.put(f.get(i)) } }.also { t -> if (gh != null && rules?.read?.isNotEmpty() == true) Coordinator.tools().let { c -> for (i in 0 until c.length()) t.put(c.get(i)) } }
            val changed = mutableListOf<String>()
            val after = mutableListOf<org.json.JSONObject>()
            var round = 0
            var turn: ClaudeApi.Turn
            var fed = ""                                   // 3.8: the visible text already given to the voice (hidden shape tag cut)
            while (true) {
                val body = Talk.body(history, text, all, choice, route.cache, system, tools, after)
                turn = ClaudeApi.streamTurn(key, body, { piece ->
                    live.append(piece)
                    val vis = ShapeWords.Tag.strip(live.toString())
                    line(vis)
                    if (vis.startsWith(fed) && vis.length > fed.length) {
                        val add = vis.substring(fed.length); fed = vis
                        cut.push(add).forEach { s -> val i = n++; ui { if (!gone()) streamSay(i, s) } }
                    }
                }, 120_000, cancelled = ::gone)
                val tr = turn.reply
                if (tr.model.isNotEmpty() || tr.usage.output > 0) meter.record(tr.model.ifEmpty { choice.id }, tr.usage)
                // A tool turn: send the assistant's content back unchanged, then every tool_result in one user message.
                if (turn.stop == "tool_use" && turn.toolUses.isNotEmpty() && round < MAX_TOOL_ROUNDS && !gone()) {
                    after += org.json.JSONObject().put("role", "assistant").put("content", turn.content)
                    after += toolResults(gh, turn.toolUses, changed)
                    round++
                    if (live.isNotEmpty() && !live.endsWith(" ")) live.append(" ")
                    continue
                }
                break
            }
            val full = ShapeWords.Tag.strip(live.toString()).trim()
            val shape = ShapeWords.Tag.parse(live.toString())
            val r = if (turn.reply.ok && full.isNotEmpty()) turn.reply.copy(text = full)
                else if (turn.reply.ok) turn.reply.copy(ok = false, text = "파일을 읽다가 대답을 끝내지 못했어요. 다시 물어봐 주세요.") else turn.reply
            val rest = cut.rest()
            val spokeAny = n > 0 || rest.isNotEmpty()
            ui {
                if (gone()) return@ui
                if (!r.ok) {
                    // An error before any text: say the reason. After some text: keep what was said and add the reason.
                    if (!shown) { say(r.text); return@ui }
                    said += Talk.Said(false, r.text); renderCaption()
                    if (rest.isNotEmpty()) streamSay(n, rest)
                    streamSay(n + 1, r.text); streamEnd(true); return@ui
                }
                if (shown) said[said.lastIndex] = Talk.Said(false, r.text) else said += Talk.Said(false, r.text)
                renderCaption()
                shape?.let { showWord(it) }
                if (rest.isNotEmpty()) streamSay(n, rest)
                streamEnd(spokeAny)
            }
        }
    }

    /**
     * 3.8: one user message with every tool_result of a turn, in order: settings tools here (AppSettings, through [settingsStore]),
     * read_file through Coordinator with the GitHub key. Runs on the worker thread.
     */
    private fun toolResults(gh: String?, uses: List<org.json.JSONObject>, changed: MutableList<String>): org.json.JSONObject {
        val content = org.json.JSONArray()
        for (u in uses) {
            val name = u.optString("name")
            content.put(when {
                AppSettings.isMine(name) -> AppSettings.result(u, settingsStore, changed)
                name == "read_calendar" -> CalendarTool.result(u.optString("id"),
                    ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED,
                    calendarEvents(CalendarTool.days(u.optJSONObject("input"))))
                name in FileTools.NAMES -> try { files.result(u) } catch (e: Throwable) {
                    org.json.JSONObject().put("type", "tool_result").put("tool_use_id", u.optString("id")).put("content", "파일 일을 하다 막혔어요").put("is_error", true) }
                name == "read_file" && gh != null -> Coordinator.results(gh, listOf(u)).getJSONArray("content").getJSONObject(0)
                else -> org.json.JSONObject().put("type", "tool_result").put("tool_use_id", u.optString("id")).put("content", "이 도구는 지금 쓸 수 없어요").put("is_error", true)
            })
        }
        return org.json.JSONObject().put("role", "user").put("content", content)
    }

    /** 3.9: the phone's calendar, read-only (CalendarContract.Instances), the next [days] days; null if it cannot be read. */
    private fun calendarEvents(days: Int): List<CalendarTool.Event>? = try {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) null
        else {
            val now = System.currentTimeMillis()
            val uri = android.provider.CalendarContract.Instances.CONTENT_URI.buildUpon()
                .also { android.content.ContentUris.appendId(it, now); android.content.ContentUris.appendId(it, now + days * 86_400_000L) }.build()
            val cols = arrayOf(android.provider.CalendarContract.Instances.TITLE, android.provider.CalendarContract.Instances.BEGIN,
                android.provider.CalendarContract.Instances.END, android.provider.CalendarContract.Instances.ALL_DAY, android.provider.CalendarContract.Instances.EVENT_LOCATION)
            contentResolver.query(uri, cols, null, null, android.provider.CalendarContract.Instances.BEGIN + " ASC")?.use { c ->
                val out = ArrayList<CalendarTool.Event>()
                while (c.moveToNext() && out.size < CalendarTool.MAX_EVENTS)
                    out += CalendarTool.Event(c.getString(0).orEmpty(), c.getLong(1), c.getLong(2), c.getInt(3) == 1, c.getString(4).orEmpty())
                out
            }
        }
    } catch (e: Throwable) { null }

    /** Runs [f] on the screen thread and waits for it (at most [secs] s); the tool runner lives on the worker thread. */
    private fun <T> onUi(secs: Long = 5, f: () -> T): T? {
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) return f()
        var out: T? = null
        val done = java.util.concurrent.CountDownLatch(1)
        ui { try { out = f() } finally { done.countDown() } }
        done.await(secs, java.util.concurrent.TimeUnit.SECONDS)
        return out
    }

    /** 3.8: the phone's shared storage as 총괄's file manager (FileTools). */
    private val files by lazy {
        FileTools(android.os.Environment.getExternalStorageDirectory(), object : FileTools.Ops {
            override fun allowed() = android.os.Environment.isExternalStorageManager()
            override fun confirm(question: String) = settingsStore.confirm(question)
            private fun uri(f: java.io.File) = androidx.core.content.FileProvider.getUriForFile(this@TalkActivity, "$packageName.files", f)
            private fun type(f: java.io.File) = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase()) ?: "*/*"
            override fun open(f: java.io.File): String? = onUi {
                try { startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri(f), type(f)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)); null }
                catch (e: Throwable) { "이 파일을 여는 앱이 없어요" }
            } ?: "열다가 시간이 다 됐어요"
            override fun share(f: java.io.File): String? = onUi {
                try { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(type(f)).putExtra(Intent.EXTRA_STREAM, uri(f)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null)); null }
                catch (e: Throwable) { "나누기 창을 열지 못했어요" }
            } ?: "열다가 시간이 다 됐어요"
            override fun image(f: java.io.File): org.json.JSONObject? = try {
                val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                android.graphics.BitmapFactory.decodeFile(f.path, o)
                var sample = 1; while (maxOf(o.outWidth, o.outHeight) / (sample * 2) >= ClaudeVision.LONG_EDGE) sample *= 2
                val b = android.graphics.BitmapFactory.decodeFile(f.path, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
                val k = minOf(1.0, ClaudeVision.LONG_EDGE.toDouble() / maxOf(b.width, b.height))
                val s = if (k < 1.0) android.graphics.Bitmap.createScaledBitmap(b, (b.width * k).toInt(), (b.height * k).toInt(), true) else b
                val out = java.io.ByteArrayOutputStream(); s.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, out)
                org.json.JSONObject().put("type", "image").put("source", org.json.JSONObject().put("type", "base64").put("media_type", "image/jpeg")
                    .put("data", android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP)))
            } catch (e: Throwable) { null }
        })
    }

    /** 3.8: where 총괄's set_setting lands — the same preferences the settings screens use, applied at once. */
    private val settingsStore = object : AppSettings.Store {
        private fun voice() = getSharedPreferences("voice", MODE_PRIVATE)
        override fun voices(): List<String> = onUi { voiceList().map { it.first }.filter { it.locale.language == "ko" }.map { it.name } }.orEmpty()
        override fun get(key: String): String = onUi { getNow(key) }.orEmpty()
        private fun getNow(key: String): String = when (key) {
            "voice" -> voice().getString("pick_ko", null) ?: (voiceFor(Locale.KOREAN)?.name ?: "")
            "voice_network" -> voice().getBoolean("network", false).toString()
            "speech_rate" -> AppSettings.fmt(voice().getFloat("rate", 1f))
            "pitch" -> AppSettings.fmt(voice().getFloat("pitch", 1f))
            "barge" -> voice().getBoolean("barge", BargeIn.DEFAULT_ON).toString()
            "live" -> model.live.toString()
            "captions" -> captionsOn.toString()
            "caption_size" -> AppSettings.fmt(caption.textSize / resources.displayMetrics.scaledDensity)
            "candour" -> Persona.load(this@TalkActivity).candour.toString()
            "humour" -> Persona.load(this@TalkActivity).humour.toString()
            "length" -> Persona.load(this@TalkActivity).length.toString()
            "discretion" -> Persona.load(this@TalkActivity).discretion.toString()
            "light_shapes" -> voice().getBoolean("shapes", true).toString()
            "guard" -> GuardService.isOn(this@TalkActivity).toString()
            "voice_provider" -> voice().getString("provider", "elevenlabs") ?: "elevenlabs"
            "camera_model" -> Settings.camera(this@TalkActivity).id
            "interpret_model" -> Settings.interpret(this@TalkActivity).id
            "phone_brightness" -> android.provider.Settings.System.getInt(contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS, -1).toString()
            "phone_screen_timeout" -> (android.provider.Settings.System.getInt(contentResolver, android.provider.Settings.System.SCREEN_OFF_TIMEOUT, 0) / 1000).toString()
            "phone_animations" -> AppSettings.fmt(android.provider.Settings.Global.getFloat(contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f))
            else -> ""
        }
        override fun set(key: String, value: String): String? = onUi { setNow(key, value) } ?: "바꾸다가 시간이 다 됐어요"
        private fun setNow(key: String, value: String): String? {
            val b = value == "true"; val f = value.toFloatOrNull() ?: 0f
            when (key) {
                "voice" -> voice().edit().putString("pick_ko", value).apply()
                "voice_network" -> voice().edit().putBoolean("network", b).apply()
                "speech_rate" -> voice().edit().putFloat("rate", f).apply()
                "pitch" -> voice().edit().putFloat("pitch", f).apply()
                "barge" -> { if (!BargeIn.supported()) return "이 휴대폰은 말로 끼어들기가 안 돼요"; voice().edit().putBoolean("barge", b).apply() }
                "live" -> if (b && !model.live) startLive() else if (!b && model.live) stopLive()
                "captions" -> { captionsOn = b; captionScroll.visibility = if (b) View.VISIBLE else View.GONE }
                "caption_size" -> { voice().edit().putFloat("caption_sp", f).apply(); caption.setTextSize(TypedValue.COMPLEX_UNIT_SP, f) }
                "candour", "humour", "length", "discretion" -> {
                    val p = Persona.load(this@TalkActivity); val v = f.toInt()
                    Persona.save(this@TalkActivity, when (key) { "candour" -> p.copy(candour = v); "humour" -> p.copy(humour = v); "length" -> p.copy(length = v); else -> p.copy(discretion = v) })
                }
                "light_shapes" -> voice().edit().putBoolean("shapes", b).apply()
                "guard" -> if (b) { GuardService.setOn(this@TalkActivity, true); if (!GuardService.start(this@TalkActivity)) return "늘 곁에 있기를 켜지 못했어요" } else GuardService.stop(this@TalkActivity)
                "voice_provider" -> {
                    if (value == "elevenlabs" && !elevenKey) return "일레븐랩스는 설정 > 목소리와 말투 > 일레븐랩스 열쇠를 먼저 넣어야 해요"
                    voice().edit().putString("provider", value).apply()
                }
                "camera_model" -> Settings.setCamera(this@TalkActivity, value)
                "interpret_model" -> Settings.setInterpret(this@TalkActivity, value)
                "phone_brightness", "phone_screen_timeout" -> {
                    if (!android.provider.Settings.System.canWrite(this@TalkActivity)) return "휴대폰 설정을 바꾸려면 권한 한눈에서 ‘시스템 설정 바꾸기’를 사용자가 켜야 해요"
                    if (key == "phone_brightness") {
                        android.provider.Settings.System.putInt(contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS_MODE, android.provider.Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                        android.provider.Settings.System.putInt(contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS, f.toInt())
                    } else android.provider.Settings.System.putInt(contentResolver, android.provider.Settings.System.SCREEN_OFF_TIMEOUT, f.toInt() * 1000)
                }
                "phone_animations" -> {
                    if (ContextCompat.checkSelfPermission(this@TalkActivity, "android.permission.WRITE_SECURE_SETTINGS") != PackageManager.PERMISSION_GRANTED)
                        return "휴대폰 움직임 효과는 컴퓨터로만 켤 수 있는 권한이 있어야 해요(권한 한눈에 > 보안 설정 쓰기)"
                    for (k in listOf(android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, android.provider.Settings.Global.TRANSITION_ANIMATION_SCALE, android.provider.Settings.Global.WINDOW_ANIMATION_SCALE))
                        android.provider.Settings.Global.putFloat(contentResolver, k, f)
                }
                else -> return "모르는 설정이에요"
            }
            return null
        }
        override fun confirm(question: String): Boolean {
            if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) return false   // never block the screen thread
            var yes = false
            val done = java.util.concurrent.CountDownLatch(1)
            ui {
                AlertDialog.Builder(this@TalkActivity).setTitle("바꿀까요?").setMessage(question)
                    .setPositiveButton("바꾸기") { _, _ -> yes = true; done.countDown() }
                    .setNegativeButton("그대로") { _, _ -> done.countDown() }
                    .setOnCancelListener { done.countDown() }.show().let(Ui::m3)
            }
            done.await(60, java.util.concurrent.TimeUnit.SECONDS)
            return yes
        }
    }

    /** 3.8: a word → the light's shape (ShapeWords); false when nothing could be drawn (the light stays as it is). */
    private fun showWord(pick: ShapeWords.Pick): Boolean {
        if (!getSharedPreferences("voice", MODE_PRIVATE).getBoolean("shapes", true)) return false
        val words = "${pick.word} 모양"
        ShapeWords.places(pick, orb.points)?.let { return orb.showPlaces(it.xy, it.depth, words) }
        ShapeWords.iconFor(pick.word)?.let { orb.showIcon(it, hold = 1800L, words = words); return true }
        return false
    }

    private fun online(): Boolean {
        val cm = getSystemService(android.net.ConnectivityManager::class.java) ?: return false
        return cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
    }

    /** 3.2: offline interpreting lives in Offline.kt, to keep this file smaller. */
    private val offline by lazy { Offline(this) }

    private fun offlineStatus(to: Lang) {
        val v = voiceList().map { it.first }
        val speakKo = v.any { it.locale.language == "ko" && it.installed && !it.network }.takeIf { ttsReady }
        val speakTo = v.any { it.locale.language == to.locale.language && it.installed && !it.network }.takeIf { ttsReady }
        val show: (String) -> Unit = { line -> ui { said += Talk.Said(false, line); renderCaption(); if (!online()) speak(line, Locale.KOREAN) } }
        try { offline.status(to, speakKo, speakTo, show) } catch (e: Throwable) { show("인터넷 없이 되는 것을 재지 못했어요.") }
    }

    private fun offlineTranslate(text: String, from: Lang, to: Lang) {
        if (!Offline.can(from) || !Offline.can(to)) { say("이 말은 인터넷 없이 번역할 수 없어요."); return }
        setState(Talk.State.THINKING)
        offline.translate(text, from, to, { t -> ui { if (from == Interpreter.KOREAN) otherTurn = true; say(t, lang = to.locale) } }) {
            ui { say("인터넷이 없고 휴대폰 안 번역 꾸러미도 없어요. 와이파이에서 더 보기의 ‘인터넷 없이 통역 준비’를 눌러 주세요.") }
        }
    }

    /**
     * 3.6: before, the pack download asked for Wi-Fi only, so with no Wi-Fi it
     * waited forever with nothing said. Now: no internet → say at once what already works without it and what is missing;
     * mobile data only → ask before using it; on Wi-Fi → download, and say so if it is still going after a while.
     */
    private fun prepareOffline() = try { prepareOfflineInner() } catch (e: Throwable) {
        say("인터넷 없이 통역 준비를 하다 막혔어요. 앱은 그대로 써도 돼요.", speakIt = false)
    }

    private fun prepareOfflineInner() {
        val to = interpretTo ?: Interpreter.OTHERS.first()
        if (!Offline.can(to)) { say("${to.name}는 휴대폰 안 번역 꾸러미가 없어요."); return }
        when (Offline.plan(online(), onWifi())) {
            Offline.Prep.NO_NET -> {
                say("지금 인터넷이 없어서 꾸러미를 받을 수 없어요. 이미 되는 것을 볼게요.", speakIt = false)
                offlineStatus(to)
            }
            Offline.Prep.ASK_DATA -> AlertDialog.Builder(this).setTitle("모바일 데이터로 받을까요?")
                .setMessage("와이파이가 아니에요. ${to.name} 번역 꾸러미를 모바일 데이터로 받으면 요금이 들 수 있어요.")
                .setPositiveButton("받기") { _, _ -> download(to, wifiOnly = false) }
                .setNegativeButton("와이파이에서", null).show().let(Ui::m3)
            Offline.Prep.WIFI -> download(to, wifiOnly = true)
        }
    }

    private fun download(to: Lang, wifiOnly: Boolean) {
        say("${to.name} 번역 꾸러미를 받을게요. 받는 동안 다른 것을 해도 돼요.", speakIt = false)
        var done = false
        offline.prepare(to, wifiOnly) { ok -> done = true; ui { say(if (ok) "${to.name} 꾸러미를 받았어요. 이제 인터넷 없이도 번역해요." else "꾸러미를 받지 못했어요. 인터넷을 보고 다시 해 주세요.") } }
        orb.postDelayed({ if (!done) say("아직 받는 중이에요. 다 되면 알려 드릴게요.", speakIt = false) }, Offline.SLOW_MS)
    }

    private fun onWifi(): Boolean {
        val cm = getSystemService(android.net.ConnectivityManager::class.java) ?: return false
        return cm.getNetworkCapabilities(cm.activeNetwork)?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) == true
    }

    private fun interpret(text: String, to: Lang) {
        val from = if (otherTurn) to else Interpreter.KOREAN
        val target = if (otherTurn) Interpreter.KOREAN else to
        otherTurn = false
        if (!online()) { offlineTranslate(text, from, target); return }
        val mine = model.ticket
        val history = model.turns.toList()
        withKey { key, meter ->
            val choice = Settings.interpret(this)
            // 3.1: the last few turns go along, so "그거" or a name said earlier is translated right.
            val r = ClaudeApi.post(key, Interpreter.body(text, from, target, history, choice), 30_000)
            if (r.model.isNotEmpty() || r.usage.output > 0) meter.record(r.model.ifEmpty { choice.id }, r.usage)
            ui {
                if (model.ticket != mine) return@ui
                if (r.ok) {
                    val out = Interpreter.clean(r.text)
                    model.turns += Turn(from == Interpreter.KOREAN, text, out, choice.id)
                    while (model.turns.size > Interpreter.CONTEXT_TURNS) model.turns.removeAt(0)
                    // 3.9: turns alternate by themselves - after the person's words are
                    // said in the other language, the phone listens in that language for the reply (the button still switches).
                    if (from == Interpreter.KOREAN) otherTurn = true
                    say(out, lang = target.locale)
                } else say(r.text)
            }
        }
    }

    // ---------------- camera, in place ----------------

    private fun cameraToggle(on: Boolean = capture == null) {
        if (!on) { ProcessCameraProvider.getInstance(this).addListener({ ProcessCameraProvider.getInstance(this).get().unbindAll() }, ContextCompat.getMainExecutor(this)); capture = null; preview.visibility = View.GONE; orb.alpha = 1f; camButton.stateDescription = "꺼짐"; return }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            why(Manifest.permission.CAMERA, "카메라를 쓸게요", "물으면 그 순간 한 장만 찍어 클로드에게 보내 판단을 들어요. 사진은 휴대폰에 저장하지 않아요.",
                { askCamera.launch(Manifest.permission.CAMERA) }) { say("카메라를 쓰지 않기로 했어요.", speakIt = false) }
            return
        }
        cameraOn()
    }

    private fun cameraOn() {
        val f = ProcessCameraProvider.getInstance(this)
        f.addListener({
            val p = Preview.Builder().build().also { it.surfaceProvider = preview.surfaceProvider }
            val cap = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
            f.get().unbindAll(); f.get().bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, p, cap)
            capture = cap; preview.visibility = View.VISIBLE; orb.alpha = 0.55f; camButton.stateDescription = "켜짐"
            signals.show(Signals.Shown.CAMERA)
        }, ContextCompat.getMainExecutor(this))
    }

    /** One in-memory frame as JPEG base64 (long edge 1568 px), or null. Blocks the worker thread briefly. */
    private fun frame(cap: ImageCapture, longEdge: Int = ClaudeVision.LONG_EDGE): String? {
        val lock = java.util.concurrent.CountDownLatch(1)
        var out: String? = null
        cap.takePicture(worker2, object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                try {
                    var b = image.toBitmap()
                    val m = Matrix().apply { postRotate(image.imageInfo.rotationDegrees.toFloat()) }
                    b = Bitmap.createBitmap(b, 0, 0, b.width, b.height, m, true)
                    out = jpeg(b, longEdge)
                } finally { image.close(); lock.countDown() }
            }
            override fun onError(e: ImageCaptureException) { lock.countDown() }
        })
        lock.await(5, java.util.concurrent.TimeUnit.SECONDS)
        return out
    }
    private val worker2 = Executors.newSingleThreadExecutor()

    private fun jpeg(src: Bitmap, longEdge: Int = ClaudeVision.LONG_EDGE): String {
        val s = minOf(1f, longEdge.toFloat() / maxOf(src.width, src.height))
        val b = if (s < 1f) Bitmap.createScaledBitmap(src, (src.width * s).toInt(), (src.height * s).toInt(), true) else src
        val bytes = ByteArrayOutputStream().use { o -> b.compress(Bitmap.CompressFormat.JPEG, 85, o); o.toByteArray() }
        return Base64.encodeToString(bytes, Base64.NO_WRAP)
    }

    // ---------------- attachments ----------------

    private fun attachMenu() {
        AlertDialog.Builder(this).setTitle("붙이기")
            .setItems(arrayOf("사진", "파일 (PDF·글)")) { _, i ->
                autoListen = false
                if (i == 0) pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                else pickFile.launch(arrayOf("application/pdf", "text/plain", "image/*"))
            }.setNegativeButton("닫기", null).show()
    }

    private fun nameOf(u: Uri): String = contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst()) it.getString(0) else null } ?: "파일"

    private fun attach(u: Uri) {
        val type = contentResolver.getType(u).orEmpty()
        val name = nameOf(u)
        worker.execute {
            var picture: Bitmap? = null
            val a: Talk.Attachment? = try {
                when {
                    type.startsWith("image/") -> {
                        val bmp = ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, u)) { d, info, _ ->
                            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                            // 3.1: decode straight to the size Claude uses, so a 50-megapixel photo never sits whole in memory.
                            ClaudeVision.fit(info.size.width, info.size.height)?.let { (w, h) -> d.setTargetSize(w, h) }
                        }
                        // A small copy for the light: the beads draw this photo's outline, on the phone only.
                        val k = 160f / maxOf(bmp.width, bmp.height)
                        picture = Bitmap.createScaledBitmap(bmp, maxOf(1, (bmp.width * k).toInt()), maxOf(1, (bmp.height * k).toInt()), true)
                        Talk.Attachment(name, Talk.Attachment.Kind.IMAGE, jpeg(bmp))
                    }
                    type == "application/pdf" -> contentResolver.openInputStream(u)?.use { it.readBytes() }?.let {
                        if (it.size > Talk.MAX_PDF_BYTES) null else Talk.Attachment(name, Talk.Attachment.Kind.PDF, Base64.encodeToString(it, Base64.NO_WRAP)) }
                    else -> contentResolver.openInputStream(u)?.use { it.bufferedReader().readText() }?.let {
                        Talk.Attachment(name, Talk.Attachment.Kind.TEXT, it.take(Talk.MAX_TEXT_CHARS)) }
                }
            } catch (e: Exception) { null }
            ui {
                if (a == null) { say("이 파일은 붙이지 못했어요. 사진, PDF(20MB 이하), 글 파일을 붙일 수 있어요.", speakIt = false); return@ui }
                pending += a; renderChips()
                signals.show(when (a.kind) { Talk.Attachment.Kind.IMAGE -> Signals.Shown.PHOTO; Talk.Attachment.Kind.PDF -> Signals.Shown.PDF; else -> Signals.Shown.TEXT })
                // the attachment is seen as a shape (a photo as its own outline, a file as the attach icon), then the light goes on
                picture?.let { orb.showPicture(it) } ?: orb.showIcon(R.drawable.ic_handover, words = "붙인 파일")
                say("${Ui.josa(a.name, "을를")} 붙였어요. 무엇이 궁금한지 말해 주세요. 보낼 것은 아래에 보여요.", speakIt = true)
                autoListen = true
            }
        }
    }

    /** What will be sent with the next question, shown before sending; tap a chip to take it off. */
    private fun renderChips() {
        chips.removeAllViews()
        pending.forEach { a ->
            chips.addView(Ui.chip(this, (if (a.kind == Talk.Attachment.Kind.IMAGE) "사진 " else "파일 ") + a.name + "  ✕").apply {
                contentDescription = "보낼 것: ${a.name}"
                Ui.clickLabel(this) { "빼기" }   // TalkBack says what a double tap does
                isClickable = true
                setOnClickListener { pending.remove(a); renderChips() }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, 48)).apply { marginEnd = Ui.dp(this@TalkActivity, 8) })
        }
        chipsScroll.visibility = if (pending.isEmpty()) View.GONE else View.VISIBLE
    }

    /** 3.1: spend and an editable cap (TalkDialogs.usage). */
    private fun usageDialog() = TalkDialogs.usage(this) { msg -> say(msg, speakIt = false) }

    // ---------------- task helper, map, code line ----------------

    private fun tasks(us: List<Uri>) {
        worker.execute {
            val files = us.mapNotNull { u -> try { nameOf(u) to (contentResolver.openInputStream(u)?.use { it.bufferedReader().readText() } ?: "") } catch (e: Exception) { null } }
            val zone = ZoneId.systemDefault()
            val rep = TaskCore.collect(files, LocalDate.now(zone), zone)
            val top = rep.suggestions.take(3).joinToString(". ") { it.what }
            ui {
                said += Talk.Said(false, TaskCore.render(rep)); renderCaption()
                speak(if (rep.suggestions.isEmpty()) "제안할 할 일을 찾지 못했어요." else "할 일 ${rep.suggestions.size}가지를 찾았어요. 먼저 $top.", Locale.KOREAN)
            }
        }
    }

    /** Map sentence → one map app (2.7). */
    private fun mapFor(text: String) {
        // 2.7: the router picks ONE app (Naver or Google Earth), never both on one screen.
        val a = MapRouter.route(text, packageName)
        if (MapRouter.carTrip(text)) orb.showShape(Shapes.Kind.CAR)   // 3.0: a drive → the light shows a car
        val name = if (a.app == "naver") "네이버 지도" else "구글 어스 웹"
        // 3.9: the map opens by itself 3 s after the answer; "멈추기" keeps it closed.
        mapPending = a
        showActions(listOf("$name 열기" to { mapPending = null; openMapApp(a) }, "멈추기" to { mapPending = null; actionRow.visibility = View.GONE; say("열지 않을게요.", speakIt = false) }))
        // A plain, correct sentence (was "길찾기은(는) 네이버 지도 이 잘해요")
        say("${Ui.josa(name, "이가")} ${Ui.josa(a.strength, "을를")} 잘해요. 3초 뒤에 열어요. 그대로 두려면 멈추기를 눌러 주세요.")
    }

    private fun openMapApp(a: MapRouter.Action) {
        // 3.9.3: Earth on the web in Chrome first, then any browser.
        val first = if (a.app == "google_earth") Intent(Intent.ACTION_VIEW, Uri.parse(a.uri)).setPackage(MapRouter.CHROME)
            else Intent(Intent.ACTION_VIEW, Uri.parse(a.uri)).addCategory(Intent.CATEGORY_BROWSABLE)
        val browser = if (a.app == "google_earth") Intent(Intent.ACTION_VIEW, Uri.parse(a.uri)).addCategory(Intent.CATEGORY_BROWSABLE) else null
        val tries = listOfNotNull(first, browser) + a.fallbacks.map { Intent(Intent.ACTION_VIEW, Uri.parse(it)) }
        for (i in tries) { try { startActivity(i); return } catch (e: ActivityNotFoundException) {} }
        say("지도 앱도 앱 장터도 열 수 없어요.", speakIt = false)
    }

    private fun openMap(r: MapJob.Req) {
        for (u in listOf(MapJob.uri(r, packageName), MapJob.STORE, MapJob.STORE_WEB)) {
            try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u)).addCategory(Intent.CATEGORY_BROWSABLE)); return } catch (e: ActivityNotFoundException) {}
        }
    }

    /** 3.9.1: the coordinator door page (CoordinatorDoor.PAGE) in the Claude app or the browser; only claude.ai links. */
    private fun openDoor() {
        if (!CoordinatorDoor.safe(CoordinatorDoor.PAGE)) { say("총괄 찾기 주소가 이상해서 열지 않았어요.", speakIt = false); return }
        say("총괄 찾기 쪽을 열게요. 거기서 지금 총괄 창으로 이어져요. 이 앱 안의 목소리도 총괄이에요.")
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(CoordinatorDoor.PAGE)).addCategory(Intent.CATEGORY_BROWSABLE)) }
        catch (e: ActivityNotFoundException) { say("열 수 있는 앱이 없어요.", speakIt = false) }
    }

    private fun shareLine(line: String) =
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, line), "총괄 대화를 골라요"))

    // ---------------- more: captions, typing, settings (all in place) ----------------

    /**
     * Five rows instead of the old 13 - 길 찾기 first, so the map is easy to find - and 설정 holds the rest in
     * named groups (TalkDialogs.settings).
     */
    /**
     * The app's voice is 총괄: with the GitHub read key the rule files are
     * read as soon as the screen opens (and after 새 대화), so the very first answer already comes from 총괄's rules.
     */
    private fun loadRules() {
        if (model.rules != null) return
        worker.execute {
            val gh = Coordinator.token(applicationContext)
            if (gh == null) {
                // 3.7.2: no key → say once per run how to add one (the app is still 총괄 with the built-in core rules).
                // 3.9: one line, once ever (not once per run).
                val hp = getSharedPreferences("voice", MODE_PRIVATE)
                if (!model.keyHintShown && !hp.getBoolean("key_hint_seen", false)) { model.keyHintShown = true; hp.edit().putBoolean("key_hint_seen", true).apply()
                    ui { said += Talk.Said(false, "깃허브 읽기 열쇠를 넣으면 최신 규칙을 읽어요(설정 > 클로드 열쇠와 요금)."); renderCaption() } }
                return@execute
            }
            val r = try { Coordinator.load(gh) } catch (e: Throwable) { Coordinator.Rules("", emptyList(), Coordinator.FILES) }
            if (model.rules == null) { model.rules = r; Coordinator.readLine(r)?.let { l -> ui { said += Talk.Said(false, l); renderCaption() } } }
        }
    }

    private fun fixApp(text: String, title: String = "클로드 코드에 맡길 말", done: String? = null) {
        autoListen = false
        worker.execute {
            val token = try { FixRoutine.tokenBox(applicationContext).load() } catch (e: Throwable) { null }
            val id = try { FixRoutine.idBox(applicationContext).load() } catch (e: Throwable) { null }
            ui {
                if (token == null || id == null) { say("앱을 고치려면 설정 > 다른 일에서 고치기 열쇠와 작업 번호를 먼저 넣어 주세요."); return@ui }
                say(if (done != null) "이대로 총괄에게 전할까요?" else "이대로 클로드 코드에 맡길까요?", speakIt = true)
                AlertDialog.Builder(this).setTitle(title).setMessage(text)
                    .setPositiveButton("맡기기") { _, _ ->
                        setState(Talk.State.THINKING)
                        worker.execute {
                            val r = FixRoutine.fire(token, id, text)
                            ui {
                                r.sessionUrl?.let { u -> showActions(listOf("고치는 창 열기" to { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u))) })) }
                                say(if (r.ok && done != null) done else r.message)
                            }
                        }
                    }
                    .setNegativeButton("하지 마") { _, _ -> say("맡기지 않았어요.", speakIt = false) }
                    .show().let(Ui::m3)
            }
        }
    }

    /** 3.7 add-on 3: each permission with its state; a tap opens the right settings page or says why it is not used. */
    /** 3.8: 권한 한눈에 with 모두 켜기 (PermFlow). */
    private fun permsDialog() = permFlow.show()

    // ---------------- 3.7 live mode ----------------

    private var personTalking = false

    /**
     * 라이브 대화: hands-free. Listens again after every answer and after silence, answers stream in and are read from the
     * first finished sentence, the person can cut in by voice (with the echo guard), replies are short (Talk.LIVE), and
     * with the camera on the newest frame goes with each turn. LiveService keeps it going in the background. Started only
     * from a tap or a word on the visible screen (official rule quoted in LiveService).
     */
    private fun startLive() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { startListening(); return }
        if (android.os.Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)   // without it the live talk still works; only the notice is hidden
        model.live = true
        LiveService.onStopTap = { model.post { stopLive() } }
        try { ContextCompat.startForegroundService(this, Intent(this, LiveService::class.java)) } catch (e: Throwable) {
            say("화면을 끄면 라이브가 멈출 수 있어요. 휴대폰이 뒤에서 듣기를 허락하지 않았어요.", speakIt = false)
        }
        autoListen = true
        lastScene = null; lastRemark = android.os.SystemClock.elapsedRealtime()
        orb.removeCallbacks(sceneCheck); orb.postDelayed(sceneCheck, SCENE_EVERY_MS)
        say("라이브를 켰어요. 편하게 말씀하세요. 끝내려면 ‘라이브 끝’이라고 하거나 알림의 멈춤을 눌러요.")
    }

    private fun stopLive() {
        model.live = false
        orb.removeCallbacks(sceneCheck)
        try { stopService(Intent(this, LiveService::class.java)) } catch (e: Throwable) {}
        LiveService.onStopTap = null
        autoListen = false
        recognizer?.cancel(); barge.stop()
        say("라이브를 끝냈어요.", speakIt = false)
    }

    private val askNotify = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
    private val permFlow = PermFlow(this) { say(it, speakIt = false) }
    private var lastScene: IntArray? = null
    private var lastRemark = 0L

    /** Live + camera: when the picture changes a lot while the person is quiet, say one short line (Scene). */
    private val sceneCheck: Runnable = object : Runnable {
        override fun run() {
            if (!model.live) return
            orb.postDelayed(this, SCENE_EVERY_MS)
            if (capture == null || state != Talk.State.LISTENING || personTalking) return
            val bmp = try { preview.bitmap } catch (e: Throwable) { null } ?: return
            val small = Bitmap.createScaledBitmap(bmp, 64, 64, true)
            val px = IntArray(64 * 64).also { small.getPixels(it, 0, 64, 0, 0, 64, 64) }
            val sig = Scene.signature(px, 64, 64)
            val now = android.os.SystemClock.elapsedRealtime()
            val changed = Scene.changed(lastScene, sig)
            lastScene = sig
            if (changed && now - lastRemark > Scene.QUIET_MS) {
                lastRemark = now
                recognizer?.cancel(); recognizer?.destroy(); recognizer = null
                ask(Live.SCENE_PROMPT, hidden = true)
            }
        }
    }

    private fun more() {
        val items = arrayOf("길 찾기", "글로 쓰기", if (captionsOn) "자막 끄기" else "자막 켜기", "새 대화", "설정")
        AlertDialog.Builder(this).setItems(items) { _, i ->
            when (i) {
                0 -> tryThis(Suggest.CHIPS[0])
                1 -> typeDialog()
                2 -> { captionsOn = !captionsOn; captionScroll.visibility = if (captionsOn) View.VISIBLE else View.GONE }
                3 -> { said.clear(); ChatStore(applicationContext).let { st -> worker.execute { st.clear() } }; model.turns.clear(); model.rules = null; pending.clear(); interpretTo = null; placeNext = false; actionRow.visibility = View.GONE; renderChips(); renderCaption(); loadRules() }
                4 -> settings()
            }
        }.show()
    }

    /** Everything that is not used every day, in four named groups (all thirteen old rows are still here). */
    private fun settings() {
        val bargeLabel = if (!BargeIn.supported()) "말로 끼어들기: 이 휴대폰은 안 돼요"
            else if (getSharedPreferences("voice", MODE_PRIVATE).getBoolean("barge", BargeIn.DEFAULT_ON)) "말로 끼어들기 끄기" else "말로 끼어들기 켜기 (시험 중)"
        TalkDialogs.settings(this, listOf(
            "목소리와 말투" to listOf(
                // 3.9.1: which voice really speaks now, in the row's own words.
                voiceNowLine() to { say(voiceNowLine() + if (!elevenKey) " 일레븐랩 열쇠를 넣으면 부엉이 목소리로 말해요." else "", speakIt = false) },
                "목소리 고르기" to { chooseVoice() },
                // 3.9: ElevenLabs; the phone's voice stays the fallback.
                "일레븐랩스 열쇠" to { elevenKeyDialog() },
                "일레븐랩스 목소리" to { elevenVoiceDialog() },
                "성격 조절" to { personaDialog() },
                bargeLabel to { if (BargeIn.supported()) getSharedPreferences("voice", MODE_PRIVATE).let { p -> p.edit().putBoolean("barge", !p.getBoolean("barge", BargeIn.DEFAULT_ON)).apply() } }),
            "클로드 열쇠와 요금" to listOf(
                "클로드 열쇠" to { keyDialog() },
                "열쇠 확인" to { keyCheck() },
                "사용량과 한도" to { usageDialog() },
                // 3.7: the coordinator inside reads the workspace with the person's own read-only GitHub key.
                "깃허브 읽기 열쇠" to { TalkDialogs.githubKey(this) { k -> worker.execute { val ok = try { Coordinator.box(applicationContext).save(k); true } catch (e: Throwable) { false }; model.rules = null; ui { say(if (ok) "깃허브 열쇠를 이 휴대폰 안에 잠가 뒀어요. 다음 질문부터 총괄 규칙을 읽어요." else "깃허브 열쇠를 저장하지 못했어요.", speakIt = false) } } } }),
            "다른 일" to listOf(
                "인터넷 없이 통역 준비" to { prepareOffline() },
                "할 일 파일 고르기" to { pickTasks.launch(arrayOf("text/calendar", "text/plain", "text/*")) },
                // 3.9.1: the coordinator door page (CoordinatorDoor).
                "총괄 찾기" to { openDoor() },
                // 3.7 add-on 3: every permission in one list (Perms).
                "권한 한눈에" to { permsDialog() },
                // 3.7 add-on 2: "앱 고쳐 줘" wakes the person's own Claude Code task (FixRoutine).
                "고치기 열쇠" to { TalkDialogs.secret(this, "고치기 열쇠", "클로드 코드 예약 작업의 API 열쇠(한 번만 보여요). 이 휴대폰 안에만 잠가 둬요.", "sk-ant-…") { k ->
                    worker.execute { val ok = try { FixRoutine.tokenBox(applicationContext).save(k); true } catch (e: Throwable) { false }; ui { say(if (ok) "고치기 열쇠를 잠가 뒀어요." else "고치기 열쇠를 저장하지 못했어요.", speakIt = false) } } } },
                "작업 번호" to { TalkDialogs.secret(this, "작업 번호", "클로드 코드 예약 작업의 번호(trig_로 시작).", "trig_…", hidden = false) { k ->
                    if (!FixRoutine.validId(k)) say("작업 번호는 trig_로 시작해요.", speakIt = false)
                    else worker.execute { val ok = try { FixRoutine.idBox(applicationContext).save(k); true } catch (e: Throwable) { false }; ui { say(if (ok) "작업 번호를 저장했어요." else "작업 번호를 저장하지 못했어요.", speakIt = false) } } } }),
            "기록" to listOf(
                "반응 빠르기" to { AlertDialog.Builder(this).setTitle("반응 빠르기").setMessage(Latency.summary(Latency.read(this))).setPositiveButton("닫기", null).show().let(Ui::m3) },
                "조종 기록" to { AlertDialog.Builder(this).setTitle("조종 기록").setMessage(ControlService.readLog(this).ifEmpty { "아직 한 일이 없어요." })
                    .setPositiveButton("닫기", null).show().let(Ui::m3) },
                // 3.6: what made the app close last time (CrashLog).
                "지난번 꺼진 까닭" to { AlertDialog.Builder(this).setTitle("지난번 꺼진 까닭")
                    .setMessage(CrashLog.read(this) ?: "기록이 없어요. 앱이 갑자기 꺼진 적이 없어요.")
                    .setPositiveButton("닫기", null).setNeutralButton("지우기") { _, _ -> CrashLog.clear(this) }.show().let(Ui::m3) }),
        ))
    }

    /**
     * Self-check of the person's key: one tiny request (Haiku 5.5, low effort), result by voice and by the light.
     * The key lives only in the phone (KeyBox); the cloud build never calls Claude.
     */
    private fun keyCheck() {
        autoListen = false
        setState(Talk.State.THINKING)
        worker.execute {
            val key = try { KeyBox(this).load() } catch (e: Exception) { null }
            val r = if (key == null) null else ClaudeApi.post(key, KeyCheck.body(), 20_000)
            if (r != null && (r.model.isNotEmpty() || r.usage.output > 0)) Meter(this).record(r.model.ifEmpty { KeyCheck.MODEL }, r.usage)
            ui {
                val msg = KeyCheck.verdict(key != null, r)
                if (r?.ok == true) orb.showIcon(R.drawable.ic_check, words = "확인 표시")
                say(msg)
            }
        }
    }

    /** "성격 조절" (TalkDialogs.persona). */
    private fun personaDialog() = TalkDialogs.persona(this)

    /**
     * 3.3: typing opens a folded row under
     * the light on this same screen — no other screen, no model or price line. Enter sends (Tier 2 Keyboard_Send),
     * Shift+Enter is a new line, Esc or sending folds it away again.
     */
    private fun typeDialog() {
        typeRow.visibility = View.VISIBLE
        renderSuggest()
        typeBox.requestFocus()
        getSystemService(android.view.inputmethod.InputMethodManager::class.java)?.showSoftInput(typeBox, 0)
    }

    private fun typeSend() {
        val t = typeBox.text.toString().trim()
        typeFold()
        if (t.isNotEmpty()) { hush(); heard(t) }
    }

    private fun typeFold() {
        typeBox.text.clear()
        getSystemService(android.view.inputmethod.InputMethodManager::class.java)?.hideSoftInputFromWindow(typeBox.windowToken, 0)
        typeRow.visibility = View.GONE
        renderSuggest()
    }

    private fun keyDialog() {
        val e = EditText(this).apply {
            hint = "sk-ant-로 시작하는 열쇠"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        }
        AlertDialog.Builder(this).setTitle("클로드 열쇠")
            .setMessage("클로드 콘솔(platform.claude.com)의 API keys에서 만든 열쇠를 붙여 넣어요. 이 휴대폰 안에만 잠가 둬요.")
            .setView(e).setPositiveButton("저장") { _, _ ->
                val k = e.text.toString().trim()
                worker.execute { val ok = try { if (k.length >= 20) { KeyBox(this).save(k); true } else false } catch (x: Exception) { false }
                    ui { if (ok) keyCheck() else say("열쇠를 저장하지 못했어요.", speakIt = false) } }
            }.setNegativeButton("닫기", null).show().let(Ui::m3)
    }

    /**
     * 3.3 (large screen quality Tier 2, https://developer.android.com/docs/quality-guidelines/adaptive-app-quality):
     * Keyboard_Media_Playback ("the Spacebar plays and pauses media") → Space (or Enter) does what touching the light
     * does; Keyboard_Exit ("Esc key performs an exit function that terminates or undoes an action") → Esc stops speaking,
     * listening or thinking; "/" opens typing. onKeyUp so a held key acts once ("Handle keyboard actions": "use onKeyUp()
     * if you want to ensure that you receive only one event"). Only hardware keyboards send these.
     */
    override fun onKeyUp(keyCode: Int, event: android.view.KeyEvent): Boolean {
        val act = if (event.isCtrlPressed && !event.isAltPressed) Keys.ctrl(keyCode)
            else Keys.action(keyCode, event.isCtrlPressed || event.isAltPressed || event.isMetaPressed)
        when (act) {
            Keys.Act.TALK -> micPressed()
            Keys.Act.STOP -> stopAll()
            Keys.Act.TYPE -> typeDialog()
            Keys.Act.COPY -> copyLast()
            Keys.Act.PASTE -> { typeDialog(); typeBox.onTextContextMenuItem(android.R.id.paste) }
            Keys.Act.BIGGER, Keys.Act.SMALLER -> zoomCaption(act == Keys.Act.BIGGER)
            null -> return super.onKeyUp(keyCode, event)
        }
        return true
    }

    /** Ctrl+C: the last answer goes to the clipboard (Android shows its own copied notice on 13+). */
    private fun copyLast() {
        val last = said.lastOrNull { !it.user }?.text ?: return
        getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(android.content.ClipData.newPlainText("대답", last))
    }

    /** Ctrl+= / Ctrl+- and Ctrl+mouse wheel (Tier 2 Content_Zoom): caption text bigger or smaller, remembered. */
    private fun zoomCaption(bigger: Boolean) {
        val prefs = getSharedPreferences("voice", MODE_PRIVATE)
        val sp = Keys.zoom(prefs.getFloat("caption_sp", caption.textSize / resources.displayMetrics.scaledDensity), bigger)
        prefs.edit().putFloat("caption_sp", sp).apply()
        caption.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        if (!captionsOn) { captionsOn = true; captionScroll.visibility = View.VISIBLE }
    }

    override fun dispatchGenericMotionEvent(ev: android.view.MotionEvent): Boolean {
        if (ev.action == android.view.MotionEvent.ACTION_SCROLL && ev.metaState and android.view.KeyEvent.META_CTRL_ON != 0) {
            val v = ev.getAxisValue(android.view.MotionEvent.AXIS_VSCROLL)
            if (v != 0f) { zoomCaption(v > 0); return true }
        }
        return super.dispatchGenericMotionEvent(ev)
    }

    /** Esc: whatever is going on stops, and the phone waits. */
    private fun stopAll() {
        autoListen = false
        when (state) {
            Talk.State.SPEAKING -> { hush(); setState(Talk.State.IDLE) }
            Talk.State.LISTENING -> { recognizer?.cancel(); setState(Talk.State.IDLE) }
            Talk.State.THINKING -> micPressed()
            Talk.State.IDLE -> {}
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(K_CAP, captionsOn)
        outState.putStringArray(K_SAID, said.takeLast(20).map { it.text }.toTypedArray())
        outState.putBooleanArray(K_USER, said.takeLast(20).map { it.user }.toBooleanArray())
    }

    override fun onResume() { super.onResume(); permFlow.resumed() }

    override fun onStop() {
        super.onStop()
        // 3.3: keep the conversation sealed on the phone in case the system closes the app while it is away.
        val copy = said.toList(); val store = ChatStore(applicationContext)
        if (copy.isNotEmpty()) worker.execute { store.save(copy) }
        // 3.7: a live conversation keeps going with the screen off or another app in front (LiveService holds it).
        if (model.live) return
        recognizer?.destroy(); recognizer = null
        stopVoice(); dropFocus(); barge.stop()
        if (state != Talk.State.THINKING) setState(Talk.State.IDLE)
    }

    override fun onDestroy() {
        signals.remove(orbSignals)
        model.cameraWasOn = capture != null
        model.detach(this)
        barge.stop(); recognizer?.destroy(); tts?.shutdown(); worker2.shutdown()
        super.onDestroy()
    }

    private companion object {
        const val K_CAP = "talk_captions"
        const val ERRAND_CH = "errand"
        const val ERRAND_ID = 39
        const val CALL_ID = 40
        const val ACT_CALL_GO = "local.underline.phoneai.CALL_GO"
        const val ACT_CALL_MINE = "local.underline.phoneai.CALL_MINE"
        const val ACT_CALL_END = "local.underline.phoneai.CALL_END"
        const val ACT_STOP = "local.underline.phoneai.ERRAND_STOP"
        const val ACT_YES = "local.underline.phoneai.ERRAND_YES"
        const val ACT_NO = "local.underline.phoneai.ERRAND_NO"
        @Volatile var errandStop = false
        // kept outside the screen object: the person's tap on the notification may open a new screen object
        @Volatile var errandAnswer: Boolean? = null
        @Volatile var errandGate: java.util.concurrent.CountDownLatch? = null
        /** 3.8: tool rounds per answer (settings may need a read and a change or two; the workspace reader shares them). */
        const val MAX_TOOL_ROUNDS = 4
        const val LAST = "last"
        const val SCENE_EVERY_MS = 2_000L
        const val K_SAID = "talk_said"
        const val K_USER = "talk_user"
    }
}
