package local.underline.phoneai

import android.os.Handler
import android.os.Looper
import androidx.lifecycle.ViewModel
import java.util.concurrent.Executors

/**
 * 3.1: work in progress must not be lost when the phone is folded or unfolded. Holds what the talk screen is doing
 * across fold/unfold and rotation:
 * the conversation, attachments waiting to be sent, interpreting state, whether the camera was on, the worker that runs
 * Claude calls, and replies that arrive while the screen is being re-made.
 * Official: "ViewModel overview", https://developer.android.com/topic/libraries/architecture/viewmodel — a ViewModel
 * survives configuration changes such as rotation; work runs here so it is not lost when the activity is re-created.
 */
class TalkModel : ViewModel() {
    val said = mutableListOf<Talk.Said>()
    val pending = mutableListOf<Talk.Attachment>()
    var interpretTo: Lang? = null
    var otherTurn = false
    var cameraWasOn = false
    /** 3.7: the workspace rules read from GitHub for this conversation (null = not read yet). */
    @Volatile var rules: Coordinator.Rules? = null
    /** 3.7.2: the "add a GitHub key" hint was shown in this run. */
    @Volatile var keyHintShown = false
    /** 3.7: live mode (hands-free loop, kept going in the background by LiveService). */
    @Volatile var live = false
    /** 3.7: when the person last stopped speaking (elapsedRealtime), for the first-sound time. 0 = none pending. */
    @Volatile var turnEndAt = 0L
    /** Interpreting turns so far (Interpreter.body sends the last few as context). */
    val turns = mutableListOf<Turn>()
    /** Bumped when the person cancels while the phone is thinking; work started under an older number is dropped. */
    @Volatile var ticket = 0
    val worker = Executors.newSingleThreadExecutor()

    private val main = Handler(Looper.getMainLooper())
    // Weak, so a screen that was closed is never kept alive by this model (lint StaticFieldLeak).
    private var host = java.lang.ref.WeakReference<TalkActivity>(null)
    private val waiting = ArrayDeque<TalkActivity.() -> Unit>()

    /** Runs [block] on the screen thread with the CURRENT screen; if none is attached (being re-made), it waits. */
    fun post(block: TalkActivity.() -> Unit) = main.post { host.get()?.takeUnless { it.isDestroyed }?.let { it.block() } ?: waiting.addLast(block) }

    fun attach(a: TalkActivity) { main.post { host = java.lang.ref.WeakReference(a); while (waiting.isNotEmpty()) waiting.removeFirst().invoke(a) } }
    fun detach(a: TalkActivity) { main.post { if (host.get() === a) host = java.lang.ref.WeakReference(null) } }

    override fun onCleared() { worker.shutdown() }
}
