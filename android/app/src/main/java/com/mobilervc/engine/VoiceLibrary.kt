package com.mobilervc.engine

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/** A voice that is not inside the app: downloaded from our own release the first time he wants it. */
data class LibraryVoice(
    val id: String,
    val name: String,
    val pthUrl: String,
    val indexUrl: String?,
    val megabytes: Long,
    /** The pitch this voice needs to sound right for his voice: about +8 for a female voice, 0 for a male one. */
    val pitch: Float,
)

/**
 * The list of extra voices. It is one plain text file on our own release, one voice per line:
 *
 *     id|name|pth url|megabytes|index url|pitch
 *
 * The index url may be empty; pitch is the number of semitones the voice needs (empty means 0).
 * Plain text on purpose: the only parsing is split("|"), so a bad line is skipped instead of
 * breaking the screen.
 */
object VoiceLibrary {
    private const val MANIFEST =
        "https://github.com/bkrm79253-lab132/mobile-rvc/releases/download/voices-v1/voices.txt"

    sealed class State {
        object Idle : State()
        object Loading : State()
        data class Ready(val voices: List<LibraryVoice>) : State()
        object Failed : State()
    }

    private val io = Executors.newSingleThreadExecutor()
    private var started = false

    var state by mutableStateOf<State>(State.Idle)
        private set

    fun load() {
        if (started) return
        started = true
        state = State.Loading
        io.execute {
            val voices = ArrayList<LibraryVoice>()
            try {
                val conn = URL(MANIFEST).openConnection() as HttpURLConnection
                conn.connectTimeout = 15000
                conn.readTimeout = 15000
                conn.instanceFollowRedirects = true
                val text = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()
                for (line in text.split("\n")) {
                    val v = parse(line.trim())
                    if (v != null) voices.add(v)
                }
            } catch (t: Throwable) {
                voices.clear()
            }
            state = if (voices.isEmpty()) State.Failed else State.Ready(voices)
        }
    }

    private fun parse(line: String): LibraryVoice? {
        if (line.isEmpty() || line.startsWith("#")) return null
        val p = line.split("|")
        if (p.size < 4) return null
        val id = p[0].trim()
        val name = p[1].trim()
        val pth = p[2].trim()
        if (id.isEmpty() || name.isEmpty() || pth.isEmpty()) return null
        val mb = p[3].trim().toLongOrNull() ?: 0L
        val idx = if (p.size > 4 && p[4].trim().isNotEmpty()) p[4].trim() else null
        val pitch = if (p.size > 5) p[5].trim().toFloatOrNull() ?: 0f else 0f
        return LibraryVoice(id, name, pth, idx, mb, pitch)
    }
}
