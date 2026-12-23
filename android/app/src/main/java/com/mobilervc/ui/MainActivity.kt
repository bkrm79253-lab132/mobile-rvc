package com.mobilervc.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.mobilervc.BuildConfig
import com.mobilervc.engine.AppTab
import com.mobilervc.engine.AudioMode
import com.mobilervc.engine.Backend
import com.mobilervc.engine.BaseModelInstaller
import com.mobilervc.engine.Converter
import com.mobilervc.engine.RmvpeInstaller
import com.mobilervc.engine.Recorder
import com.mobilervc.engine.RvcController
import com.mobilervc.engine.Settings
import com.mobilervc.engine.VoiceLibrary
import com.mobilervc.service.VoiceService
import com.mobilervc.shizuku.RootBridge
import com.mobilervc.shizuku.ShellBridge
import com.mobilervc.shizuku.ShizukuBridge
import kotlinx.coroutines.delay
import kotlin.concurrent.thread
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        RvcController.init(this)
        ShellBridge.init()
        setContent {
            // The app ships Arabic only: lay everything out right-to-left.
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                AppTheme { Screen() }
            }
        }
        if (savedInstanceState == null) handleShare(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShare(intent)
    }

    /** .pth / .index / audio opened ("فتح بتطبيق آخر") or shared from QQ, WeChat, file managers... */
    private fun handleShare(intent: Intent?) {
        intent ?: return
        val uris = mutableListOf<Uri>()
        when (intent.action) {
            Intent.ACTION_VIEW -> intent.data?.let { uris += it }
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.let { uris += it }
            Intent.ACTION_SEND_MULTIPLE ->
                IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.let { uris += it }
            else -> return
        }
        intent.clipData?.let { clip -> for (i in 0 until clip.itemCount) clip.getItemAt(i).uri?.let { uris += it } }
        if (uris.isNotEmpty()) RvcController.receiveShared(uris.distinct())
    }

    override fun onResume() {
        super.onResume()
        ShellBridge.refresh()
        RvcController.refreshModels()
    }

    override fun onStart() {
        super.onStart()
        visible = true
    }

    override fun onStop() {
        visible = false
        AudioPreview.stop()
        super.onStop()
    }

    companion object {
        /** In front: a finished file conversion needs no notification. */
        @Volatile var visible = false
    }
}

/** System colours on Android 12+, and controls a little tighter than the 48 dp default. */
@Composable
private fun AppTheme(content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val dark = isSystemInDarkTheme()
    val colors = when {
        Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = colors) {
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 40.dp, content = content)
    }
}

/**
 * Fixed top bar (title, progress of whatever is busy), scrolling settings in collapsible
 * sections, fixed bottom bar (start / stop and the live status): what is happening and the main
 * action stay on screen wherever the settings are scrolled to.
 */
@Composable
private fun Screen() {
    val c = RvcController
    val s = c.settings
    val ctx = LocalContext.current
    val micPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }
    LaunchedEffect(Unit) {
        val need = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) need += Manifest.permission.POST_NOTIFICATIONS
        if (need.any { ContextCompat.checkSelfPermission(ctx, it) != PackageManager.PERMISSION_GRANTED }) micPerm.launch(need.toTypedArray())
    }
    LaunchedEffect(c.running) {
        while (true) {
            c.pollStatus()
            delay(if (c.running) 400 else 2000)
        }
    }
    // When a conversion finishes, play it and say so: he hears the voice before hunting for a button.
    val view = LocalView.current
    LaunchedEffect(Converter.finished) {
        val done = Converter.finished ?: return@LaunchedEffect
        if (AudioPreview.playing != done.file) AudioPreview.toggle(done.file)
        view.announceForAccessibility("خلص التحويل. بسمعك الصوت الجديد دلوقتي.")
    }
    var showImport by remember { mutableStateOf(false) }
    val basePack = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { u -> c.importBasePack { ctx.contentResolver.openInputStream(u)!! } }
    }

    val tab = s.tab
    val scroll = remember(tab) { ScrollState(0) }  // every screen starts at its top
    Scaffold(
        topBar = { TopBar() },
        bottomBar = { if (tab == AppTab.CONVERT) ConvertBar() else BottomBar() },
        containerColor = MaterialTheme.colorScheme.surface,
    ) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(scroll).padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (!c.assetsReady && c.installProgress == null) {
                // lite APKs: the weights listed in weights.json are still to be downloaded
                val need = remember(c.assetsReady, BaseModelInstaller.running) { BaseModelInstaller.need() }
                Panel {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (need != null || BaseModelInstaller.busy) {
                            BaseModelDownload(need) { basePack.launch(arrayOf("application/zip", "*/*")) }
                        } else {
                            Text("النموذج الأساسي مفقود", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Caption("أنشئه بـ tools/build_assets.sh ثم أعد بناء التطبيق، أو استورد حزمة النموذج الأساسي (.zip).")
                            SmallButton("استيراد حزمة النموذج الأساسي", filled = true) { basePack.launch(arrayOf("application/zip", "*/*")) }
                        }
                    }
                }
            }
            ModelSection()
            when (tab) {
                AppTab.CONVERT -> {
                    RecordSection()
                    ConvertResultsSection()
                    AdvancedSection(onImport = { showImport = true })
                }
                AppTab.VIRTUAL_MIC -> {
                    VirtualMicSection()
                    AdvancedSection(onImport = { showImport = true })
                }
                AppTab.LOCAL -> {
                    LocalAudioSection()
                    AdvancedSection(onImport = { showImport = true })
                }
            }
        }
    }
    if (AudioPreview.playing != null) LaunchedEffect(AudioPreview.playing) {
        while (true) {
            AudioPreview.tick()
            delay(200)
        }
    }

    if (showImport) ImportDialog(onDismiss = { showImport = false }) { pth, idx ->
        showImport = false
        c.importModel(pth, idx)
    }
    c.shared?.let { sh -> SharedFilesDialog(sh) }
    Converter.finished?.let { r -> FinishedDialog(r) }
    c.message?.let { msg -> MessageDialog(msg) { c.message = null } }
}

/**
 * Messages can be long (an accelerator's refusal comes with its log): the text scrolls, can be
 * selected, and "نسخ" puts all of it on the clipboard so it can be sent on as text.
 */
@Composable
private fun MessageDialog(msg: String, onClose: () -> Unit) {
    val ctx = LocalContext.current
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClose) { Text("موافق") } },
        dismissButton = {
            if (msg.length > 120) TextButton({
                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                cm.setPrimaryClip(android.content.ClipData.newPlainText("rvc", msg))
            }) { Text("نسخ") }
        },
        text = {
            SelectionContainer {
                Text(msg, Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                    style = if (msg.length > 300) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium)
            }
        },
    )
}

// ---------------------------------------------------------------------------- fixed bars
@Composable
private fun TopBar() {
    val c = RvcController
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.windowInsetsPadding(WindowInsets.statusBars)) {
            Row(Modifier.fillMaxWidth().height(48.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("صوتي", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(8.dp))
                Tag(f0Short(if (c.settings.tab == AppTab.CONVERT) c.settings.convF0Method else c.settings.f0Method))
                Spacer(Modifier.weight(1f))
                MoreInfoMenu()
            }
            TabBar()
            // whatever is in progress (asset install, import, model load, warm-up, benchmark)
            val install = c.installProgress
            val busy = c.busy ?: install?.let { "جارٍ تثبيت النموذج الأساسي (HuBERT / FCPE)…" }
            var shown by remember { mutableStateOf("") }
            if (busy != null) shown = busy
            AnimatedVisibility(busy != null) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(shown, Modifier.weight(1f).padding(start = 16.dp, end = 16.dp, bottom = 6.dp), style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (c.downloading) TextButton(onClick = { c.cancelDownload() }) { Text("إلغاء") }
                    }
                    if (install != null) LinearProgressIndicator(progress = { install }, modifier = Modifier.fillMaxWidth().height(3.dp))
                    else LinearProgressIndicator(Modifier.fillMaxWidth().height(3.dp))
                }
            }
            if (busy == null) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        }
    }
}

