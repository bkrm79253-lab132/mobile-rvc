package com.mobilervc.engine

import android.content.Context
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.mobilervc.shizuku.IShellAudio
import com.mobilervc.shizuku.ShellBridge
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

/**
 * App-wide owner of the native engine. The UI observes the Compose state below; the
 * foreground service calls start()/stop(). All native calls that may block run on [worker].
 */
object RvcController {
    private const val TAG = "RvcController"
    private lateinit var app: Context
    private val worker = Executors.newSingleThreadExecutor()
    @Volatile private var handle = 0L
    /** Model + config the realtime engine has loaded; null after a file conversion unloaded it. */
    @Volatile private var loadedKey: String? = null
    /** The privileged service (Shizuku or root) feeding the virtual microphone while it runs. */
    @Volatile private var activeShell: IShellAudio? = null
    private val shellActive get() = activeShell != null

    var settings by mutableStateOf(Settings())
        private set
    var models by mutableStateOf(emptyList<VoiceModel>())
        private set
    /** The last three voices he actually used, newest first: the top of the voice list. */
    var recentModelIds by mutableStateOf(emptyList<String>())
        private set
    var assetsReady by mutableStateOf(false)
        private set
    var installProgress by mutableStateOf<Float?>(null)
        private set
    var running by mutableStateOf(false)
        private set
    /** The mode the running conversion was started in (the tabs may show the other one). */
    var runningMode by mutableStateOf(AudioMode.LOCAL)
        private set
    var busy by mutableStateOf<String?>(null)
        private set
    var status by mutableStateOf<JSONObject?>(null)
        private set
    var message by mutableStateOf<String?>(null)
    var benchResult by mutableStateOf<String?>(null)
        private set
    var device: JSONObject? = null
        private set

    val store by lazy { ModelStore(app) }

    fun init(ctx: Context) {
        if (::app.isInitialized) return
        app = ctx.applicationContext
        // QNN HTP loads its DSP skeleton libraries via FastRPC from these directories
        runCatching {
            val lib = app.applicationInfo.nativeLibraryDir
            android.system.Os.setenv("ADSP_LIBRARY_PATH", "$lib;/vendor/dsp/cdsp;/vendor/lib/rfsa/adsp;/system/lib/rfsa/adsp;/dsp", true)
        }
        settings = Settings.load(app)
        recentModelIds = runCatching {
            app.getSharedPreferences("ui", Context.MODE_PRIVATE).getString("recent_models", "")!!
                .split(',').filter { it.isNotBlank() }
        }.getOrDefault(emptyList())
        device = runCatching { JSONObject(Native.deviceInfo()) }.getOrNull()
        models = store.list()
        RmvpeInstaller.init(app)
        BaseModelInstaller.init(app)
        worker.execute {
            installBundledVoices()
            installAssets()
        }
        Converter.init(app)
    }

    /** For [Converter], which runs the same native handle on its own thread. */
    internal fun nativeHandle() = handle

    /** A file conversion freed the realtime models: load them again on the next start. */
    internal fun realtimeModelsUnloaded() {
        loadedKey = null
    }

    /** The tabs at the top: the realtime ones also pick the audio mode (used from the next start). */
    fun selectTab(tab: AppTab) {
        val was = settings.tab
        update {
            when (tab) {
                AppTab.LOCAL -> it.copy(tab = tab, mode = AudioMode.LOCAL)
                AppTab.VIRTUAL_MIC -> it.copy(tab = tab, mode = AudioMode.VIRTUAL_MIC)
                AppTab.CONVERT -> it.copy(tab = tab)
            }
        }
        if (was == AppTab.CONVERT && tab != AppTab.CONVERT) Converter.release()
    }

    private fun installAssets() {
        try {
            if (!AssetInstaller.isReady(app) || AssetInstaller.apkHasAssets(app)) {
                installProgress = 0f
                AssetInstaller.ensure(app) { done, total -> if (total > 0) installProgress = done.toFloat() / total }
            }
        } catch (t: Throwable) {
            Log.e(TAG, "asset install", t)
            message = "فشل تثبيت النموذج الأساسي: ${t.message}"
        } finally {
            installProgress = null
        }
        assetsReady = AssetInstaller.isReady(app)
        if (assetsReady && handle == 0L) handle = Native.create(AssetInstaller.baseDir(app).absolutePath)
        RmvpeInstaller.refresh()
    }

