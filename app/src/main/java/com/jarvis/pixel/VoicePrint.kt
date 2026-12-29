package com.jarvis.pixel

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Huella de voz sencilla en el dispositivo: graba PCM 16 kHz, calcula
 * energías por bandas de frecuencia (tipo MFCC simplificado) y tono
 * medio, y compara con coseno. Sirve para que JARVIS responda solo a
 * la voz registrada de José. No es seguridad bancaria: es un filtro
 * práctico contra voces de otras personas en la misma habitación.
 */
object VoicePrint {

    const val SAMPLE_RATE = 16000
    private const val BANDS = 20

    data class Recording(val pcm: ShortArray, val wavBase64: String)

    /** Graba hasta [maxSeconds] o hasta detectar silencio tras hablar. */
    @SuppressLint("MissingPermission")
    fun record(maxSeconds: Int = 8, stopOnSilence: Boolean = true): Recording? {
        val minBuffer = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuffer <= 0) return null
        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuffer, SAMPLE_RATE)
            )
        } catch (_: Exception) {
            return null
        }
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            return null
        }
        val samples = mutableListOf<Short>()
        val chunk = ShortArray(1600) // 100 ms
        var silentChunks = 0
        var heardVoice = false
        try {
            recorder.startRecording()
            val maxChunks = maxSeconds * 10
            for (i in 0 until maxChunks) {
                val read = recorder.read(chunk, 0, chunk.size)
                if (read <= 0) break
                var energy = 0.0
                for (j in 0 until read) {
                    samples.add(chunk[j])
                    energy += chunk[j].toDouble() * chunk[j]
                }
                val rms = sqrt(energy / read)
                if (rms > 700) {
                    heardVoice = true
                    silentChunks = 0
                } else if (heardVoice && stopOnSilence) {
                    silentChunks++
                    if (silentChunks >= 12) break // 1.2 s de silencio
                }
            }
        } catch (_: Exception) {
            return null
        } finally {
            try {
                recorder.stop()
            } catch (_: Exception) {
            }
            recorder.release()
        }
        if (samples.size < SAMPLE_RATE / 2) return null
        val pcm = ShortArray(samples.size) { samples[it] }
        return Recording(pcm, wavBase64(pcm))
    }

    /** Vector de rasgos de la voz (bandas log + tono), normalizado. */
    fun features(pcm: ShortArray): FloatArray {
        val frameSize = 512
        val hop = 256
        val bandSums = DoubleArray(BANDS)
        var frames = 0
        var pitchSum = 0.0
        var pitchCount = 0
        var start = 0
        while (start + frameSize <= pcm.size) {
            // Solo tramas con voz (energía suficiente).
            var energy = 0.0
            for (i in 0 until frameSize) {
                val v = pcm[start + i].toDouble()
                energy += v * v
            }
            if (sqrt(energy / frameSize) > 500) {
                val spectrum = magnitudeSpectrum(pcm, start, frameSize)
                for (band in 0 until BANDS) {
                    // Bandas logarítmicas entre 80 Hz y 7 kHz.
                    val f1 = 80.0 * Math.pow(7000.0 / 80.0, band.toDouble() / BANDS)
                    val f2 = 80.0 * Math.pow(7000.0 / 80.0, (band + 1).toDouble() / BANDS)
                    val b1 = (f1 * frameSize / SAMPLE_RATE).toInt().coerceIn(1, frameSize / 2 - 1)
                    val b2 = (f2 * frameSize / SAMPLE_RATE).toInt().coerceIn(b1 + 1, frameSize / 2)
                    var sum = 0.0
                    for (b in b1 until b2) sum += spectrum[b]
                    bandSums[band] += ln(sum + 1.0)
                }
                frames++
                val pitch = estimatePitch(pcm, start, frameSize)
                if (pitch > 0) {
                    pitchSum += pitch
                    pitchCount++
                }
            }
            start += hop
        }
        if (frames == 0) return FloatArray(BANDS + 1)
        val out = FloatArray(BANDS + 1)
        var mean = 0.0
        for (band in 0 until BANDS) {
            out[band] = (bandSums[band] / frames).toFloat()
            mean += out[band]
        }
        mean /= BANDS
        var norm = 0.0
        for (band in 0 until BANDS) {
            out[band] = (out[band] - mean).toFloat()
            norm += out[band] * out[band]
        }
        val avgPitch = if (pitchCount > 0) pitchSum / pitchCount else 0.0
        out[BANDS] = (ln(avgPitch.coerceAtLeast(1.0)) * 0.8).toFloat()
        norm += out[BANDS] * out[BANDS]
        val denom = sqrt(norm).coerceAtLeast(1e-6)
        for (i in out.indices) out[i] = (out[i] / denom).toFloat()
        return out
    }

    fun similarity(a: FloatArray, b: FloatArray): Float {
        if (a.size != b.size || a.isEmpty()) return 0f
        var dot = 0.0
        for (i in a.indices) dot += a[i] * b[i]
        return dot.toFloat().coerceIn(-1f, 1f)
    }

    fun average(vectors: List<FloatArray>): FloatArray {
        if (vectors.isEmpty()) return FloatArray(0)
        val out = FloatArray(vectors[0].size)
        vectors.forEach { v -> for (i in out.indices) out[i] += v[i] }
        var norm = 0.0
        for (i in out.indices) {
            out[i] = out[i] / vectors.size
            norm += out[i] * out[i]
        }
        val denom = sqrt(norm).coerceAtLeast(1e-6)
        for (i in out.indices) out[i] = (out[i] / denom).toFloat()
        return out
    }

    fun encode(vector: FloatArray): String =
        vector.joinToString(",") { "%.5f".format(it) }

    fun decode(text: String): FloatArray =
        if (text.isBlank()) FloatArray(0)
        else text.split(",").mapNotNull { it.toFloatOrNull() }.toFloatArray()

    private fun magnitudeSpectrum(pcm: ShortArray, start: Int, size: Int): DoubleArray {
        val re = DoubleArray(size)
        val im = DoubleArray(size)
        for (i in 0 until size) {
            // Ventana de Hann.
            val window = 0.5 - 0.5 * cos(2.0 * Math.PI * i / (size - 1))
            re[i] = pcm[start + i] * window
        }
        fft(re, im)
        val mag = DoubleArray(size / 2)
        for (i in mag.indices) mag[i] = sqrt(re[i] * re[i] + im[i] * im[i])
        return mag
    }

    private fun fft(re: DoubleArray, im: DoubleArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var len = 2
        while (len <= n) {
            val ang = -2.0 * Math.PI / len
            val wr = cos(ang)
            val wi = sin(ang)
            var i = 0
            while (i < n) {
                var cwr = 1.0
                var cwi = 0.0
                for (k in 0 until len / 2) {
                    val ur = re[i + k]
                    val ui = im[i + k]
                    val vr = re[i + k + len / 2] * cwr - im[i + k + len / 2] * cwi
                    val vi = re[i + k + len / 2] * cwi + im[i + k + len / 2] * cwr
                    re[i + k] = ur + vr
                    im[i + k] = ui + vi
                    re[i + k + len / 2] = ur - vr
                    im[i + k + len / 2] = ui - vi
                    val nextWr = cwr * wr - cwi * wi
                    cwi = cwr * wi + cwi * wr
                    cwr = nextWr
                }
                i += len
            }
            len = len shl 1
        }
    }

    private fun estimatePitch(pcm: ShortArray, start: Int, size: Int): Double {
        // Autocorrelación entre 70 y 400 Hz.
        val minLag = SAMPLE_RATE / 400
        val maxLag = SAMPLE_RATE / 70
        var bestLag = -1
        var bestValue = 0.0
        for (lag in minLag..maxLag) {
            var sum = 0.0
            for (i in 0 until size - lag) {
                sum += pcm[start + i].toDouble() * pcm[start + i + lag]
            }
            if (sum > bestValue) {
                bestValue = sum
                bestLag = lag
            }
        }
        return if (bestLag > 0) SAMPLE_RATE.toDouble() / bestLag else 0.0
    }

    private fun wavBase64(pcm: ShortArray): String {
        val dataSize = pcm.size * 2
        val bytes = ByteArray(44 + dataSize)
        fun putInt(offset: Int, value: Int) {
            bytes[offset] = (value and 0xff).toByte()
            bytes[offset + 1] = ((value shr 8) and 0xff).toByte()
            bytes[offset + 2] = ((value shr 16) and 0xff).toByte()
            bytes[offset + 3] = ((value shr 24) and 0xff).toByte()
        }
        fun putShort(offset: Int, value: Int) {
            bytes[offset] = (value and 0xff).toByte()
            bytes[offset + 1] = ((value shr 8) and 0xff).toByte()
        }
        "RIFF".toByteArray().copyInto(bytes, 0)
        putInt(4, 36 + dataSize)
        "WAVEfmt ".toByteArray().copyInto(bytes, 8)
        putInt(16, 16)
        putShort(20, 1)
        putShort(22, 1)
        putInt(24, SAMPLE_RATE)
        putInt(28, SAMPLE_RATE * 2)
        putShort(32, 2)
        putShort(34, 16)
        "data".toByteArray().copyInto(bytes, 36)
        putInt(40, dataSize)
        for (i in pcm.indices) {
            bytes[44 + i * 2] = (pcm[i].toInt() and 0xff).toByte()
            bytes[44 + i * 2 + 1] = ((pcm[i].toInt() shr 8) and 0xff).toByte()
        }
        return android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
    }
}