@Composable
private fun BottomBar() {
    val c = RvcController
    val ctx = LocalContext.current
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shadowElevation = 8.dp) {
        Column(
            Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (c.running) StatusStrip()
            val busy = c.busy ?: if (Converter.converting) "جارٍ تحويل الملف…" else null
            val shown = if (c.settings.tab == AppTab.VIRTUAL_MIC) AudioMode.VIRTUAL_MIC else AudioMode.LOCAL
            if (c.running && c.runningMode != shown) {
                Caption("شغال دلوقتي على «${modeName(c.runningMode)}». لو عايز تغيره لـ«${modeName(shown)}»، أوقفه الأول وبعدين شغله تاني.")
            }
            if (c.running) {
                FilledTonalButton(
                    onClick = { VoiceService.stop(ctx) }, modifier = Modifier.fillMaxWidth().height(46.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer),
                ) { Text(if (shown == AudioMode.VIRTUAL_MIC) "وقف الميكروفون الافتراضي" else "وقف الاستماع", fontWeight = FontWeight.SemiBold) }
            } else {
                Button(
                    onClick = { VoiceService.start(ctx) }, modifier = Modifier.fillMaxWidth().height(46.dp),
                    enabled = busy == null && c.assetsReady && c.installProgress == null,
                ) {
                    if (busy != null) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(busy, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    } else {
                        Text(if (shown == AudioMode.VIRTUAL_MIC) "شغل الميكروفون الافتراضي" else "شغل الاستماع", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

private fun modeName(m: AudioMode) = if (m == AudioMode.VIRTUAL_MIC) "ميكروفون افتراضي" else "استماع محلي"

/** Live status above the stop button: one line, tap for the details. */
@Composable
private fun StatusStrip() {
    val c = RvcController
    val st = c.status?.takeIf { it.optBoolean("running") }
    val prefs = LocalContext.current.getSharedPreferences("ui", Context.MODE_PRIVATE)
    var details by remember { mutableStateOf(prefs.getBoolean("open_status", false)) }
    val virtual = c.runningMode == AudioMode.VIRTUAL_MIC
    val active = !virtual || c.captureMode != 0
    val small = MaterialTheme.typography.bodySmall
    val dim = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable {
            details = !details
            prefs.edit().putBoolean("open_status", details).apply()
        }.padding(horizontal = 4.dp, vertical = 2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline))
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                if (st == null) {
                    Text("جارٍ التشغيل…", style = MaterialTheme.typography.bodyMedium)
                } else if (!active) {
                    Text("جاهز: يتغيّر الصوت تلقائيًا عندما يبدأ تطبيق آخر التسجيل", style = MaterialTheme.typography.bodyMedium)
                } else {
                    val block = st.optDouble("block_ms")
                    val avg = st.optDouble("infer_avg_ms")
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text("التأخير ", style = small, color = dim)
                        Text("%.0f ms".format(st.optDouble("latency_ms")), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(" الاستنتاج %.0f / %.0f م.ث · معدل الزمن الحقيقي %.2f".format(avg, block, if (block > 0) avg / block else 0.0),
                            style = small, color = dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (virtual && c.captureMode != 0) {
                    Text(if (c.captureMode == 1) "جارٍ تغيير الصوت (وضع الرسائل الصوتية)" else "جارٍ تغيير الصوت (وضع المكالمات)", style = small, color = MaterialTheme.colorScheme.primary)
                }
            }
            Chevron(!details)  // the details open upwards
        }
        st?.optString("error")?.takeIf { it.isNotEmpty() }?.let { Text("خطأ: $it", style = small, color = MaterialTheme.colorScheme.error) }
        // a recording that converts nothing: say so instead of showing a healthy-looking delay
        if (st != null && active && st.optBoolean("capture_expected")) {
            val shell = st.optJSONObject("shell")
            val warn = when {
                st.optDouble("input_age_ms", -1.0) > 1500 -> "لا تصل بيانات من الميكروفون، جارٍ إعادة الاتصال بالالتقاط…"
                st.optDouble("input_zero_ms", 0.0) > 1500 || shell?.optBoolean("app_silenced") == true && c.captureMode == 1 ||
                    shell?.optBoolean("shell_silenced") == true && c.captureMode == 2 ->
                    "الصوت الملتقط صامت تمامًا: الميكروفون مكتوم من النظام أو مشغول بتطبيق آخر"
                shell?.optBoolean("victim_silenced") == true -> "تم كتم تسجيل التطبيق الآخر من النظام (ليس في المقدمة، أو الميكروفون مشغول بتطبيق آخر)"
                else -> null
            }
            if (warn != null) Text(warn, Modifier.padding(start = 16.dp), style = small, color = MaterialTheme.colorScheme.error)
        }
        AnimatedVisibility(details && st != null) {
            Column(Modifier.padding(start = 16.dp, top = 4.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text("تأخير الخوارزمية %.0f م.ث".format(st?.optJSONObject("engine")?.optDouble("latency_ms") ?: 0.0), style = small)
                st?.optJSONObject("stages")?.let {
                    val f0name = f0Short(st?.optJSONObject("engine")?.optString("f0_method") ?: c.settings.f0Method)
                    Text("HuBERT %.0f · %s %.0f · الفهرس %.0f · الترميز %.0f · التدفق %.0f · المُصوّت %.0f م.ث".format(
                        it.optDouble("hubert"), f0name, it.optDouble("f0"), it.optDouble("index"), it.optDouble("enc"), it.optDouble("flow"), it.optDouble("dec")),
                        style = small, color = dim)
                }
                Text("الواجهة الخلفية ${backendSummary(st?.optJSONObject("engine")?.optJSONObject("backends"))}", style = small, color = dim)
                Text("مقاطع متأخرة ${st?.optLong("late_blocks")} · نقص بيانات ${st?.optLong("out_underruns")} · مهمَل ${st?.optLong("dropped_samples")} عينة", style = small, color = dim)
                val reopens = (st?.optLong("input_reopens") ?: 0) + (st?.optLong("output_reopens") ?: 0)
                Text("مستوى الإدخال %.0f د.ب".format(st?.optDouble("input_level_db", -120.0) ?: -120.0) +
                    if (reopens > 0) " · إعادة اتصال الصوت $reopens مرة" else "", style = small, color = dim)
                st?.optJSONObject("shell")?.let { sh ->
                    Text("الحقن: التقاط ${sh.optLong("captured")} / حقن ${sh.optLong("injected")} عينة${sh.optString("error").let { e -> if (e.isNotEmpty()) " · $e" else "" }}",
                        style = small, color = dim)
                }
            }
        }
    }
}

/** {"hubert":"cpu","dec":"native_fp16",...} -> "HuBERT cpu · المُصوّت native_fp16" */
private fun backendSummary(be: org.json.JSONObject?): String =
    if (be == null) "-" else "HuBERT ${be.optString("hubert", "-")} · المُصوّت ${be.optString("dec", "-")}"

// ---------------------------------------------------------------------------- sections
@Composable
private fun ModelSection() {
    val c = RvcController
    val s = c.settings
    val models = c.models
    val current = models.firstOrNull { it.id == s.modelId }
    Section("model", "الصوت اللي هتحول له", summary = current?.name ?: "لسه مختارناش صوت") {
        Caption("اختار الصوت اللي تحب تسمع نفسك بيه.")
        val recents = c.recentModelIds.mapNotNull { id -> models.firstOrNull { it.id == id } }
        if (recents.isNotEmpty()) {
            Caption("آخر الأصوات اللي استخدمتها:")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                recents.forEach { m ->
                    SmallButton(m.name, filled = m.id == s.modelId) { c.update { it.copy(modelId = m.id) } }
                }
            }
        }
        SelectField(
            text = current?.name ?: "لسه مختارناش صوت",
            items = models.map { it.id to it.name },
            placeholder = "لسه مختارناش صوت",
        ) { id -> c.update { st -> st.copy(modelId = id) } }
        LibrarySection()
    }
}

/** The voices that are not inside the app: one line each, one button each. */
@Composable
private fun LibrarySection() {
    val c = RvcController
    val lib = VoiceLibrary
    LaunchedEffect(Unit) { lib.load() }
    val st = lib.state
    if (st !is VoiceLibrary.State.Ready) return
    val have = c.models.map { it.id }.toSet()
    val more = st.voices.filter { v -> !have.contains(v.id) }
    if (more.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Caption("أصوات تانية، بتنزلها مرة واحدة وبتفضل معاك:")
        more.forEach { v ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(v.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                SmallButton(
                    "نزّله (${v.megabytes} ميجا)",
                    enabled = c.busy == null && !c.downloading && !Converter.converting,
                    desc = "بينزّل صوت ${v.name}، حجمه ${v.megabytes} ميجا. بعد ما يخلص هتلاقيه في قائمة الأصوات فوق.",
                ) { c.downloadModel(v.name, v.pthUrl, v.indexUrl, v.pitch) }
            }
        }
    }
}

/** The record, convert and send card: the whole point of the app on one screen. */
@Composable
private fun RecordSection() {
    val c = RvcController
    val conv = Converter
    val rec = Recorder
    val ctx = LocalContext.current
    val model = c.models.firstOrNull { it.id == c.settings.modelId }
    val take = rec.last
    Section("rec", "سجل صوتك", summary = if (rec.recording) "بيسجل دلوقتي" else "اضغط سجل واتكلم") {
        Caption("اضغط سجل، اتكلم عادي، وبعدين اضغط وقف. بعد كده اضغط حول التسجيل.")
        if (rec.recording) {
            Button(
                onClick = { rec.stop() },
                modifier = Modifier.fillMaxWidth().height(48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
            ) { Text("وقف التسجيل، سجلت ${rec.secondsText()}", fontWeight = FontWeight.SemiBold) }
        } else {
            Button(
                onClick = {
                    val dir = java.io.File(ctx.filesDir, "recordings")
                    Recorder.start(dir)?.let { c.message = it }
                },
                modifier = Modifier.fillMaxWidth().height(48.dp),
                enabled = c.busy == null && !conv.converting,
            ) { Text("سجل دلوقتي", fontWeight = FontWeight.SemiBold) }
        }
        rec.error?.let { Caption(it) }
        if (!rec.recording && model != null) {
            SmallButton("جرب صوتك (٣ ثواني)", enabled = !conv.converting && c.busy == null) {
                val dir = java.io.File(ctx.filesDir, "recordings")
                Recorder.start(dir, 3) {
                    val clip = Recorder.last
                    if (clip != null) {
                        conv.useRecording(clip, Recorder.lastSeconds)
                        conv.start(ctx)
                    }
                }?.let { c.message = it }
            }
            Caption("هيسجل ٣ ثواني بس، ويحولها ويشغلها ليك عشان تسمع الصوت قبل ما تسجل حاجة طويلة.")
        }
        if (take != null && !rec.recording) {
            Caption("عندك تسجيل جاهز، مدته ${Converter.clock(rec.lastSeconds)}. اضغط حول التسجيل.")
            if (model == null) {
                Caption("محتاج تنزل صوت الأول. اضغط اختار الصوت من فوق، وبعدين نزل أول صوت في القائمة.")
            } else {
                Button(
                    onClick = {
                        conv.useRecording(take, rec.lastSeconds)
                        conv.start(ctx)?.let { c.message = it }
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    enabled = !conv.converting && c.busy == null,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                ) { Text("حول التسجيل لصوت ${model.name}", fontWeight = FontWeight.SemiBold) }
            }
        }
        if (conv.converting) Caption("بحول صوتك… استنى شوية، وبعد ما يخلص هتلاقي التسجيل تحت.")
    }
}

/** Everything technical, behind one row that says he does not need it. */
@Composable
private fun AdvancedSection(onImport: () -> Unit) {
    Section("adv", "إعدادات متقدمة", summary = "مش محتاج تفتحها في العادي", defaultOpen = false) {
        Caption("مش محتاج تفتحها في العادي. لو الصوت طالع وحش، جرب تغير الطبقة بس.")
        VoiceFileSection(onImport)
        VoiceSection()
        ConvertParamsSection()
        ConvertInputSection()
        PerformanceSection()
    }
}

/** Importing a voice from a file, and attaching its helper file. */
@Composable
private fun VoiceFileSection(onImport: () -> Unit) {
    val c = RvcController
    val models = c.models
    val current = models.firstOrNull { it.id == c.settings.modelId }
    val indexPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val m = c.models.firstOrNull { it.id == c.settings.modelId }
        if (uri != null && m != null) c.attachIndex(m, uri)
    }
    val voicePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) c.importVoiceFiles(uris)
    }
    Section("voicefiles", "ملفات الأصوات", summary = "استيراد صوت من ملف", defaultOpen = false) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            val idle = c.busy == null && !Converter.converting
            SmallButton(
                "إضافة صوت",
                filled = true,
                enabled = c.assetsReady && idle,
                desc = "بتختار ملف الصوت من الموبايل. لو الصوت جايب أجزاء، اختار الأجزاء كلها مع الملف الصغير اللي بيشرحها، والتطبيق بيجمعها ويجهّزها لوحده.",
            ) { voicePicker.launch(arrayOf("*/*")) }
            SmallButton(if (current?.hasIndex == true) "تغيير ملف المساعدة" else "إضافة ملف مساعدة", enabled = current != null && idle) {
                indexPicker.launch(arrayOf("*/*"))
            }
            Spacer(Modifier.weight(1f))
            if (current != null) {
                TextButton(onClick = { c.deleteModel(current) }, enabled = !c.running && !Converter.converting,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("حذف الصوت") }
            }
        }
    }
}


@Composable
private fun VoiceSection() {
    val c = RvcController
    val s = c.settings
    Section("voice", "إعدادات تغيير الصوت", summary = "النغمة %+.0f · الفهرس %.2f".format(s.pitch, s.indexRate)) {
        ParamSlider("النغمة", s.pitch, -16f..16f, 31, "%+.0f".format(s.pitch)) { v -> c.update { it.copy(pitch = v) } }
        ParamSlider("معامل الجنس", s.formant, -2f..2f, 79, "%+.2f".format(s.formant)) { v -> c.update { it.copy(formant = v) } }
        ParamSlider("Index Rate", s.indexRate, 0f..1f, 99, "%.2f".format(s.indexRate)) { v -> c.update { it.copy(indexRate = v) } }
        ParamSlider("معامل الجهارة", s.rmsMixRate, 0f..1f, 99, "%.2f".format(s.rmsMixRate)) { v -> c.update { it.copy(rmsMixRate = v) } }
        ParamSlider("حد الاستجابة", s.threshold, -60f..0f, 59, if (s.threshold <= -60f) "إيقاف" else "%.0f dB".format(s.threshold)) { v -> c.update { it.copy(threshold = v) } }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Label("إزالة الضوضاء")
            FilterChip(s.inputNoiseReduce, { c.update { it.copy(inputNoiseReduce = !it.inputNoiseReduce) } }, label = { Text("الإدخال") })
            FilterChip(s.outputNoiseReduce, { c.update { it.copy(outputNoiseReduce = !it.outputNoiseReduce) } }, label = { Text("الإخراج") })
        }
    }
}

@Composable
private fun PerformanceSection() {
    val c = RvcController
    val s = c.settings
    val providers = c.device?.optJSONArray("providers")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList()
    fun avail(b: Backend) = when (b) {
        Backend.CPU, Backend.NATIVE -> true
        Backend.XNNPACK -> "XnnpackExecutionProvider" in providers
        Backend.GPU -> "WebGpuExecutionProvider" in providers
        Backend.NNAPI -> "NnapiExecutionProvider" in providers
        Backend.QNN_HTP, Backend.QNN_GPU -> "QNNExecutionProvider" in providers
    }
    Section("perf", "التأخير والأداء", summary = "المقطع %.2f ث · %s · %s + %s".format(s.blockTime, f0Short(s.f0Method),
        Backend.of(s.hubertBackend).short, Backend.of(s.decBackend).short),
        defaultOpen = false) {
        Caption("هذه المجموعة تعمل بعد إعادة البدء. كلما صغر طول المقطع قلّ التأخير، لكن يجب أن يزيد على زمن استنتاج المقطع الواحد.")
        F0MethodField(s.f0Method) { id -> c.update { it.copy(f0Method = id) } }
        ParamSlider("طول المقطع", s.blockTime, 0.1f..1.0f, 89, "%.2f s".format(s.blockTime)) { v -> c.update { it.copy(blockTime = (v * 100).roundToInt() / 100f) } }
        ParamSlider("تلاشي الدخول والخروج", s.crossfadeTime, 0.01f..0.15f, 13, "%.2f s".format(s.crossfadeTime)) { v -> c.update { it.copy(crossfadeTime = (v * 100).roundToInt() / 100f) } }
        ParamSlider("استنتاج إضافي", s.extraTime, 0.05f..3.0f, 58, "%.2f s".format(s.extraTime)) { v -> c.update { it.copy(extraTime = (v * 100).roundToInt() / 100f) } }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Label("HuBERT")
            SelectField(Backend.of(s.hubertBackend).label, Backend.entries.filter { it != Backend.NATIVE && avail(it) }.map { it.id to it.label },
                Modifier.weight(1f)) { id -> c.update { it.copy(hubertBackend = id) } }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Label("المُصوّت")
            SelectField(Backend.of(s.decBackend).label, Backend.entries.filter { avail(it) }.map { it.id to it.label },
                Modifier.weight(1f)) { id -> c.update { it.copy(decBackend = id) } }
        }
        val auto = Settings.autoThreads(c.device?.optJSONArray("big_cores")?.length() ?: 0)
        ParamSlider("مسارات CPU", s.threads.toFloat(), 0f..8f, 7, if (s.threads == 0) "تلقائي $auto" else "${s.threads}") { v -> c.update { it.copy(threads = v.roundToInt()) } }
        SwitchRow("FP16 نصف دقة", "أصلي NEON / GPU / NPU", s.fp16) { v -> c.update { it.copy(fp16 = v) } }
        SwitchRow("استمرارية طور NSF بين المقاطع", "ميزة تجريبية", s.phaseLock) { v -> c.update { it.copy(phaseLock = v) } }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallButton("اختبار الأداء", enabled = !c.running && c.busy == null && !Converter.converting && s.modelId.isNotEmpty()) { c.bench() }
            if (c.benchResult == null) Caption("قياس زمن استنتاج كل مقطع")
        }
        c.benchResult?.let {
            Text(it, Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(10.dp),
                style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun LocalAudioSection() {
    val c = RvcController
    val s = c.settings
    Section("audio", "استماع محلي", summary = if (s.passthrough) "بتسمع نفسك" else "بتسمع الصوت المتغير") {
        Caption("ده بيخليك تسمع صوتك المتغير في السماعة وانت بتتكلم. البس السماعة الأول عشان ما يحصلش صفير، وبعدين اضغط شغل الاستماع.")
        ParamSlider("علو الصوت في السماعة", s.outputGain, 0f..3f, 29, "%.1f×".format(s.outputGain)) { v -> c.update { it.copy(outputGain = v) } }
        Segmented(listOf("تسمع الصوت المتغير", "تسمع صوتك الحقيقي كمان"), if (s.passthrough) 1 else 0) { i -> c.update { it.copy(passthrough = i == 1) } }
    }
}

@Composable
private fun VirtualMicSection() {
    val c = RvcController
    val s = c.settings
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    // rooted devices need no Shizuku: the service then runs as root through su
    val root = RootBridge.available
    val shizukuOk = ShellBridge.shizukuUsable
    Section("vmic", "ميكروفون افتراضي", summary = if (ShellBridge.usable) "جاهز" else "محتاج خطوة منك") {
        Caption("ده بيخلي واتساب يسمع صوتك المتغير في المكالمات والرسائل الصوتية. شغله الأول، وبعدين افتح واتساب وسجل عادي.")
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 32.dp)) {
            Label("التطبيق المساعد")
            Text(ShellBridge.shizukuText + if (root && !shizukuOk) " · لا يلزم مع وجود Root" else "", Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                color = when {
                    shizukuOk -> cs.onSurface
                    root -> cs.onSurfaceVariant
                    else -> cs.error
                })
            if (ShizukuBridge.state == ShizukuBridge.State.NO_PERMISSION) SmallButton("اسمح له يشتغل", filled = !root) { ShizukuBridge.requestPermission() }
            if (ShizukuBridge.state == ShizukuBridge.State.NOT_RUNNING && !root) {
                SmallButton("نزّل التطبيق ده", filled = true, desc = "بيفتح جوجل بلاي على صفحة التطبيق المساعد اللي التطبيق محتاجه عشان يغيّر الصوت في واتساب. نزّله، افتحه مرة واحدة، وبعدين ارجع هنا.") { openPlayStore(ctx, ASSISTANT_APP_ID) }
            }
        }
        if (root) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 32.dp)) {
            Label("Root")
            val st = RootBridge.state
            Text(if (st == RootBridge.State.AVAILABLE && shizukuOk) "متاح (يُفضَّل التطبيق المساعد)" else RootBridge.stateText, Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium, color = if (st == RootBridge.State.DENIED) cs.error else cs.onSurface)
            if (!shizukuOk && (st == RootBridge.State.AVAILABLE || st == RootBridge.State.DENIED)) {
                SmallButton(if (st == RootBridge.State.DENIED) "إعادة المحاولة" else "اسمح له يشتغل", filled = true, enabled = !c.running) {
                    thread(name = "rvc-root") { ShellBridge.connectRoot(ctx) }
                }
            }
        }
        if (root && RootBridge.state == RootBridge.State.DENIED) RootBridge.error?.let { Caption("فشل تشغيل Root: $it") }
        // No path at all on this Android version: say it here, before he presses start.
        if (!root && android.os.Build.VERSION.SDK_INT < 33) {
            Text(ShellBridge.NEEDS_ANDROID_13, style = MaterialTheme.typography.bodyMedium, color = cs.error)
        }
        SwitchRow("استماع محلي في نفس الوقت", "تسمع صوتك المتغيّر أيضًا", s.monitor) { v -> c.update { it.copy(monitor = v) } }
        SwitchRow("ضجيج خفيف يمنع الصمت", "عندما لا تتكلم لا يُرسَل صمت تام، حتى لا يُحسب التسجيل بلا صوت فيتوقف", s.comfortNoise) { v -> c.update { it.copy(comfortNoise = v) } }
        if (s.comfortNoise) {
            ParamSlider("مستوى الضجيج الخفيف", s.comfortNoiseDb, -80f..-40f, 39, "%.0f dB".format(s.comfortNoiseDb)) { v -> c.update { it.copy(comfortNoiseDb = v) } }
        }
        Explain("شرح الميكروفون الافتراضي",
            "عندما يسجّل تطبيق مثل واتساب أو تيليجرام يصله الصوت المتغيّر تلقائيًا، وفي بقية الوقت لا يُشغل الميكروفون. في أول كل تسجيل نحو 0.4–0.6 ثانية بلا صوت بشري (لن يظهر صوتك الحقيقي)، وكلما صغر طول المقطع قصرت هذه الفترة.\n" +
                "عند تشغيل إزالة الضوضاء أو حد الاستجابة يكون الخرج صامتًا تمامًا أثناء عدم الكلام، وبعض التطبيقات تعتبر ذلك عطلًا في الميكروفون فتُنهي التسجيل فورًا؛" +
                "خيار الضجيج الخفيف يضيف طبقة ضجيج مثل غرفة هادئة على طول التسجيل (الافتراضي −60 د.ب، ارفعه إن استمر الانقطاع)، ويعمل بعد إعادة البدء.\n" +
                "محتاج تطبيق مساعد يشتغل في الخلفية. نزّله مرة واحدة من الزرار اللي فوق، افتحه مرة واحدة، وبعدين ارجع هنا.\n" +
                "من أندرويد ١٣ وأحدث بيكفي التطبيق المساعد. قبل كده الحاجة دي مش هتشتغل، والتسجيل والتحويل والبعث شغالين عادي.\n" +
                "أول مرة هيفتح حاجة اسمها «ميكروفون RVC الافتراضي» وبتشتغل في الخلفية عشان واتساب يسمع الصوت المتغيّر، ومش بتقرا حاجة على الشاشة.")
        ParamSlider("علو الصوت في السماعة", s.outputGain, 0f..3f, 29, "%.1f×".format(s.outputGain)) { v -> c.update { it.copy(outputGain = v) } }
        Segmented(listOf("تسمع الصوت المتغير", "تسمع صوتك الحقيقي كمان"), if (s.passthrough) 1 else 0) { i -> c.update { it.copy(passthrough = i == 1) } }
    }
}

