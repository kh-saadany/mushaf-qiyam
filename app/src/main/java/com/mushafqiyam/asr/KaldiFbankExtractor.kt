package com.mushafqiyam.asr

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

/**
 * Pure-Kotlin streaming 80-dim log-mel Fbank extractor at 16 kHz.
 * Exact port of `yazinsai/tilawa` (`v2.5.1`) `packages/tilawa-core/src/runtime/fbank.ts`:
 * - 25 ms Povey window (400 samples), 10 ms shift (160 samples), snip_edges = true
 * - Per-frame DC removal, pre-emphasis 0.97 (first sample subtracts 0.97 * itself)
 * - 512-point radix-2 FFT, 80 triangular mel bins (20 Hz .. 7600 Hz, high_freq = -400)
 * - Natural log with energy floor 1.1920928955078125e-7
 */
class KaldiFbankExtractor {

    companion object {
        const val SAMPLE_RATE = 16000
        const val WIN = 400
        const val HOP = 160
        const val NFFT = 512
        const val MELS = 80
        const val PAD_VALUE = -23.0259f

        private const val EPS = 1.1920928955078125e-7
        private const val LOW_FREQ = 20.0
        private const val HIGH_FREQ = SAMPLE_RATE / 2.0 - 400.0
        private const val PRE_EMPHASIS = 0.97

        private fun mel(hz: Double): Double = 1127.0 * ln(1.0 + hz / 700.0)

        private val povey = DoubleArray(WIN) { i ->
            (0.5 - 0.5 * cos((2.0 * PI * i) / (WIN - 1))).pow(0.85)
        }

        private val melStarts: IntArray
        private val melEnds: IntArray
        private val melWeights: DoubleArray

        init {
            val lo = mel(LOW_FREQ)
            val hi = mel(HIGH_FREQ)
            val step = (hi - lo) / (MELS + 1)
            val starts = IntArray(MELS)
            val ends = IntArray(MELS)
            val weightsList = ArrayList<Double>(512)

            for (m in 0 until MELS) {
                val l = lo + m * step
                val c = lo + (m + 1) * step
                val r = lo + (m + 2) * step
                var firstBin = -1
                var lastBin = -1
                for (k in 0 until NFFT / 2) {
                    val f = mel((k * SAMPLE_RATE).toDouble() / NFFT)
                    val v = minOf((f - l) / (c - l), (r - f) / (r - c))
                    if (v > 0.0) {
                        if (firstBin == -1) firstBin = k
                        lastBin = k
                        weightsList.add(v)
                    }
                }
                if (firstBin == -1) {
                    starts[m] = 0
                    ends[m] = 0
                } else {
                    starts[m] = firstBin
                    ends[m] = lastBin + 1
                }
            }
            melStarts = starts
            melEnds = ends
            melWeights = DoubleArray(weightsList.size) { weightsList[it] }
        }

        private val cosTable = DoubleArray(NFFT / 2) { k -> cos((-2.0 * PI * k) / NFFT) }
        private val sinTable = DoubleArray(NFFT / 2) { k -> sin((-2.0 * PI * k) / NFFT) }

        private val bitReversed = IntArray(NFFT) { i ->
            var r = 0
            var x = i
            var b = 1
            while (b < NFFT) {
                r = (r shl 1) or (x and 1)
                b = b shl 1
                x = x shr 1
            }
            r
        }

        /**
         * In-place radix-2 FFT matching `fbank.ts`. Only lower NFFT/2 bins are finalized and read.
         * `im` must be all +0.0 on entry (real input).
         */
        private fun fft(re: DoubleArray, im: DoubleArray) {
            for (i in 0 until NFFT) {
                val j = bitReversed[i]
                if (i < j) {
                    val r = re[i]
                    re[i] = re[j]
                    re[j] = r
                }
            }
            // Stage 1 (real input)
            var a = 0
            while (a < NFFT) {
                val xr = re[a + 1]
                re[a + 1] = re[a] - xr
                re[a] += xr
                a += 2
            }
            // Stage 2
            run {
                val wr = cosTable[NFFT / 4]
                val wi = sinTable[NFFT / 4]
                var idx = 0
                while (idx < NFFT) {
                    val b = idx + 2
                    val xr = re[b]
                    re[b] = re[idx] - xr
                    re[idx] += xr
                    val c = idx + 1
                    val e = idx + 3
                    val yr = re[e] * wr
                    val yi = re[e] * wi
                    re[e] = re[c] - yr
                    im[e] = -yi
                    re[c] += yr
                    im[c] = yi
                    idx += 4
                }
            }
            // Stages len = 8 .. NFFT/2
            var len = 8
            while (len < NFFT) {
                val half = len shr 1
                val stride = NFFT / len
                var idx = 0
                while (idx < NFFT) {
                    val b = idx + half
                    val xr = re[b]
                    val xi = im[b]
                    re[b] = re[idx] - xr
                    im[b] = im[idx] - xi
                    re[idx] += xr
                    im[idx] += xi
                    idx += len
                }
                for (k in 1 until half) {
                    val wr = cosTable[k * stride]
                    val wi = sinTable[k * stride]
                    var pos = k
                    while (pos < NFFT) {
                        val b = pos + half
                        val xr = re[b] * wr - im[b] * wi
                        val xi = re[b] * wi + im[b] * wr
                        re[b] = re[pos] - xr
                        im[b] = im[pos] - xi
                        re[pos] += xr
                        im[pos] += xi
                        pos += len
                    }
                }
                len = len shl 1
            }
            // Final stage (lower half only)
            val half = NFFT shr 1
            re[0] += re[half]
            im[0] += im[half]
            for (i in 1 until half) {
                val b = i + half
                val wr = cosTable[i]
                val wi = sinTable[i]
                re[i] += re[b] * wr - im[b] * wi
                im[i] += re[b] * wi + im[b] * wr
            }
        }
    }

