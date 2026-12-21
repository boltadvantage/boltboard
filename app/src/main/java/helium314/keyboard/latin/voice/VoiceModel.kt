// SPDX-License-Identifier: GPL-3.0-only
// BoltBoard: offline speech model files (downloaded once, then everything runs on the device).
package helium314.keyboard.latin.voice

import android.content.Context
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.DigestInputStream
import java.security.MessageDigest

object VoiceModel {
    // NVIDIA Parakeet TDT-CTC 110M (CC-BY-4.0), int8 export by the sherpa-onnx project (Apache-2.0)
    private const val MODEL_URL = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-nemo-parakeet_tdt_ctc_110m-en-36000-int8.tar.bz2"
    private const val MODEL_SHA256 = "17f945007b52ccd8b7200ffc7c5652e9e8e961dfdf479cefcabd06cf5703630b"
    const val MODEL_SIZE_BYTES = 104_337_827L
    // Silero VAD (MIT), used to notice when you stop talking
    private const val VAD_URL = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/silero_vad.onnx"
    private const val VAD_SHA256 = "9e2449e1087496d8d4caba907f23e0bd3f78d91fa552479bb9c23ac09cbb1fd6"

    private fun dir(context: Context) = File(context.filesDir, "voice/parakeet-110m")
    fun modelFile(context: Context) = File(dir(context), "model.int8.onnx")
    fun tokensFile(context: Context) = File(dir(context), "tokens.txt")
    fun vadFile(context: Context) = File(context.filesDir, "voice/silero_vad.onnx")

    fun isReady(context: Context) =
        modelFile(context).isFile && tokensFile(context).isFile && vadFile(context).isFile

    fun delete(context: Context) {
        File(context.filesDir, "voice").deleteRecursively()
    }

    /** Blocking. [progress] gets values 0..1. Throws on failure, leaving nothing half-installed. */
    fun download(context: Context, progress: (Float) -> Unit, isCancelled: () -> Boolean) {
        val voiceDir = File(context.filesDir, "voice")
        val tmp = File(voiceDir, "tmp").apply { deleteRecursively(); mkdirs() }
        try {
            // small VAD file first
            val vadTmp = File(tmp, "silero_vad.onnx")
            open(VAD_URL).use { input ->
                val digest = MessageDigest.getInstance("SHA-256")
                DigestInputStream(input, digest).use { d -> vadTmp.outputStream().use { d.copyTo(it) } }
                check(digest, VAD_SHA256)
            }
            // model archive, streamed: hash the compressed bytes while extracting the two files we need
            val digest = MessageDigest.getInstance("SHA-256")
            var read = 0L
            open(MODEL_URL).use { raw ->
                val counting = object : InputStream() {
                    override fun read(): Int = raw.read().also { if (it >= 0) count(1) }
                    override fun read(b: ByteArray, off: Int, len: Int): Int =
                        raw.read(b, off, len).also { if (it > 0) count(it) }
                    private fun count(n: Int) {
                        read += n
                        if (isCancelled()) throw IOException("Cancelled")
                        progress((read.toFloat() / MODEL_SIZE_BYTES).coerceIn(0f, 1f))
                    }
                }
                val hashed = DigestInputStream(counting.buffered(), digest)
                TarArchiveInputStream(BZip2CompressorInputStream(hashed)).use { tar ->
                    while (true) {
                        val entry = tar.nextEntry ?: break
                        val name = entry.name.substringAfterLast('/')
                        if (entry.isDirectory || name !in setOf("model.int8.onnx", "tokens.txt")) continue
                        File(tmp, name).outputStream().use { tar.copyTo(it) }
                    }
                    // read any trailing bytes so the hash covers the whole file
                    val buf = ByteArray(8192)
                    while (hashed.read(buf) >= 0) { }
                }
            }
            check(digest, MODEL_SHA256)
            val target = dir(context)
            target.deleteRecursively()
            target.mkdirs()
            for (name in listOf("model.int8.onnx", "tokens.txt")) {
                val f = File(tmp, name)
                if (!f.isFile || !f.renameTo(File(target, name))) throw IOException("Model archive incomplete")
            }
            if (!vadTmp.renameTo(vadFile(context))) throw IOException("Could not save VAD model")
        } finally {
            tmp.deleteRecursively()
        }
    }

    private fun check(digest: MessageDigest, expected: String) {
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        if (actual != expected) throw IOException("Download was corrupted (checksum mismatch)")
    }

    private fun open(url: String): InputStream {
        var current = url
        repeat(5) { // follow redirects (GitHub release downloads redirect to a CDN)
            val conn = URL(current).openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 15000
            conn.readTimeout = 30000
            val code = conn.responseCode
            if (code in 300..399) {
                val loc = conn.getHeaderField("Location") ?: throw IOException("Bad redirect")
                conn.disconnect()
                if (!loc.startsWith("https://")) throw IOException("Insecure redirect")
                current = loc
                return@repeat
            }
            if (code !in 200..299) throw IOException("HTTP $code")
            return conn.inputStream
        }
        throw IOException("Too many redirects")
    }
}
