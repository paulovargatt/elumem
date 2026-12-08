package com.paulo.elumem.data

import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Process-wide UI facts the background parts (push, outbox) need. */
object AppState {
    internal val fore = MutableStateFlow(false) // internal: tests set it
    private var attached = false

    /** True while any activity of the app is started (ProcessLifecycleOwner). */
    val foreground: StateFlow<Boolean> = fore.asStateFlow()

    /** Set by the chat screen while it is shown: replies then arrive in the chat, not as notifications. */
    val chatOnScreen = MutableStateFlow(false)

    /**
     * The welcome story just ended, and how ([Intro]): a one-shot request the chat under it takes (and sets back to
     * null) to reveal its hello and do what was chosen.
     */
    val intro = MutableStateFlow<Intro?>(null)

    /** Call once, on the main thread (ElumemApp.onCreate). */
    internal fun attach() {
        if (attached) return
        attached = true
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) { fore.value = true }
            override fun onStop(owner: LifecycleOwner) { fore.value = false }
        })
    }
}

/**
 * How the welcome story was left: [Land] (skipped, or "só olhar": the chat, its microphone beckoning), [Type] (the
 * field: the keyboard rises) or [Record] (the orb: a recording starts).
 */
enum class Intro { Land, Type, Record }