// ---------------------------------------------------------------------------- tabs
/**
 * The three screens, always at the top: the selected tab is filled with the primary colour; a
 * dot marks the mode that is running, the percentage a file that is converting.
 */
@Composable
private fun TabBar() {
    val c = RvcController
    val cs = MaterialTheme.colorScheme
    val tabs = listOf(AppTab.CONVERT to "سجل صوتك", AppTab.VIRTUAL_MIC to "ميكروفون افتراضي", AppTab.LOCAL to "استماع محلي")
    Row(
        Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 8.dp).clip(RoundedCornerShape(14.dp))
            .background(cs.surfaceContainerHighest).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        tabs.forEach { (tab, label) ->
            val on = c.settings.tab == tab
            val bg by animateColorAsState(if (on) cs.primary else Color.Transparent, label = "tab")
            val fg = if (on) cs.onPrimary else cs.onSurfaceVariant
            val active = when (tab) {
                AppTab.LOCAL -> c.running && c.runningMode == AudioMode.LOCAL
                AppTab.VIRTUAL_MIC -> c.running && c.runningMode == AudioMode.VIRTUAL_MIC
                AppTab.CONVERT -> Converter.converting
            }
            Row(
                Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(10.dp)).background(bg)
                    .selectable(selected = on, role = Role.Tab) { c.selectTab(tab) },
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (active) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(if (on) cs.onPrimary else cs.primary))
                    Spacer(Modifier.width(5.dp))
                }
                Text(label, style = MaterialTheme.typography.titleSmall, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                    color = fg, maxLines = 1)
                if (tab == AppTab.CONVERT && Converter.converting && Converter.progress > 0f) {
                    Text(" %d%%".format((Converter.progress * 100).roundToInt()), style = MaterialTheme.typography.labelSmall, color = fg)
                }
            }
        }
    }
}

