package ro.lrop.radio.kiwi

/**
 * Protocolul KiwiSDR (portat din sdr.js): fiecare cadru începe cu 3 litere.
 *  "MSG k=v k=v"                       – mesaje de stare (audio_rate, sample_rate, too_busy, badp…)
 *  "SND" flags seq(4) smeter(2, BE) …  – sunet: PCM 16 bit big-endian sau IMA ADPCM (flags & 0x10)
 *  "W/F" …                             – cascada (spectrul), folosită de SpectrumScanner
 */
class KiwiDecoder {
    sealed interface Frame
    data class Msg(val pairs: Map<String, String?>) : Frame
    /** pcm = 16 bit little-endian (gata de pus într-un WAV); dbm = nivelul S-metrului */
    data class Snd(val dbm: Double, val pcm: ByteArray) : Frame
    data class Other(val tag: String, val body: ByteArray) : Frame

    private var adIndex = 0
    private var adPred = 0

    fun decode(b: ByteArray): Frame {
        if (b.size < 3) return Other("", b)
        val tag = String(b, 0, 3, Charsets.ISO_8859_1)
        return when (tag) {
            "MSG" -> Msg(parseMsg(String(b, 4.coerceAtMost(b.size), (b.size - 4).coerceAtLeast(0), Charsets.UTF_8)))
            "SND" -> snd(b, 3)
            else -> Other(tag, b.copyOfRange(3, b.size))
        }
    }

    private fun snd(b: ByteArray, o: Int): Frame {
        if (b.size - o < 8) return Other("SND", ByteArray(0))
        val flags = b[o].toInt() and 0xff
        val sm = ((b[o + 5].toInt() and 0xff) shl 8) or (b[o + 6].toInt() and 0xff)
        val dbm = 0.1 * sm - 127
        val d = o + 7
        val pcm: ByteArray
        if (flags and 0x10 != 0) {                               // IMA ADPCM: 2 eșantioane pe octet
            pcm = ByteArray((b.size - d) * 4)
            var w = 0
            for (k in d until b.size) {
                val byte = b[k].toInt() and 0xff
                for (code in intArrayOf(byte and 15, byte shr 4)) {
                    val s = adpcm(code)
                    pcm[w++] = (s and 0xff).toByte(); pcm[w++] = (s shr 8).toByte()
                }
            }
        } else {                                                 // PCM 16 bit big-endian → little-endian
            val n = (b.size - d) / 2
            pcm = ByteArray(n * 2)
            for (k in 0 until n) { pcm[2 * k] = b[d + 2 * k + 1]; pcm[2 * k + 1] = b[d + 2 * k] }
        }
        return Snd(dbm, pcm)
    }

    private fun adpcm(code: Int): Int {
        val st = STEP[adIndex]
        var diff = st shr 3
        if (code and 1 != 0) diff += st shr 2
        if (code and 2 != 0) diff += st shr 1
        if (code and 4 != 0) diff += st
        if (code and 8 != 0) diff = -diff
        adPred = (adPred + diff).coerceIn(-32768, 32767)
        adIndex = (adIndex + IDX[code]).coerceIn(0, 88)
        return adPred
    }

    companion object {
        fun parseMsg(txt: String): Map<String, String?> = txt.split(' ').filter { it.isNotEmpty() }.associate {
            val i = it.indexOf('=')
            if (i < 0) it to null else it.substring(0, i) to it.substring(i + 1)
        }

        /** dBm → poziție pe S-metru (0..1), ca SDR.meter() din sdr.js (S9 la 8.5, +60 la 15.2, 16 bare) */
        fun meter(dbm: Double?, s9: Double = 8.5, p60: Double = 15.2, n: Int = 16): Double {
            if (dbm == null || !dbm.isFinite()) return 0.0
            val idx = if (dbm <= -73) maxOf(0.0, (dbm + 127) / 6 - 1) * (s9 / 8) else s9 + (dbm + 73) / 60 * (p60 - s9)
            return ((idx + 1) / n).coerceIn(0.0, 1.0)
        }

        private val STEP = intArrayOf(7, 8, 9, 10, 11, 12, 13, 14, 16, 17, 19, 21, 23, 25, 28, 31, 34, 37, 41, 45, 50, 55, 60, 66, 73, 80, 88, 97, 107, 118, 130, 143,
            157, 173, 190, 209, 230, 253, 279, 307, 337, 371, 408, 449, 494, 544, 598, 658, 724, 796, 876, 963, 1060, 1166, 1282, 1411, 1552, 1707,
            1878, 2066, 2272, 2499, 2749, 3024, 3327, 3660, 4026, 4428, 4871, 5358, 5894, 6484, 7132, 7845, 8630, 9493, 10442, 11487, 12635,
            13899, 15289, 16818, 18500, 20350, 22385, 24623, 27086, 29794, 32767)
        private val IDX = intArrayOf(-1, -1, -1, -1, 2, 4, 6, 8, -1, -1, -1, -1, 2, 4, 6, 8)
    }
}
