package com.mobilervc.engine

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import kotlin.concurrent.thread

/**
 * Records the microphone into a 16-bit mono WAV that the conversion screen can convert straight
 * away: he presses one button, talks, presses stop, and the file is ready to convert.
 */
object Recorder {
    const val SAMPLE_RATE = 48000
    private const val MAX_SECONDS = 60

    var recording by mutableStateOf(false)
        private set
    var seconds by mutableStateOf(0)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    /** The last recording, ready to convert. */
    var last by mutableStateOf<File?>(null)
        private set
    var lastSeconds by mutableStateOf(0.0)
        private set

    private var record: AudioRecord? = null
    @Volatile private var stopFlag = false

    @SuppressLint("MissingPermission")
    fun start(dir: File, maxSeconds: Int = MAX_SECONDS, onDone: (() -> Unit)? = null): String? {
        if (recording) return null
        if (RvcController.running) return "أوقف الاستماع أو الميكروفون الافتراضي الأول"
        val min = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val bufBytes = if (min > 0) min * 2 else SAMPLE_RATE * 2
        val r = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, bufBytes,
            )
        } catch (t: Throwable) {
            return "مش قادر أشغل الميكروفون. اقفل أي تطبيق تاني بيستخدمه وجرب تاني."
        }
        if (r.state != AudioRecord.STATE_INITIALIZED) {
            r.release()
            return "الميكروفون مش متاح دلوقتي. جرب تاني بعد شوية."
        }
        error = null
        stopFlag = false
        val out = ArrayList<Short>(SAMPLE_RATE * 20)
        try {
            r.startRecording()
        } catch (t: Throwable) {
            r.release()
            return "مش قادر أبدأ التسجيل. جرب تاني."
        }
        record = r
        recording = true
        seconds = 0
        thread(name = "recorder") {
            val chunk = ShortArray((bufBytes / 2).coerceAtLeast(1024))
            var total = 0
            while (!stopFlag) {
                val n = r.read(chunk, 0, chunk.size)
                if (n > 0) {
                    for (i in 0 until n) out.add(chunk[i])
                    total += n
                    seconds = total / SAMPLE_RATE
                    if (total >= SAMPLE_RATE * maxSeconds) break
                } else if (n < 0) {
                    error = "انقطع التسجيل. جرب تاني."
                    break
                }
            }
            runCatching { r.stop() }
            r.release()
            record = null
            recording = false
            if (out.isNotEmpty()) {
                val file = File(dir, "recording.wav")
                runCatching {
                    dir.mkdirs()
                    writeWav(file, out.toShortArray(), SAMPLE_RATE)
                    last = file
                    lastSeconds = out.size.toDouble() / SAMPLE_RATE
                    onDone?.invoke()
                }.onFailure { error = "مش قادر أحفظ التسجيل. جرب تاني." }
            } else if (error == null) {
                error = "ما سجلتش حاجة. اضغط سجل تاني واتكلم."
            }
        }
        return null
    }

    fun stop() {
        stopFlag = true
    }

    /** "١٢ ثانية" for the button label. */
    fun secondsText(): String = "$seconds ثانية"

    private fun writeWav(file: File, samples: ShortArray, rate: Int) {
        val dataSize = samples.size * 2
        file.outputStream().buffered(1 shl 16).use { o ->
            val h = ByteArray(44)
            fun i32(off: Int, v: Int) {
                h[off] = (v and 0xff).toByte()
                h[off + 1] = ((v ushr 8) and 0xff).toByte()
                h[off + 2] = ((v ushr 16) and 0xff).toByte()
                h[off + 3] = ((v ushr 24) and 0xff).toByte()
            }
            fun i16(off: Int, v: Int) {
                h[off] = (v and 0xff).toByte()
                h[off + 1] = ((v ushr 8) and 0xff).toByte()
            }
            "RIFF".toByteArray().copyInto(h, 0)
            i32(4, 36 + dataSize)
            "WAVE".toByteArray().copyInto(h, 8)
            "fmt ".toByteArray().copyInto(h, 12)
            i32(16, 16)
            i16(20, 1)
            i16(22, 1)
            i32(24, rate)
            i32(28, rate * 2)
            i16(32, 2)
            i16(34, 16)
            "data".toByteArray().copyInto(h, 36)
            i32(40, dataSize)
            o.write(h)
            val chunk = ByteArray(1 shl 14)
            var k = 0
            for (s in samples) {
                val v = s.toInt()
                chunk[k++] = (v and 0xff).toByte()
                chunk[k++] = ((v ushr 8) and 0xff).toByte()
                if (k == chunk.size) {
                    o.write(chunk)
                    k = 0
                }
            }
            if (k > 0) o.write(chunk, 0, k)
        }
    }
}