/** The lite APKs' one-click download of HuBERT and FCPE (the card goes away once they are built). */
@Composable
private fun BaseModelDownload(need: BaseModelInstaller.Need?, onImport: () -> Unit) {
    Text("نزّل الحاجة الناقصة", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    val total = need?.total ?: 0L
    Caption("فاضل تنزيل واحد حجمه %.0f ميجا، وبيعمل كل حاجة لوحده. اضغط «نزّل دلوقتي» واستنى لحد ما يخلص. لو النت قطع، بيكمل من مكانه.".format(total / 1e6))
    if (!BaseModelInstaller.running) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val resume = (need?.partial ?: 0L) > 0
            SmallButton(if (resume) "كمّل التنزيل (%.0f ميجا)".format(need!!.partial / 1e6) else "نزّل دلوقتي (%.0f ميجا)".format(total / 1e6), filled = true, desc = if (resume) "بيكمّل التنزيل من المكان اللي وقف عنده، وبعد ما يخلص التطبيق يشتغل عادي." else "بيبدأ تنزيل حجمه %.0f ميجا. اضغط عليه واستنى لحد ما يخلص.".format(total / 1e6)) {
                BaseModelInstaller.download()
            }
            TextButton(onClick = onImport) { Text("استيراد حزمة النموذج") }
        }
        return
    }
    // the files download at the same time: one line each
    BaseModelInstaller.items.forEach { (label, item) ->
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            when (item) {
                is BaseModelInstaller.Item.Downloading -> {
                    LinearProgressIndicator(progress = { if (item.total > 0) (item.done.toFloat() / item.total).coerceIn(0f, 1f) else 0f },
                        modifier = Modifier.fillMaxWidth().height(3.dp))
                    Caption(if (item.source.isEmpty()) "$label: جارٍ الاتصال…"
                        else "%s: تنزيل من %s  %.0f / %.0f م.ب".format(label, item.source, item.done / 1e6, item.total / 1e6))
                }
                BaseModelInstaller.Item.Building -> {
                    LinearProgressIndicator(Modifier.fillMaxWidth().height(3.dp))
                    Caption("$label: التحقق والتثبيت…")
                }
                BaseModelInstaller.Item.Done -> Caption("$label: تم")
                is BaseModelInstaller.Item.Failed -> Caption(item.reason)
            }
        }
    }
    Row {
        Spacer(Modifier.weight(1f))
        TextButton(onClick = { BaseModelInstaller.cancel() }) { Text("إيقاف مؤقت") }
    }
}