    /** [BaseModelInstaller] built the lite APK's missing weights. */
    internal fun baseModelsInstalled() = worker.execute {
        installAssets()
        if (assetsReady) message = "تم تنزيل النموذج الأساسي، يمكنك البدء الآن"
    }

    fun importBasePack(open: () -> java.io.InputStream) = worker.execute {
        busy = "استيراد حزمة النموذج الأساسي…"
        try {
            open().use { AssetInstaller.installZip(app, it) }
            installAssets()
            message = "تم استيراد حزمة النموذج الأساسي"
        } catch (t: Throwable) {
            message = "فشل الاستيراد: ${t.message}"
        } finally {
            busy = null
        }
    }

    fun update(change: (Settings) -> Settings) {
        val s = change(settings)
        val switched = s.modelId != settings.modelId && s.modelId.isNotBlank()
        settings = s
        Settings.save(app, s)
        if (switched) rememberVoice(s.modelId)
        pushLive()
    }

    /** Keeps the three most recently used voices for the shortcuts at the top of the list. */
    private fun rememberVoice(id: String) {
        recentModelIds = (listOf(id) + recentModelIds.filter { it != id }).take(3)
        runCatching {
            app.getSharedPreferences("ui", Context.MODE_PRIVATE).edit()
                .putString("recent_models", recentModelIds.joinToString(",")).apply()
        }
    }

    private fun pushLive() {
        val s = settings
        if (handle != 0L) {
            Native.setParams(handle, s.pitch, s.formant, s.indexRate, s.rmsMixRate, s.threshold, s.inputNoiseReduce, s.outputNoiseReduce)
        }
    }


