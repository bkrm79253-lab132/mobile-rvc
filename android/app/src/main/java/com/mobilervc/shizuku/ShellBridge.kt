package com.mobilervc.shizuku

import android.content.Context

/**
 * Picks where the privileged [ShellAudioService] runs: under Shizuku when it is running and this
 * app is authorised, otherwise as root through `su` ([RootBridge]), so rooted devices do not need
 * Shizuku. A backend that is already connected is kept.
 */
object ShellBridge {
    enum class Backend(val label: String) { SHIZUKU("Shizuku"), ROOT("Root") }

    @Volatile var backend: Backend? = null
        private set
    /** Why the last [connect] failed. */
    var lastError: String? = null
        private set

    val service: IShellAudio?
        get() = when (backend) {
            Backend.SHIZUKU -> ShizukuBridge.service
            Backend.ROOT -> RootBridge.service
            null -> null
        }

    /** Name of the backend in use (or of both while none is), for messages. */
    val name: String get() = backend?.label ?: "Shizuku / Root"

    val shizukuUsable: Boolean
        get() = ShizukuBridge.state == ShizukuBridge.State.READY || ShizukuBridge.state == ShizukuBridge.State.CONNECTED

    /** Something can host the service (or already does). */
    val usable: Boolean get() = shizukuUsable || RootBridge.available

    /**
     * Why the virtual microphone cannot run on this Android version without root: the redirect is an
     * AudioPolicy RECORDERS mix, which only a caller holding MODIFY_AUDIO_ROUTING may register, and
     * AOSP grants that to the shell user from Android 13 (root has it everywhere).
     */
    const val NEEDS_ANDROID_13 =
        "الميكروفون الافتراضي ما يشتغلش على أندرويد ١١ و١٢ من غير روت. لازم أندرويد ١٣ أو أحدث، أو روت. " +
            "قبل ١٣ النظام ما بيديش Shizuku الصلاحية اللي تحوّل بيها ميكروفون التطبيقات التانية، " +
            "فواتساب هيسجّل صوتك الحقيقي. لو ما ينفعش تحدّث ولا تعمل روت، حوّل الملف وابعته."

    /** Shizuku's state without the "Shizuku " some of its texts start with. */
    val shizukuText: String get() = ShizukuBridge.stateText.removePrefix("Shizuku ")

    val stateText: String
        get() = when {
            backend == Backend.ROOT && RootBridge.state == RootBridge.State.CONNECTED -> "Root متصل"
            backend == Backend.SHIZUKU && ShizukuBridge.state == ShizukuBridge.State.CONNECTED -> "Shizuku $shizukuText"
            shizukuUsable -> "Shizuku مصرَّح"
            RootBridge.state == RootBridge.State.CONNECTING -> "بانتظار صلاحية Root…"
            RootBridge.state == RootBridge.State.AVAILABLE -> "باستخدام Root"
            RootBridge.state == RootBridge.State.DENIED -> "فشل منح صلاحية Root"
            else -> "Shizuku $shizukuText"
        }

    fun init() {
        ShizukuBridge.init()
        RootBridge.refresh()
    }

    fun refresh() {
        ShizukuBridge.refresh()
        RootBridge.refresh()
    }

    /** Connects (blocking, call off the main thread). Returns null and sets [lastError] on failure. */
    fun connect(ctx: Context): IShellAudio? {
        service?.let { if (it.asBinder().pingBinder()) return it }
        ShizukuBridge.refresh()
        RootBridge.refresh()
        val errors = mutableListOf<String>()
        // Before Android 13 the shell user cannot register the recording loopback mix, so on a
        // rooted phone root is tried first even when Shizuku is running.
        val rootFirst = android.os.Build.VERSION.SDK_INT < 33 && RootBridge.available
        if (rootFirst) {
            connectRoot(ctx)?.let { return it }
            errors += "Root: ${RootBridge.error}"
        }
        if (shizukuUsable) {
            ShizukuBridge.connect(ctx)?.let {
                backend = Backend.SHIZUKU
                return it
            }
            errors += "فشل الاتصال بخدمة Shizuku"
        }
        if (!rootFirst && RootBridge.available) {
            connectRoot(ctx)?.let { return it }
            errors += "Root: ${RootBridge.error}"
        }
        if (errors.isEmpty()) errors += "يلزم Shizuku أو Root (Shizuku $shizukuText، ولا يوجد Root)"
        lastError = errors.joinToString("؛ ")
        return null
    }

    /** Starts the root service now (the root manager asks for permission the first time). */
    fun connectRoot(ctx: Context): IShellAudio? =
        RootBridge.connect(ctx)?.also { backend = Backend.ROOT }
}