// ---------------------------------------------------------------------------- pitch method
private fun f0Methods() = listOf(
    "fcpe" to "FCPE (الافتراضي، سريع ودقيق)",
    "pm" to "PM (الأقل استهلاكًا للبطارية، يتأثر بالضوضاء)",
    "harvest" to "Harvest (أبطأ)",
    "rmvpe" to if (RmvpeInstaller.ready) "RMVPE (الأدق)" else "RMVPE (الأدق، يحتاج تنزيلًا)",
)

private fun f0Short(id: String) = when (id) {
    "pm" -> "PM"
    "harvest" -> "Harvest"
    "rmvpe" -> "RMVPE"
    else -> "FCPE"
}

/** RVC's 音高算法 choice, with the RMVPE download when that one is picked. */
@Composable
private fun F0MethodField(value: String, onSelect: (String) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Label("خوارزمية النغمة")
        val methods = f0Methods()
        SelectField(methods.firstOrNull { it.first == value }?.second ?: value, methods, Modifier.weight(1f), onSelect = onSelect)
    }
    if (value == "rmvpe" || RmvpeInstaller.busy) RmvpeRow()
    Explain("شرح خوارزمية النغمة",
        "FCPE: الافتراضي، سريع ودقيق.\n" +
            "PM: لا يكاد يستهلك المعالج والذاكرة، مناسب للهواتف التي لا تشغّل FCPE؛ لكنه يخطئ في النغمة في الأماكن الصاخبة.\n" +
            "Harvest: خوارزمية تقليدية، مستقرة في الهدوء لكنها أبطأ من FCPE عدة مرات، والفرق يظهر أكثر في الملفات الطويلة.\n" +
            "RMVPE: الأدق وأفضل مقاومة للضوضاء، لكن حسابه نحو 5 أضعاف FCPE ويستهلك عند التحميل نحو 0.4–0.8 جيجابايت ذاكرة إضافية، لذلك يُنصح بالهواتف القوية." +
            "النموذج حجمه 181 ميجا، ومش جوه التطبيق، وبينزل مرة واحدة. لو النت قطع، بيكمل من مكانه.")
}

