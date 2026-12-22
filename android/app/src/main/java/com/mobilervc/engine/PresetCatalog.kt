package com.mobilervc.engine

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import java.io.File

/**
 * The extra voices that are not bundled in the APK. They are listed in a small JSON file on our own
 * release, downloaded on demand with progress, imported through the same native importer as a
 * .pth the user picked, and then behave like any other model.
 */
object PresetCatalog {
    /** Where the manifest lives: our own release, so no third-party hub is involved. */
    const val MANIFEST_URL = "https://github.com/bkrm79253-lab132/mobile-rvc/releases/download/voices/voices.json"

    data class Preset(
        val id: String,
        val name: String,
        val note: String,
        val megabytes: Double,
        val pthUrl: String,
        val indexUrl: String?,
    )

    var presets by mutableStateOf<List<Preset>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var downloading by mutableStateOf<String?>(null)
        private set
    var progress by mutableStateOf(0f)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    private var loaded = false

    fun load() {
        if (loaded || loading) return
        loading = true
        error = null
        try {
            val text = ModelDownloader.open(MANIFEST_URL).inputStream().bufferedReader().use { it.readText() }
            val arr = JSONObject(text).optJSONArray("voices")
            val list = ArrayList<Preset>()
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id")
                    val pth = o.optString("pth_url")
                    if (id.isBlank() || pth.isBlank()) continue
                    val name = o.optString("name").takeIf { it.isNotBlank() } ?: id
                    list.add(
                        Preset(
                            id = id,
                            name = name,
                            note = o.optString("note"),
                            megabytes = o.optDouble("size_mb", 0.0),
                            pthUrl = pth,
                            indexUrl = o.optString("index_url").takeIf { it.isNotBlank() },
                        ),
                    )
                }
            }
            presets = list
            loaded = true
        } catch (t: Throwable) {
            error = "تعذّر تحميل قائمة الأصوات: ${t.message ?: t}"
        } finally {
            loading = false
        }
    }

    /** Downloads [preset] and imports it; returns an error text or null. Blocking: call from a worker. */
    fun download(ctx: Context, preset: Preset): String? {
        if (downloading != null) return "هناك تنزيل جارٍ بالفعل"
        downloading = preset.id
        progress = 0f
        error = null
        return try {
            val dir = File(ctx.cacheDir, "presets/${preset.id}").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            val pth = ModelDownloader.download(preset.pthUrl, dir, "${preset.id}.pth", { _, done, total ->
                if (total > 0) progress = (done.toFloat() / total).coerceIn(0f, 1f)
            }, { false })
            val index = preset.indexUrl?.let { url ->
                ModelDownloader.download(url, dir, "${preset.id}.index", { _, _, _ -> }, { false })
            }
            val model = RvcController.store.importPresetFile(pth, index, preset.id, preset.name)
            RvcController.refreshModels()
            RvcController.update { it.copy(modelId = model.id) }
            RvcController.message = "تم تنزيل الصوت ${preset.name} واستخدامه"
            dir.deleteRecursively()
            null
        } catch (t: Throwable) {
            val msg = "فشل تنزيل الصوت: ${t.message ?: t}"
            error = msg
            msg
        } finally {
            downloading = null
            progress = 0f
        }
    }
}
