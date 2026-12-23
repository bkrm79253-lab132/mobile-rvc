package com.mobilervc.engine

import android.content.Context
import android.net.Uri
import java.io.File
import java.security.MessageDigest

/**
 * Takes a voice that arrived as several files and turns it into one imported voice.
 *
 * Two shapes are accepted, and the same button handles both:
 *  - a single .pth (with an optional .index next to it in the same selection), and
 *  - a voice split into parts, which comes with one small text file, the plan:
 *
 *        name|صوتك
 *        pth|57598812|<sha256 of the whole .pth>
 *        pthpart|hazem_v1.pth.001
 *        pthpart|hazem_v1.pth.002
 *        pthpart|hazem_v1.pth.003
 *        index|24427619|<sha256 of the whole .index>
 *        indexpart|hazem_v1.index.001
 *
 * Every line is fields separated by "|", so nothing here can fail to parse and take the screen
 * down with it. Nothing is imported until the joined file matches both its size and its hash, and
 * a missing part is reported by name.
 */
object VoiceJoiner {

    /** One file of the pair, with the parts it is made of. */
    private class Target(val size: Long, val sha: String, val parts: List<String>)

    class Result(val pth: File, val index: File?, val name: String)

    /** A part the selection does not contain, by the name it was expected under. */
    class MissingPart(val fileName: String) : Exception(fileName)

    /** The joined file is not the size the plan says. */
    class WrongSize(val fileName: String) : Exception(fileName)

    /** The joined file is the right size but not the right bytes. */
    class WrongHash(val fileName: String) : Exception(fileName)

    /** No plan file among the selection, and no .pth either. */
    class NothingToJoin : Exception()

    fun join(ctx: Context, files: List<Pair<String, Uri>>, onStep: (String) -> Unit): Result {
        val byName = HashMap<String, Uri>()
        for ((name, uri) in files) byName[name] = uri

        var name = ""
        var pthSize = -1L
        var pthSha = ""
        var indexSize = -1L
        var indexSha = ""
        val pthParts = ArrayList<String>()
        val indexParts = ArrayList<String>()
        var sawPlan = false

        for ((fileName, uri) in files) {
            if (!fileName.lowercase().endsWith(".txt")) continue
            val text = runCatching {
                ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull() ?: continue
            if (!text.contains("pth|") && !text.contains("pthpart|")) continue
            sawPlan = true
            for (raw in text.split("\n")) {
                val line = raw.trim()
                if (line.isEmpty() || line.startsWith("#")) continue
                val f = line.split("|")
                when (f[0].trim()) {
                    "name" -> if (f.size > 1) name = f[1].trim()
                    "pth" -> if (f.size > 2) {
                        pthSize = f[1].trim().toLongOrNull() ?: -1L
                        pthSha = f[2].trim()
                    }
                    "index" -> if (f.size > 2) {
                        indexSize = f[1].trim().toLongOrNull() ?: -1L
                        indexSha = f[2].trim()
                    }
                    "pthpart" -> if (f.size > 1) pthParts.add(f[1].trim())
                    "indexpart" -> if (f.size > 1) indexParts.add(f[1].trim())
                }
            }
        }

        if (!sawPlan) throw NothingToJoin()

        val outDir = File(ctx.cacheDir, "join").apply { deleteRecursively(); mkdirs() }
        val pth = joinOne(ctx, byName, Target(pthSize, pthSha, pthParts), File(outDir, "model.pth"), onStep)
        val index = if (indexParts.isEmpty()) null else
            joinOne(ctx, byName, Target(indexSize, indexSha, indexParts), File(outDir, "model.index"), onStep)
        return Result(pth, index, name.ifBlank { "صوت جديد" })
    }

    private fun joinOne(ctx: Context, byName: Map<String, Uri>, target: Target, out: File, onStep: (String) -> Unit): File {
        if (target.parts.isEmpty()) throw MissingPart(out.name)
        out.delete()
        val buffer = ByteArray(1 shl 20)
        var written = 0L
        for (part in target.parts) {
            val uri = byName[part] ?: throw MissingPart(part)
            onStep("بنجمع الأجزاء… %.0f من %.0f ميجا".format(written / 1048576.0, target.size / 1048576.0))
            val input = ctx.contentResolver.openInputStream(uri) ?: throw MissingPart(part)
            input.use { i ->
                out.outputStream().use { o ->
                    while (true) {
                        val n = i.read(buffer)
                        if (n <= 0) break
                        o.write(buffer, 0, n)
                        written += n
                    }
                }
            }
        }
        if (written != target.size) throw WrongSize(out.name)
        onStep("بنتأكد من الملف…")
        if (sha256(out) != target.sha.lowercase()) throw WrongHash(out.name)
        return out
    }

    fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { input ->
            val buffer = ByteArray(1 shl 20)
            while (true) {
                val n = input.read(buffer)
                if (n <= 0) break
                md.update(buffer, 0, n)
            }
        }
        val out = StringBuilder()
        for (b in md.digest()) out.append("%02x".format(b))
        return out.toString()
    }
}