@Composable
private fun RmvpeRow() {
    when (val st = RmvpeInstaller.state) {
        is RmvpeInstaller.State.Absent -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val resume = st.partial > 0
            Caption(if (resume) "نزل %.0f من %.0f ميجا".format(st.partial / 1e6, RmvpeInstaller.SIZE / 1e6) else st.reason, Modifier.weight(1f))
            // also while a lite APK's base models download: it needs only the graph template
            SmallButton(if (resume) "كمّل التنزيل" else "نزّله دلوقتي (181 ميجا)", filled = true, enabled = RmvpeInstaller.canInstall) { RmvpeInstaller.download() }
        }
        is RmvpeInstaller.State.Downloading -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            LinearProgressIndicator(progress = { (st.done.toFloat() / st.total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Caption("بينزل… %.0f من %.0f ميجا".format(st.done / 1e6, st.total / 1e6), Modifier.weight(1f))
                TextButton(onClick = { RmvpeInstaller.cancel() }) { Text("إيقاف مؤقت") }
            }
        }
        RmvpeInstaller.State.Verifying, RmvpeInstaller.State.Installing -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            LinearProgressIndicator(Modifier.fillMaxWidth().height(3.dp))
            Caption(if (st == RmvpeInstaller.State.Verifying) "بنتأكد من الملف…" else "بنجهّزه…")
        }
        RmvpeInstaller.State.Ready -> Row(verticalAlignment = Alignment.CenterVertically) {
            Caption("تم التنزيل (181 ميجا)", Modifier.weight(1f))
            TextButton(onClick = { RmvpeInstaller.delete() }, enabled = !RvcController.running && !Converter.converting,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("حذف") }
        }
    }
}

// ---------------------------------------------------------------------------- file conversion
@Composable
private fun ConvertInputSection() {
    val conv = Converter
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { conv.pick(it) } }
    val input = conv.input
    Section("cin", "ملف صوت", summary = input?.name ?: "لم يُختر") {
        if (input != null) {
            Text(input.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Caption("${Converter.clock(input.durationS)} · ${input.info}")
            PlayProgress(input.file)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallButton(if (AudioPreview.playing == input.file) "إيقاف الاستماع" else "سماع الأصل") { AudioPreview.toggle(input.file) }
                SmallButton("اختيار ملف آخر", enabled = !conv.staging && !conv.converting) { pick.launch(arrayOf("audio/*", "video/*", "application/ogg")) }
            }
        } else {
            Caption("اختر أغنية أو تسجيلًا أو فيديو لتغيير الصوت (mp3، m4a، wav، flac، ogg، amr، أو الصوت من فيديو).")
            SmallButton("اختيار ملف صوت", filled = true, enabled = !conv.staging) { pick.launch(arrayOf("audio/*", "video/*", "application/ogg")) }
        }
        if (conv.staging) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Caption("قراءة الملف…")
            }
        }
        Explain("الفتح من تطبيق آخر",
            "من واتساب أو مدير الملفات أو مسجل الصوت أو مشغل الموسيقى، اختر للصوت «فتح بتطبيق آخر» أو «مشاركة»، ثم اختر «تغيير الصوت بصوتي»،" +
                "فيفتح هنا ويُحمَّل الملف. الرسائل الصوتية في واتساب بترميز SILK لا يفكّه النظام، فحوّلها أولًا إلى mp3 أو ما شابه.")
    }
}

@Composable
private fun ConvertParamsSection() {
    val c = RvcController
    val s = c.settings
    Section("cparams", "إعدادات التحويل", summary = "الطبقة %+d · الاسترجاع %.2f · %s".format(s.convPitch, s.convIndexRate, s.convFormat.uppercase())) {
        ParamSlider("تغيير الطبقة", s.convPitch.toFloat(), -24f..24f, 47, "%+d".format(s.convPitch)) { v -> c.update { it.copy(convPitch = v.roundToInt()) } }
        F0MethodField(s.convF0Method) { id -> c.update { it.copy(convF0Method = id) } }
        ParamSlider("نسبة الاسترجاع", s.convIndexRate, 0f..1f, 99, "%.2f".format(s.convIndexRate)) { v -> c.update { it.copy(convIndexRate = v) } }
        ParamSlider("دمج مستوى الصوت", s.convRmsMix, 0f..1f, 99, "%.2f".format(s.convRmsMix)) { v -> c.update { it.copy(convRmsMix = v) } }
        ParamSlider("حماية الحروف المهموسة", s.convProtect, 0f..0.5f, 49, if (s.convProtect >= 0.5f) "إيقاف" else "%.2f".format(s.convProtect)) { v ->
            c.update { it.copy(convProtect = v) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Label("صيغة الإخراج")
            Box(Modifier.weight(1f)) {
                Segmented(listOf("WAV بلا فقد", "M4A حجم أصغر"), if (s.convFormat == "m4a") 1 else 0) { i ->
                    c.update { it.copy(convFormat = if (i == 1) "m4a" else "wav") }
                }
            }
        }
        Explain("شرح الإعدادات",
            "يعالج الملف كاملًا مثل «استنتاج النموذج» في RVC WebUI وبنفس القيم الافتراضية (خوارزمية النغمة الافتراضية FCPE).\n" +
                "تغيير الطبقة: بعدد الأنصاف، رفع أوكتاف +12 وخفضه −12، ولتحويل صوت رجل إلى امرأة يُستخدم عادة +12.\n" +
                "نسبة الاسترجاع: مقدار استبدال سمات الصوت بفهرس النموذج (.index)، وكلما ارتفعت صار الصوت أقرب إلى الهدف، وإن زادت جدًا قد يصبح النطق غير واضح؛ ولا أثر لها إن لم يكن للنموذج فهرس.\n" +
                "دمج مستوى الصوت: كلما اقترب من 1 حافظ على تقلّبات مستوى صوت النموذج، وكلما اقترب من 0 تبع الصوت الأصلي.\n" +
                "حماية الحروف المهموسة: تحمي الحروف المهموسة وأنفاس الكلام وتقلل التمزق الإلكتروني؛ و0.5 تعني إيقافها.\n" +
                "WAV يُخرج بمعدل عينات النموذج كما في RVC، وM4A (AAC) حجمه نحو عُشر WAV وهو المناسب للإرسال.\n" +
                "مسارات CPU و FP16 من «التأخير والأداء» تُستخدم هنا أيضًا، ويمكن قفل الشاشة أو الانتقال لتطبيق آخر أثناء التحويل.")
    }
}

@Composable
private fun ConvertResultsSection() {
    val results = Converter.results
    Section("cresults", "التسجيلات", summary = if (results.isEmpty()) "لسه مفيش" else "${results.size} تسجيل") {
        if (results.isEmpty()) {
            Caption("التسجيلات اللي حولتها هتلاقيها هنا. اضغط اسمع التسجيل تسمعه، أو ابعت في واتساب تبعته.")
        }
        results.forEachIndexed { i, r ->
            if (i > 0) HorizontalDivider(Modifier.padding(vertical = 4.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            ResultRow(r)
        }
    }
}

private fun sizeText(bytes: Long) = if (bytes >= 1 shl 20) "%.1f MB".format(bytes / 1048576.0) else "%d KB".format(bytes / 1024)

@Composable
private fun ResultRow(r: Converter.Result, showDelete: Boolean = true) {
    val ctx = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(r.file.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Caption("${Converter.clock(r.durationS)} · ${sizeText(r.size)} · صوت ${r.model}")
        PlayProgress(r.file)
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { AudioPreview.toggle(r.file) }) { Text(if (AudioPreview.playing == r.file) "وقف السماع" else "اسمع التسجيل") }
            TextButton(onClick = { runCatching { Converter.sendToWhatsApp(ctx, r) }.onFailure { RvcController.message = "تعذّرت المشاركة: ${it.message}" } }) { Text("ابعت في واتساب") }
            TextButton(onClick = { Converter.saveToMusic(r) }) { Text("احفظ في الموسيقى") }
            Spacer(Modifier.weight(1f))
            if (showDelete) {
                TextButton(onClick = {
                    if (AudioPreview.playing == r.file) AudioPreview.stop()
                    Converter.delete(r)
                }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("حذف") }
            }
        }
    }
}

/** Position of the file that is playing, when it is this one. */
@Composable
private fun PlayProgress(f: java.io.File) {
    if (AudioPreview.playing != f) return
    val d = AudioPreview.durationMs.coerceAtLeast(1)
    Row(verticalAlignment = Alignment.CenterVertically) {
        LinearProgressIndicator(progress = { AudioPreview.positionMs.toFloat() / d }, modifier = Modifier.weight(1f).height(3.dp))
        Spacer(Modifier.width(8.dp))
        Caption("${Converter.clock(AudioPreview.positionMs / 1000.0)} / ${Converter.clock(d / 1000.0)}")
    }
}

/** Bottom bar of the conversion screen: start, progress and cancel, or why it cannot start. */
@Composable
private fun ConvertBar() {
    val c = RvcController
    val conv = Converter
    val ctx = LocalContext.current
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shadowElevation = 8.dp) {
        Column(
            Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            when {
                c.running -> {
                    Caption("في حاجة شغالة دلوقتي. أوقفها الأول عشان تحول تسجيل.")
                    FilledTonalButton(
                        onClick = { VoiceService.stop(ctx) }, modifier = Modifier.fillMaxWidth().height(46.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer),
                    ) { Text("إيقاف تغيير الصوت المباشر", fontWeight = FontWeight.SemiBold) }
                }
                conv.converting -> {
                    val p = conv.progress
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(if (p <= 0f) "بحول صوتك…" else "بحول صوتك… %d%%".format((p * 100).roundToInt()),
                                style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            if (p <= 0f) LinearProgressIndicator(Modifier.fillMaxWidth().height(4.dp))
                            else LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth().height(4.dp))
                            val elapsed = (SystemClock.elapsedRealtime() - conv.startedAt) / 1000.0
                            Caption(if (p > 0.1f) "مضى ${Converter.clock(elapsed)} · الباقي نحو ${Converter.clock(elapsed * (1 - p) / p)}"
                                else "مضى ${Converter.clock(elapsed)}")
                        }
                        Spacer(Modifier.width(12.dp))
                        OutlinedButton(onClick = { conv.cancel() }) { Text("إلغاء") }
                    }
                }
                else -> {
                    val model = c.models.firstOrNull { it.id == c.settings.modelId }
                    val why = when {
                        !c.assetsReady -> "الملفات الأساسية لسه بتتظبط، استنى شوية"
                        model == null -> "محتاج تنزل صوت الأول"
                        conv.input == null -> "سجل صوتك الأول"
                        else -> null
                    }
                    Button(
                        onClick = { conv.start(ctx)?.let { c.message = it } }, modifier = Modifier.fillMaxWidth().height(46.dp),
                        enabled = why == null && c.busy == null && !conv.staging && c.installProgress == null,
                    ) { Text(why ?: "حول التسجيل", fontWeight = FontWeight.SemiBold) }
                }
            }
        }
    }
}

