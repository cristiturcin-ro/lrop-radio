package ro.lrop.radio.uber

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Antetul din fața fiecărui pachet Opus trimis de un receptor UberSDR (protocolul audio versiunea 4):
 *   1 octet flags (1 = are nivelul semnalului, 2 = are metadate) · timpul (8 octeți cu metadate, altfel
 *   diferență varint) · [rata varint + canale 1 octet] · [putere int16 + zgomot int16, sutimi de dB] · Opus.
 * Metadatele vin la început și din când în când; între ele se țin minte.
 */
class UberHeader {
    /** puterea semnalului și a zgomotului în banda ascultată (dB, aceeași scară); null = fără măsurătoare */
    var power: Double? = null; private set
    var noise: Double? = null; private set
    var channels = 0; private set
    private var ready = false

    /** citește antetul; întoarce de unde începe Opus-ul */
    fun parse(b: ByteArray): Int {
        if (b.isEmpty()) throw IOException("pachet gol")
        val flags = b[0].toInt() and 0xff
        if (flags and (QUALITY or META).inv() != 0) throw IOException("antet necunoscut 0x%02x".format(flags))
        val bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
        bb.position(1)
        try {
            if (flags and META != 0) {
                bb.long                                    // timpul capturii (ns), nefolosit
                varint(bb)                                 // rata canalului: Opus se decodează oricum la 48 kHz
                channels = bb.get().toInt() and 0xff
                ready = true
            } else {
                if (!ready) throw IOException("pachet înainte de metadate")
                varint(bb)
            }
            if (flags and QUALITY != 0) { power = level(bb.short); noise = level(bb.short) }
        } catch (e: java.nio.BufferUnderflowException) { throw IOException("antet trunchiat") }
        return bb.position()
    }

    private fun varint(bb: ByteBuffer): Long {
        var r = 0L; var s = 0
        while (true) {
            val x = bb.get().toInt()
            r = r or ((x and 0x7f).toLong() shl s)
            if (x and 0x80 == 0) return r
            s += 7
            if (s > 63) throw IOException("varint prea lung")
        }
    }

    private fun level(q: Short): Double? = if (q == Short.MIN_VALUE) null else (q / 100.0).takeIf { it > -300 }

    companion object { const val QUALITY = 1; const val META = 2 }
}

/**
 * Pune pachetele Opus într-un flux Ogg (RFC 7845), pe care ExoPlayer îl cântă ca pe orice stream:
 * decodarea o face telefonul, iar notificarea, Bluetooth-ul și focusul audio merg ca la LiveATC.
 */
class OggOpus(private val serial: Int = 1) {
    private var seq = 0
    private var granule = 0L

    /** cele două pagini de început: OpusHead + OpusTags */
    fun header(channels: Int): ByteArray {
        val head = ByteBuffer.allocate(19).order(ByteOrder.LITTLE_ENDIAN)
            .put("OpusHead".toByteArray()).put(1).put(channels.toByte()).putShort(0).putInt(48000).putShort(0).put(0).array()
        val vendor = "LROP".toByteArray()
        val tags = ByteBuffer.allocate(8 + 4 + vendor.size + 4).order(ByteOrder.LITTLE_ENDIAN)
            .put("OpusTags".toByteArray()).putInt(vendor.size).put(vendor).putInt(0).array()
        return page(head, 0, BOS) + page(tags, 0, 0)
    }

    /** un pachet Opus = o pagină */
    fun packet(opus: ByteArray): ByteArray { granule += samples(opus); return page(opus, granule, 0) }

    private fun page(data: ByteArray, gran: Long, type: Int): ByteArray {
        val segs = data.size / 255 + 1
        val p = ByteBuffer.allocate(27 + segs + data.size).order(ByteOrder.LITTLE_ENDIAN)
        p.put("OggS".toByteArray()).put(0).put(type.toByte()).putLong(gran).putInt(serial).putInt(seq++).putInt(0).put(segs.toByte())
        repeat(segs - 1) { p.put(255.toByte()) }
        p.put((data.size % 255).toByte()).put(data)
        p.putInt(22, crc(p.array()))
        return p.array()
    }

    companion object {
        private const val BOS = 2

        /** câte eșantioane (la 48 kHz) are un pachet, din primul lui octet (RFC 6716, 3.1) */
        fun samples(p: ByteArray): Int {
            if (p.isEmpty()) return 0
            val toc = p[0].toInt() and 0xff
            val cfg = toc shr 3
            val frame = when {
                cfg < 12 -> intArrayOf(480, 960, 1920, 2880)[cfg and 3]      // SILK: 10, 20, 40, 60 ms
                cfg < 16 -> intArrayOf(480, 960)[cfg and 1]                   // hibrid: 10, 20 ms
                else -> 120 shl (cfg and 3)                                   // CELT: 2,5 … 20 ms
            }
            val n = when (toc and 3) { 0 -> 1; 1, 2 -> 2; else -> if (p.size > 1) p[1].toInt() and 0x3f else 0 }
            return frame * n
        }

        private val TABLE = IntArray(256) { i ->
            var r = i shl 24
            repeat(8) { r = if (r < 0) (r shl 1) xor 0x04c11db7 else r shl 1 }
            r
        }
        private fun crc(b: ByteArray): Int { var c = 0; for (x in b) c = (c shl 8) xor TABLE[(c ushr 24) xor (x.toInt() and 0xff)]; return c }
    }
}