    /**
     * Voices that ship inside the APK (assets/voices/bundled.json lists them) are imported once, so
     * the app has a usable voice the moment it opens; with none chosen yet, the first one is used.
     */
    private fun installBundledVoices() {
        runCatching {
            val text = app.assets.open("voices/bundled.json").bufferedReader().use { it.readText() }
            val arr = JSONObject(text).optJSONArray("voices") ?: return@runCatching
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id")
                val asset = o.optString("asset")
                if (id.isBlank() || asset.isBlank()) continue
                runCatching { store.importBundled(asset, id, o.optString("name").ifBlank { id }) }
            }
            models = store.list()
            if (settings.modelId.isBlank()) {
                models.firstOrNull()?.let { m -> update { it.copy(modelId = m.id) } }
            }
        }
    }

    fun refreshModels() {
        models = store.list()
    }

    // ------------------------------------------------------------------ files opened/shared from other apps
    /**
     * .pth / .index received via "open with" or "share" (QQ, WeChat, file managers), staged in
     * cache; an audio (or video) file goes to the file-conversion screen instead.
     */
    data class SharedFiles(val pth: java.io.File?, val index: java.io.File?)

    var shared by mutableStateOf<SharedFiles?>(null)
        private set

    private val incomingDir get() = java.io.File(app.cacheDir, "incoming")

    /** Copies the files right away: URI grants from the sending app are only temporary. */
    fun receiveShared(uris: List<android.net.Uri>) = worker.execute {
        busy = "استلام الملف…"
        try {
            val dir = incomingDir.apply { deleteRecursively(); mkdirs() }
            var pth: java.io.File? = null
            var idx: java.io.File? = null
            var audio: Pair<java.io.File, String>? = null
            var why: String? = null
            val rejected = mutableListOf<String>()
            for (u in uris) {
                val name = runCatching { store.displayName(u) }.getOrDefault("file").substringAfterLast('/').ifBlank { "file" }
                val f = java.io.File(dir, name)
                app.contentResolver.openInputStream(u)?.use { i -> f.outputStream().use { i.copyTo(it, 1 shl 20) } }
                    ?: throw IllegalStateException("تعذّر فتح $name")
                when (ModelStore.kindOf(f, name)) {
                    ModelStore.Kind.PTH -> pth = f
                    ModelStore.Kind.INDEX -> idx = f
                    ModelStore.Kind.OTHER -> {
                        val cannot = if (audio == null) Converter.probe(f) else "حوّل ملفًا واحدًا في كل مرة"
                        if (cannot == null) audio = f to name
                        else {
                            why = why ?: cannot
                            rejected += name
                            f.delete()
                        }
                    }
                }
            }
            audio?.let { (f, name) ->
                Converter.adopt(f, name)
                if (settings.tab != AppTab.CONVERT) selectTab(AppTab.CONVERT)
            }
            if (pth != null || idx != null) shared = SharedFiles(pth, idx)
            when {
                pth == null && idx == null && audio == null -> message =
                    if (rejected.size == 1 && why != null) "${rejected[0]}: $why"
                    else "غير مدعوم: ${rejected.joinToString()}\nافتح ملف صوت أو فيديو لتغيير الصوت، أو استورد نموذج .pth الذي يصدّره RVC مع فهرس added_*.index."
                rejected.isNotEmpty() -> message = "تم تجاهل: ${rejected.joinToString()}" + (why?.let { "\n$it" } ?: "")
            }
        } catch (t: Throwable) {
            Log.e(TAG, "receiveShared", t)
            message = "فشل قراءة الملف المُشارَك: ${t.message}"
        } finally {
            busy = null
        }
    }

    /** Dialog dismissed: drop staged files (on the worker, after any queued import used them). */
    fun clearShared() {
        shared = null
        worker.execute { incomingDir.deleteRecursively() }
    }

    fun importModel(pth: android.net.Uri, index: android.net.Uri?) = worker.execute {
        busy = "استيراد صوت…"
        try {
            val m = store.import(pth, index)
            models = store.list()
            update { it.copy(modelId = m.id) }
            message = "تم استيراد ${m.name} (${m.version}, ${m.sampleRate / 1000}k${if (m.hasIndex) "، مع الفهرس" else ""})"
        } catch (t: Throwable) {
            message = "فشل الاستيراد: ${t.message}"
        } finally {
            busy = null
            incomingDir.deleteRecursively()
        }
    }

    // ------------------------------------------------------------------ online model library
    /** A download is running (the top bar offers to cancel it). */
    var downloading by mutableStateOf(false)
        private set
    @Volatile private var cancelDownload = false

    fun cancelDownload() {
        cancelDownload = true
    }

    /**
     * Downloads a model picked in the online library and imports it as [title]: a .pth with its
     * optional index, or a .zip holding both ([pthUrl] then points at the zip).
     */
    fun downloadModel(title: String, pthUrl: String, indexUrl: String?, pitch: Float = 0f) = worker.execute {
        busy = "بندوّر على الصوت…"
        downloading = true
        cancelDownload = false
        try {
            val dir = incomingDir.apply { deleteRecursively(); mkdirs() }
            fun fetch(url: String) = ModelDownloader.download(url, dir, null, { name, done, total ->
                busy = if (total > 0) "بينزل الصوت… %.0f من %.0f ميجا".format(done / 1048576.0, total / 1048576.0)
                else "بينزل الصوت… %.0f ميجا".format(done / 1048576.0)
            }) { cancelDownload }
            var pth = fetch(pthUrl)
            var idx = indexUrl?.let { fetch(it) }
            if (ModelDownloader.isModelArchive(pth)) {
                busy = "بنجهّز الملف…"
                val (p, i) = ModelDownloader.extract(pth, dir) { cancelDownload }
                pth.delete()
                pth = p ?: throw IllegalArgumentException("لا يوجد نموذج .pth في الحزمة")
                if (idx == null) idx = i
            }
            downloading = false
            busy = "بنجهّز الصوت…"
            val m = store.import(android.net.Uri.fromFile(pth), null, title)
            // a mismatched index (model sites have v2 indexes next to v1 models) shouldn't cost the model
            val idxError = idx?.let { f ->
                busy = "بنجهّز الصوت…"
                runCatching { store.attachIndex(m, android.net.Uri.fromFile(f)) }.exceptionOrNull()
            }
            models = store.list()
            val done = models.firstOrNull { it.id == m.id } ?: m
            update { it.copy(modelId = done.id) }
            if (pitch != 0f) update { it.copy(pitch = pitch) }
            message = "الصوت ${done.name} جاهز، وهتلاقيه في القائمة." +
                (idxError?.let { "\nالصوت اشتغل، بس ملف المساعدة اللي جانبه مش اتعرف عليه." } ?: "")
        } catch (t: Throwable) {
            Log.e(TAG, "downloadModel", t)
            message = when (t) {
                is ModelDownloader.Cancelled -> "وقفنا التنزيل"
                is java.net.UnknownHostException, is java.net.ConnectException -> "التنزيل ما كملش: النت مش شغال. جرّب تاني لما يرجع."
                is java.net.SocketTimeoutException -> "التنزيل ما كملش: النت بطيء. جرّب تاني."
                else -> "التنزيل ما كملش. جرّب تاني."
            }
        } finally {
            downloading = false
            busy = null
            incomingDir.deleteRecursively()
        }
    }

    /**
     * One button for every way a voice arrives: a single .pth with its .index, or a voice that came
     * split into parts with the small plan file next to them. Nothing is imported until the file
     * matches the size and the hash the plan says, and a missing part is named out loud.
     */
    fun importVoiceFiles(uris: List<android.net.Uri>) = worker.execute {
        busy = "بنجهّز الصوت…"
        try {
            val files = uris.map { u -> runCatching { store.displayName(u) }.getOrDefault("file") to u }
            val joined = runCatching { VoiceJoiner.join(app, files) { step -> busy = step } }
            val model = if (joined.isSuccess) {
                val r = joined.getOrThrow()
                store.importPresetFile(r.pth, r.index, "joined_" + System.currentTimeMillis() % 1000000, r.name)
            } else {
                val why = joined.exceptionOrNull()
                if (why != null && why !is VoiceJoiner.NothingToJoin) throw why
                var pth: android.net.Uri? = null
                var idx: android.net.Uri? = null
                for ((n, u) in files) {
                    if (n.lowercase().endsWith(".pth")) pth = u
                    if (n.lowercase().endsWith(".index")) idx = u
                }
                store.import(pth ?: throw VoiceJoiner.NothingToJoin(), idx)
            }
            models = store.list()
            update { it.copy(modelId = model.id) }
            message = "الصوت ${model.name} جاهز، وهتلاقيه في القائمة."
        } catch (t: Throwable) {
            Log.e(TAG, "importVoiceFiles", t)
            message = when (t) {
                is VoiceJoiner.MissingPart -> "ناقص جزء اسمه ${t.fileName}. نزّله تاني، وبعدين اختار الملفات كلها مع بعض."
                is VoiceJoiner.WrongSize -> "واحد من الأجزاء ناقص. نزّله تاني وارجع جرّب."
                is VoiceJoiner.WrongHash -> "الأجزاء مش مطابقة للأصل. نزّلها تاني وارجع جرّب."
                is VoiceJoiner.NothingToJoin -> "مش لاقي ملف الصوت. اختار ملف الصوت، أو الأجزاء مع الملف الصغير اللي بيشرحها."
                else -> "الصوت ما اتركبش. جرّب تاني."
            }
        } finally {
            busy = null
        }
    }

    fun attachIndex(model: VoiceModel, index: android.net.Uri) = worker.execute {
        busy = "تحويل الفهرس…"
        try {
            store.attachIndex(model, index)
            models = store.list()
            loadedKey = null
            message = "تمت إضافة الفهرس إلى ${model.name}"
        } catch (t: Throwable) {
            message = "فشل استيراد الفهرس: ${t.message}"
        } finally {
            busy = null
            incomingDir.deleteRecursively()
        }
    }

    fun deleteModel(model: VoiceModel) = worker.execute {
        if (settings.modelId == model.id) {
            stopBlocking()
            loadedKey = null
        }
        store.delete(model)
        models = store.list()
    }

    /** Loads the selected model if the model or performance settings changed. Returns error or null. */
    private fun ensureLoaded(): String? {
        if (handle == 0L) return "النموذج الأساسي غير جاهز"
        val s = settings
        val model = models.firstOrNull { it.id == s.modelId } ?: return "اختر أو استورد صوتًا أولًا"
        val cfg = s.engineConfig(app, device)
        val key = model.id + cfg.toString()
        if (key == loadedKey) return null
        busy = "تحميل الصوت (أول مرة مع المسرّع تستغرق وقتًا أطول)…"
        val r = JSONObject(Native.load(handle, model.dir.absolutePath, cfg.toString()))
        busy = null
        if (r.has("error")) {
            loadedKey = null
            return r.getString("error")
        }
        loadedKey = key
        pushLive()
        r.optJSONArray("warnings")?.let { w -> if (w.length() > 0) message = (0 until w.length()).joinToString("\n") { w.getString(it) } }
        return null
    }

    fun start(onResult: (String?) -> Unit = {}) = worker.execute {
        val err = runCatching { startBlocking() }.getOrElse { it.message ?: it.toString() }
        if (err != null) message = err
        onResult(err)
    }

    /** Capture presets redirected to the converted voice in virtual-mic mode (DEFAULT maps to MIC). */
    private val INTERCEPT = listOf(1, 5, 6, 7, 9)  // MIC, CAMCORDER, VOICE_RECOGNITION, VOICE_COMMUNICATION, UNPROCESSED
    /** Our own capture uses VOICE_PERFORMANCE: low latency, and never redirected. */
    private const val CAPTURE_PRESET = 10

    /** 0 idle, 1 app captures (voice messages), 2 shell captures (calls); see IShellCallback. */
    var captureMode by mutableStateOf(0)
        private set

    private val shellCallback = object : com.mobilervc.shizuku.IShellCallback.Stub() {
        override fun onCaptureMode(mode: Int, detail: String?) {
            captureMode = mode
            if (handle != 0L) Native.setCaptureMode(handle, mode)
            Log.i(TAG, "capture mode $mode: $detail")
        }
    }

    private fun startBlocking(): String? {
        if (Converter.converting) return "جارٍ تحويل ملف، انتظر حتى ينتهي أو ألغِه"
        stopBlocking()
        ensureLoaded()?.let { return it }
        val s = settings
        val opts = JSONObject()
            .put("input_preset", CAPTURE_PRESET)
            .put("passthrough", s.passthrough)
            .put("output_gain", s.outputGain.toDouble())
            .put("sample_rate", 48000)
        // test hook: a 48 kHz wav placed at files/debug_input.wav replaces the microphone signal
        java.io.File(app.filesDir, "debug_input.wav").takeIf { it.isFile }?.let { opts.put("debug_input", it.absolutePath) }
        val r: JSONObject
        if (s.mode == AudioMode.LOCAL) {
            opts.put("local_input", true).put("local_output", true)
            r = JSONObject(Native.start(handle, opts.toString(), -1, -1))
        } else {
            val shell = ShellBridge.connect(app) ?: return "تعذّر تشغيل خدمة الميكروفون الافتراضي: ${ShellBridge.lastError}"
            // Registering the loopback mix that redirects other apps' recordings needs
            // MODIFY_AUDIO_ROUTING, which AOSP gives the shell user only from Android 13 (root has
            // it everywhere). Say so before starting anything: the failure would otherwise surface
            // as a bare framework error after the models have loaded.
            val shellUid = runCatching { shell.uid() }.getOrDefault(-1)
            if (shellUid != 0 && android.os.Build.VERSION.SDK_INT < 33) return ShellBridge.NEEDS_ANDROID_13
            // voice messages need this app's capture to count as accessibility capture
            val a11y = "${app.packageName}/${com.mobilervc.service.MicAccessibilityService::class.java.name}"
            runCatching { shell.ensureAccessibility(a11y) }
            val cap = Native.createPipe() ?: return "فشل إنشاء قناة الصوت (pipe)"
            val play = Native.createPipe() ?: return "فشل إنشاء قناة الصوت (pipe)"
            val capW = ParcelFileDescriptor.adoptFd(cap[1])
            val playR = ParcelFileDescriptor.adoptFd(play[0])
            val shellCfg = JSONObject()
                .put("sample_rate", 48000)
                .put("capture_source", CAPTURE_PRESET)
                .put("intercept", JSONArray(INTERCEPT))
                .put("app_uid", android.os.Process.myUid())
                .put("a11y_component", a11y)
                .put("max_backlog_ms", (s.blockTime * 2000).toInt() + 100)
                .put("comfort_noise_db", if (s.comfortNoise) s.comfortNoiseDb.toDouble() else 0.0)
            // the driver must be running before the shell may ask for local capture
            opts.put("local_input", false).put("local_output", s.monitor).put("input_exclusive", false)
                .put("virtual_capture", true)
            r = JSONObject(Native.start(handle, opts.toString(), cap[0], play[1]))
            if (r.has("error")) {
                capW.close()
                playR.close()
                return r.getString("error")
            }
            val sr = try {
                JSONObject(shell.start(capW, playR, shellCfg.toString(), shellCallback))
            } finally {
                capW.close()
                playR.close()
            }
            if (sr.has("error")) {
                Native.stop(handle)
                return if (sr.optBoolean("user_message")) sr.getString("error")
                else "فشل تشغيل جهة ${ShellBridge.name}: ${sr.getString("error")}"
            }
            activeShell = shell
            captureMode = 0
            watchShell(shell)
        }
        if (r.has("error")) {
            stopBlocking()
            return r.getString("error")
        }
        runningMode = s.mode
        running = true
        return null
    }

    /**
     * The shell service is a separate process that the system (or a "clean up" feature) may kill
     * while we are in the background. Without it nothing is redirected any more, although this
     * side still looks alive: start it again.
     */
    private var watchedShell: android.os.IBinder? = null
    private var shellRestartedAt = 0L
    private val shellDeath = android.os.IBinder.DeathRecipient {
        worker.execute {
            watchedShell = null
            if (!running || !shellActive) return@execute
            val now = android.os.SystemClock.elapsedRealtime()
            if (now - shellRestartedAt < 15_000) {  // dies again right away: do not loop
                stopBlocking()
                message = "خدمة ${ShellBridge.name} تخرج بشكل متكرر، تم إيقاف تغيير الصوت." +
                    (if (ShellBridge.backend == ShellBridge.Backend.ROOT) "تحقق من صلاحية Root" else "تحقق من أن Shizuku يعمل") +
                    "، وأن النظام لا يغلق التطبيقات في الخلفية."
                return@execute
            }
            shellRestartedAt = now
            Log.w(TAG, "shell service died, restarting the virtual microphone")
            val err = runCatching { startBlocking() }.getOrElse { it.message ?: it.toString() }
            if (err != null) message = "توقفت خدمة ${ShellBridge.name}، وفشلت إعادة التشغيل: $err"
        }
    }

    private fun watchShell(shell: IShellAudio) {
        val b = shell.asBinder()
        if (b === watchedShell) return
        runCatching { watchedShell?.unlinkToDeath(shellDeath, 0) }
        watchedShell = runCatching { b.linkToDeath(shellDeath, 0); b }.getOrNull()
    }

    fun stop() = worker.execute { stopBlocking() }

    private fun stopBlocking() {
        activeShell?.let { shell ->
            runCatching { shell.stop() }
            activeShell = null
        }
        if (handle != 0L) Native.stop(handle)
        captureMode = 0
        running = false
    }

    fun pollStatus() {
        // a file conversion swaps the engine's models: nothing to report meanwhile
        if (handle == 0L || Converter.converting) return
        val j = runCatching { JSONObject(Native.status(handle)) }.getOrNull() ?: return
        activeShell?.let { shell -> runCatching { shell.status() }.getOrNull()?.let { j.put("shell", JSONObject(it)) } }
        status = j
    }

    fun bench() = worker.execute {
        if (running || Converter.converting) {
            message = if (running) "أوقف تغيير الصوت المباشر أولًا" else "جارٍ تحويل ملف، انتظر حتى ينتهي أو ألغِه"
            return@execute
        }
        ensureLoaded()?.let {
            message = it
            return@execute
        }
        busy = "جارٍ اختبار الأداء…"
        val r = JSONObject(Native.bench(handle, 20))
        busy = null
        benchResult = if (r.has("error")) r.getString("error") else {
            val be = r.optJSONObject("engine")?.optJSONObject("backends")
            "لكل مقطع %.0f م.ث: المتوسط %.1f م.ث، الأبطأ %.1f م.ث، معدل الزمن الحقيقي %.2f\nHuBERT %.1f · النغمة %.1f · الاسترجاع %.1f · الترميز %.1f · flow %.1f · المُصوّت %.1f · المعالجة اللاحقة %.1f\nالواجهة الخلفية: %s · %d مسار · ملاحظة الأداء %s".format(
                r.getDouble("block_ms"), r.getDouble("avg_ms"), r.getDouble("worst_ms"), r.getDouble("rtf"),
                r.getDouble("hubert_ms"), r.optDouble("f0_ms", 0.0), r.optDouble("index_ms", 0.0), r.optDouble("enc_ms", 0.0),
                r.optDouble("flow_ms", 0.0), r.getDouble("dec_ms"), r.optDouble("post_ms", 0.0),
                be?.toString() ?: "-", r.optInt("threads", 0),
                r.optInt("adpf_threads", 0).let { if (it > 0) "$it مسار" else "غير متاح" },
            )
        }
    }
}