@Composable
private fun FinishedDialog(r: Converter.Result) {
    val close = {
        if (AudioPreview.playing == r.file) AudioPreview.stop()
        Converter.finished = null
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("تم التحويل") },
        text = { ResultRow(r, showDelete = false) },
        confirmButton = { TextButton(onClick = close) { Text("إغلاق") } },
    )
}

@Composable
private fun ImportDialog(
    initialPth: Uri? = null,
    initialIndex: Uri? = null,
    title: String = "استيراد صوت RVC",
    onDismiss: () -> Unit,
    onImport: (Uri, Uri?) -> Unit,
) {
    var pth by remember { mutableStateOf(initialPth) }
    var idx by remember { mutableStateOf(initialIndex) }
    val store = RvcController.store
    val pickPth = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { pth = it }
    val pickIdx = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { idx = it }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("استخدم نموذج الاستنتاج الذي يصدّره RVC WebUI (weights/*.pth) مع added_*.index مباشرة، بلا تحويل.")
                OutlinedButton(onClick = { pickPth.launch(arrayOf("*/*")) }) { Text(pth?.let { store.displayName(it) } ?: "اختيار ملف .pth") }
                OutlinedButton(onClick = { pickIdx.launch(arrayOf("*/*")) }) { Text(idx?.let { store.displayName(it) } ?: "اختيار ملف .index (اختياري)") }
            }
        },
        confirmButton = { TextButton(onClick = { pth?.let { onImport(it, idx) } }, enabled = pth != null) { Text("استيراد") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
    )
}

/** Files received from another app: a .pth opens the prefilled import dialog; a lone .index
 *  can be attached to an existing model or imported together with a .pth picked now. */
@Composable
private fun SharedFilesDialog(sh: RvcController.SharedFiles) {
    val c = RvcController
    val pthUri = sh.pth?.let { Uri.fromFile(it) }
    val idxUri = sh.index?.let { Uri.fromFile(it) }
    var asNewModel by remember(sh) { mutableStateOf(sh.pth != null) }
    if (asNewModel) {
        ImportDialog(initialPth = pthUri, initialIndex = idxUri, title = "استيراد الصوت المستلم", onDismiss = { c.clearShared() }) { p, i ->
            c.importModel(p, i)
            c.clearShared()
        }
        return
    }
    val models = c.models
    AlertDialog(
        onDismissRequest = { c.clearShared() },
        title = { Text("تم استلام ملف فهرس") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${sh.index?.name}\nاختر الصوت الذي تُضاف إليه هذه الفهرسة (يجب أن يتوافق الفهرس مع الصوت):")
                if (models.isEmpty()) Text("لا يوجد صوت بعد، استورده مع ملف .pth.", style = MaterialTheme.typography.bodySmall)
                models.forEach { m ->
                    OutlinedButton(onClick = {
                        idxUri?.let { c.attachIndex(m, it) }
                        c.clearShared()
                    }, modifier = Modifier.fillMaxWidth()) {
                        Text("${m.name} (${m.version}, ${m.sampleRate / 1000}k${if (m.hasIndex) "، استبدال الفهرس الحالي" else ""})")
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { asNewModel = true }) { Text("اختيار .pth للاستيراد معه") } },
        dismissButton = { TextButton(onClick = { c.clearShared() }) { Text("إلغاء") } },
    )
}

private const val REPO_URL = "https://github.com/nasuiyile/mobile-rvc"
private const val BILIBILI_UID = "79356601"
private const val BILIBILI_URL = "https://space.bilibili.com/$BILIBILI_UID"
/** Opens the profile page inside the Bilibili app; falls back to the web page when the app isn't installed. */
private const val BILIBILI_APP_URL = "bilibili://space/$BILIBILI_UID"
private const val RVC_URL = "https://github.com/RVC-Project/Retrieval-based-Voice-Conversion-WebUI"

/** Top-right "⋮" menu: project links and version. */
@Composable
private fun MoreInfoMenu() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var open by remember { mutableStateOf(false) }
    fun openUrl(url: String, appUrl: String? = null) {
        open = false
        val view = { u: String -> ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u))) }
        runCatching { view(appUrl ?: url) }
            .recoverCatching { if (appUrl != null) view(url) else throw it }
            .onFailure { RvcController.message = "تعذّر فتح الرابط: $url" }
    }
    @Composable
    fun LinkItem(title: String, subtitle: String, url: String, appUrl: String? = null) = DropdownMenuItem(
        text = {
            Column {
                Text(title)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        onClick = { openUrl(url, appUrl) },
    )
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.semantics { contentDescription = "مزيد من المعلومات" }) {
            Text("⋮", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            LinkItem("GitHub: امنح نجمة", "nasuiyile/mobile-rvc", REPO_URL)
            LinkItem("المطوّر الأصلي على GitHub", "space.bilibili.com/$BILIBILI_UID", BILIBILI_URL, BILIBILI_APP_URL)
            LinkItem("مشروع RVC الأصلي", "RVC-Project/Retrieval-based-Voice-Conversion-WebUI", RVC_URL)
            HorizontalDivider()
            DropdownMenuItem(text = { Text("الإصدار ${BuildConfig.VERSION_NAME}") }, onClick = {}, enabled = false)
        }
    }
}