    private var scratch = FloatArray(1600)
    private var pendingLen = 0
    private val re = DoubleArray(NFFT)
    private val im = DoubleArray(NFFT)

    /**
     * Accepts 16 kHz float PCM samples in [-1, 1] and returns every newly complete 80-dim frame.
     */
    fun push(samples: FloatArray, length: Int = samples.size): List<FloatArray> {
        if (length <= 0) return emptyList()
        val safeLen = length.coerceAtMost(samples.size)
        val totalLen = pendingLen + safeLen
        if (scratch.size < totalLen) {
            scratch = scratch.copyOf(max(totalLen, scratch.size * 2))
        }
        System.arraycopy(samples, 0, scratch, pendingLen, safeLen)

        if (totalLen < WIN) {
            pendingLen = totalLen
            return emptyList()
        }

        val estimatedFrames = (totalLen - WIN) / HOP + 1
        val out = ArrayList<FloatArray>(estimatedFrames)
        var off = 0
        while (off + WIN <= totalLen) {
            re.fill(0.0, WIN, NFFT)
            im.fill(0.0)

            var mean = 0.0
            for (i in 0 until WIN) {
                mean += scratch[off + i].toDouble()
            }
            mean /= WIN

            var prev = scratch[off].toDouble() - mean
            for (i in 0 until WIN) {
                val x = scratch[off + i].toDouble() - mean
                re[i] = (x - PRE_EMPHASIS * prev) * povey[i]
                prev = x
            }

            fft(re, im)

            val frame = FloatArray(MELS)
            var w = 0
            for (m in 0 until MELS) {
                var e = 0.0
                val end = melEnds[m]
                var k = melStarts[m]
                while (k < end) {
                    e += melWeights[w] * (re[k] * re[k] + im[k] * im[k])
                    k++
                    w++
                }
                frame[m] = ln(max(e, EPS)).toFloat()
            }
            out.add(frame)
            off += HOP
        }

        val remaining = totalLen - off
        if (remaining > 0) {
            System.arraycopy(scratch, off, scratch, 0, remaining)
        }
        pendingLen = remaining
        return out
    }

    fun reset() {
        pendingLen = 0
    }
}