// ---------------------------------------------------------------------------- building blocks
@Composable
private fun Panel(content: @Composable () -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, content = content)
}

/** A card that folds down to its title and a one-line summary; the state is remembered. */
@Composable
private fun Section(key: String, title: String, summary: String, defaultOpen: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    val prefs = LocalContext.current.getSharedPreferences("ui", Context.MODE_PRIVATE)
    var open by remember { mutableStateOf(prefs.getBoolean("open_$key", defaultOpen)) }
    Panel {
        Column {
            Row(
                Modifier.fillMaxWidth().clickable(role = Role.Button) {
                    open = !open
                    prefs.edit().putBoolean("open_$key", open).apply()
                }.padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(if (open) "" else summary, Modifier.weight(1f).padding(horizontal = 10.dp), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End)
                Chevron(open)
            }
            AnimatedVisibility(open) {
                Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp), content = content)
            }
        }
    }
}

/** Points down, turns up when open. */
@Composable
private fun Chevron(open: Boolean) {
    val turn by animateFloatAsState(if (open) 180f else 0f, label = "chevron")
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(Modifier.size(18.dp).rotate(turn)) {
        val w = size.width
        val h = size.height
        val stroke = 1.8.dp.toPx()
        drawLine(color, Offset(w * 0.25f, h * 0.38f), Offset(w * 0.5f, h * 0.64f), stroke, StrokeCap.Round)
        drawLine(color, Offset(w * 0.5f, h * 0.64f), Offset(w * 0.75f, h * 0.38f), stroke, StrokeCap.Round)
    }
}

private val LabelWidth = 76.dp

/** Left column of a settings row. */
@Composable
private fun Label(text: String) {
    Text(text, Modifier.width(LabelWidth), style = MaterialTheme.typography.bodyMedium, maxLines = 2, lineHeight = 16.sp)
}

@Composable
private fun Caption(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Tag(text: String) {
    Text(text, Modifier.clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.secondaryContainer).padding(horizontal = 6.dp, vertical = 2.dp),
        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
}

/** One row: label, slider, value. The slider snaps to `steps` intermediate positions. */
@Composable
private fun ParamSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, steps: Int, text: String, onChange: (Float) -> Unit) {
    Row(Modifier.fillMaxWidth().height(36.dp), verticalAlignment = Alignment.CenterVertically) {
        Label(label)
        val span = range.endInclusive - range.start
        SlimSlider(label, value, range, Modifier.weight(1f)) { v ->
            val n = (steps + 1).coerceAtLeast(1)
            onChange(range.start + ((v - range.start) / span * n).roundToInt() * span / n)
        }
        Text(text, Modifier.width(60.dp), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.End, maxLines = 1)
    }
}

/**
 * A slider drawn slim (4 dp track, 18 dp round thumb) so that rows can sit close together;
 * Material's own thumb is 44 dp tall. Tap anywhere on the track or drag horizontally; vertical
 * drags still scroll the page.
 */
@Composable
private fun SlimSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, modifier: Modifier = Modifier, onChange: (Float) -> Unit) {
    val active = MaterialTheme.colorScheme.primary
    val inactive = MaterialTheme.colorScheme.surfaceContainerHighest
    val span = range.endInclusive - range.start
    val frac = if (span > 0) ((value - range.start) / span).coerceIn(0f, 1f) else 0f
    val thumb = with(LocalDensity.current) { 9.dp.toPx() }  // radius: the track is inset by it
    val set by rememberUpdatedState(onChange)
    var width by remember { mutableStateOf(1) }
    var dragX by remember { mutableStateOf(0f) }
    fun valueAt(x: Float) = range.start + ((x - thumb) / (width - 2 * thumb).coerceAtLeast(1f)).coerceIn(0f, 1f) * span
    Canvas(
        modifier.height(36.dp)
            .onSizeChanged { width = it.width }
            .semantics {
                contentDescription = "$label، اسحب يمين أو شمال لتغيير القيمة"
                progressBarRangeInfo = ProgressBarRangeInfo(value, range)
                setProgress { v -> set(v.coerceIn(range)); true }
            }
            .pointerInput(range) { detectTapGestures { o -> set(valueAt(o.x)) } }
            .draggable(
                rememberDraggableState { d ->
                    dragX += d
                    set(valueAt(dragX))
                },
                Orientation.Horizontal, onDragStarted = { o -> dragX = o.x },
            ),
    ) {
        val y = size.height / 2
        val x0 = thumb
        val x1 = size.width - thumb
        val x = x0 + (x1 - x0) * frac
        val track = 4.dp.toPx()
        drawLine(inactive, Offset(x0, y), Offset(x1, y), track, StrokeCap.Round)
        drawLine(active, Offset(x0, y), Offset(x, y), track, StrokeCap.Round)
        drawCircle(active, thumb, Offset(x, y))
    }
}

/** The whole row toggles. */
@Composable
private fun SwitchRow(label: String, hint: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 40.dp).clip(RoundedCornerShape(8.dp))
            .semantics { contentDescription = label + (hint?.let { ". $it" } ?: "") + if (checked) ". مفعّل" else ". مقفول" }
            .toggleable(checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = 3.dp)) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            if (hint != null) Caption(hint)
        }
        Switch(checked, null, Modifier.scale(0.8f))
    }
}

/** Two or three mutually exclusive choices in one pill. */
@Composable
private fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(3.dp)) {
        options.forEachIndexed { i, text ->
            val on = i == selected
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(50)).background(if (on) MaterialTheme.colorScheme.primary else Color.Transparent)
                    .clickable(role = Role.RadioButton) { onSelect(i) }.padding(vertical = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1,
                    color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun SmallButton(text: String, filled: Boolean = false, enabled: Boolean = true, desc: String? = null, onClick: () -> Unit) {
    val pad = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 0.dp)
    val m = if (desc == null) Modifier.height(36.dp) else Modifier.height(36.dp).semantics { contentDescription = desc }
    if (filled) FilledTonalButton(onClick, m, enabled = enabled, contentPadding = pad) { Text(text) }
    else OutlinedButton(onClick, m, enabled = enabled, contentPadding = pad) { Text(text) }
}

/** Drop-down that looks like a field: current choice and a chevron. */
@Composable
private fun SelectField(text: String, items: List<Pair<String, String>>, modifier: Modifier = Modifier, placeholder: String? = null, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    Box(modifier) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 40.dp).clip(shape).border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
                .clickable(enabled = items.isNotEmpty(), role = Role.DropdownList) { open = true }.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(if (items.isEmpty() && placeholder != null) placeholder else text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (items.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
            Chevron(open)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            items.forEach { (id, label) ->
                DropdownMenuItem(text = { Text(label) }, onClick = {
                    open = false
                    onSelect(id)
                })
            }
        }
    }
}

/** The helper app the virtual microphone needs. Its name never appears on screen: he cannot type a name he has never heard, so the button opens its store page instead. */
private const val ASSISTANT_APP_ID = "moe.shizuku.privileged.api"

/** Opens the store page for an app, falling back to the browser when no store app answers. */
private fun openPlayStore(ctx: Context, id: String) {
    val market = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + id))
    val web = Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=" + id))
    if (runCatching { ctx.startActivity(market) }.isFailure) runCatching { ctx.startActivity(web) }
}

/** A line of small print that opens into an explanation. */
@Composable
private fun Explain(title: String, text: String) {
    var open by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button) { open = !open }.padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            Chevron(open)
        }
        AnimatedVisibility(open) { Caption(text, Modifier.padding(top = 4.dp)) }
    }
}
