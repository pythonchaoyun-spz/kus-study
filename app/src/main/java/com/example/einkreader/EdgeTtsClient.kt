package com.example.einkreader

import android.util.Base64
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.Socket
import java.security.SecureRandom
import java.util.UUID
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Minimal client for Microsoft Edge's read-aloud speech endpoint (the same
 * unofficial endpoint the open-source edge-tts tools use). No third-party
 * dependencies: a compact RFC 6455 WebSocket client over an SSLSocket.
 *
 * Protocol: HTTP Upgrade handshake, then two text messages (speech.config,
 * ssml). Audio arrives as binary frames whose payload is a 2-byte big-endian
 * header length, an ASCII header block containing "Path:audio", then MP3
 * bytes. A text frame containing "Path:turn.end" ends the turn.
 *
 * Blocking: call [synthesize] from a background thread only.
 */
object EdgeTtsClient {

    private const val HOST = "speech.platform.bing.com"
    private const val TRUSTED_CLIENT_TOKEN = "6A5AA1D4EAFF4E9FB37E23D68491D6F4"
    private const val GEC_VERSION = "2-143.0.3650.75"
    private const val BASE_PATH = "/consumer/speech/synthesize/readaloud/edge/v1"

    // ---- Sec-MS-GEC v2 DRM (ported from rany2/edge-tts drm.py) --------------
    // Microsoft's Oct 2026 enforcement rejects the old v1 token
    // (SHA-256 of "<ticks><token>") with HTTP 403. v2 is
    // "<CS64 hex>-<custom SHA-256 hex>" over the same string, where the
    // SHA-256 uses a precomputed initial state / message schedule with
    // adjusted round constants, and CS64 is a 64-bit polynomial checksum
    // keyed by the digest. All arithmetic is unsigned 32-bit (Long + mask).
    // Verified against the Python reference, e.g. unix 1700000000 ->
    // 2CD23A2CA0B2595A-F3C846C370E05F9CC83ACC5F995C5F5D87A4D0F14CE8936A0F902E64099E38A2

    private val SHA256_INITIAL = longArrayOf(0x6A09E667L, 0xBB67AE85L, 0x3C6EF372L, 0xA54FF53AL, 0x510E527FL, 0x9B05688CL, 0x1F83D9ABL, 0x5BE0CD19L)
    private val SHA256_STATE = longArrayOf(0xFD9FBEA2L, 0x91243CE7L, 0xBE499094L, 0xCD2E1E0AL, 0x6C006F49L, 0x04BD35ABL, 0xFEB0A7E4L, 0x03EFFBD2L)
    private val SHA256_SCHEDULE = longArrayOf(0xEB24BF9EL, 0x1558691FL, 0xA0C09EE2L, 0x0CFA32BAL, 0xA622EE8CL, 0xD1DD9491L, 0xC0DD25A0L, 0xF9E70AB6L, 0xF0C31573L, 0x7058CE4EL, 0x7188E606L, 0x00E5AB33L, 0xD258B060L, 0x72766564L)
    private val SHA256_ROUND_CONSTANTS = longArrayOf(0x428A2F98L, 0x71374491L, 0xB5C0FBCFL, 0xE9B5DBA5L, 0x3956C25BL, 0x59F111F1L, 0x923F82A4L, 0xAB1C5ED5L, 0xD807AA98L, 0x12835B01L, 0x243185BEL, 0x550C7DC3L, 0x72BE5D74L, 0x80DEB1FEL, 0x9BDC06A7L, 0xC19BF174L, 0xE49B69C1L, 0xEFBE4786L, 0x0FC19DC6L, 0x240CA1CCL, 0x2DE92C6FL, 0x4A7484AAL, 0x5CB0A9DCL, 0x76F988DAL, 0x983E5152L, 0xA831C66DL, 0xB00327C8L, 0xBF597FC7L, 0xC6E00BF3L, 0xD5A79147L, 0x06CA6351L, 0x14292967L, 0x27B70A85L, 0x2E1B2138L, 0x4D2C6DFCL, 0x53380D13L, 0x650A7354L, 0x766A0ABBL, 0x81C2C92EL, 0x92722C85L, 0xA2BFE8A1L, 0xA81A664BL, 0xC24B8B70L, 0xC76C51A3L, 0xD192E819L, 0xD6990624L, 0xF40E3585L, 0x106AA070L, 0x19A4C116L, 0x1E376C08L, 0x2748774CL, 0x34B0BCB5L, 0x391C0CB3L, 0x4ED8AA4AL, 0x5B9CCA4FL, 0x682E6FF3L, 0x748F82EEL, 0x78A5636FL, 0x84C87814L, 0x8CC70208L, 0x90BEFFFAL, 0xA4506CEBL, 0xBEF9A3F7L, 0xC67178F2L)
    private const val SHA256_ADJUSTMENT = 0xC9DC06A7L
    private val SHA256_BLOCK_CONSTANTS = SHA256_ROUND_CONSTANTS.copyOf().also { it[14] = SHA256_ADJUSTMENT }
    private const val SHA256_SIGMA0_ADJUSTMENT = 0x059C0B80L
    private const val SHA256_SIGMA1_ADJUSTMENT = 0x000B92C0L
    private val CS64_COEFFICIENTS = arrayOf(0xE82E91B1L to 0xB32700D0L, 0x44DE24C6L to 0x88DFF51DL, 0x3BEB65BCL to 0x29514038L, 0xC89C5933L to 0xB328CBDFL, 0x8D1EC211L to 0xD405B4D5L, 0x314EF5D5L to 0x26E55F3CL, 0xE92491B1L to 0x607801C6L, 0xF0A5B9D5L to 0x82B2C1FBL, 0x06064CF3L to 0xFA51A3DAL, 0xDA79FA60L to 0x207CC464L, 0xBED20560L to 0x3C3C74F3L, 0x89F9C9F8L to 0xD2D14B61L, 0x35FA38C6L to 0xBB04A2C1L, 0xCB49E3C6L to 0xC5626167L)
    private const val CS64_FACTOR = 0x82893933L
    private const val CS64_ADJUSTMENT0 = 0xF2F90B1AL
    private const val CS64_ADJUSTMENT1 = 0x0B1A0000L
    private const val U32 = 0xFFFFFFFFL

    private fun u32(x: Long): Long = x and U32
    private fun rotr(x: Long, n: Int): Long = u32((x ushr n) or (x shl (32 - n)))
    private fun rol16(x: Long): Long = u32((x shl 16) or ((x and U32) ushr 16))

    private fun sigma0(v: Long): Long =
        u32((v ushr 7) xor (v shl 25) xor (v ushr 18) xor (v shl 14) xor (v ushr 3))

    private fun sigma1(v: Long): Long =
        u32((v ushr 17) xor (v shl 15) xor (v ushr 19) xor (v shl 13) xor (v ushr 10))

    /** Standard SHA-256 compression rounds; [firstRound] resumes inside the
     *  first block (14) with the adjusted block constants, as in drm.py. */
    private fun sha256Rounds(state: LongArray, words: List<Long>, firstRound: Int = 0): LongArray {
        var a = state[0]; var b = state[1]; var c = state[2]; var d = state[3]
        var e = state[4]; var f = state[5]; var g = state[6]; var h = state[7]
        val constants = if (firstRound == 14) SHA256_BLOCK_CONSTANTS else SHA256_ROUND_CONSTANTS
        for (i in firstRound until 64) {
            val t1 = u32(h + (rotr(e, 6) xor rotr(e, 11) xor rotr(e, 25)) +
                (g xor (e and (f xor g))) + constants[i] + words[i])
            val t2 = u32((rotr(a, 2) xor rotr(a, 13) xor rotr(a, 22)) +
                ((a and b) or (c and (a or b))))
            h = g; g = f; f = e; e = u32(d + t1); d = c; c = b; b = a; a = u32(t1 + t2)
        }
        return longArrayOf(a, b, c, d, e, f, g, h)
    }

    private fun expandSchedule(words: MutableList<Long>, firstWord: Int = 16) {
        for (i in firstWord until 64) {
            val x = words[i - 2]; val y = words[i - 15]
            val s1 = (x ushr 17) xor (x shl 15) xor (x ushr 19) xor (x shl 13) xor (x ushr 10)
            val s0 = (y ushr 7) xor (y shl 25) xor (y ushr 18) xor (y shl 14) xor (y ushr 3)
            words.add(u32(s1 + words[i - 7] + s0 + words[i - 16]))
        }
    }

    private fun beWord(data: ByteArray, off: Int, len: Int): Long {
        var v = 0L
        for (k in 0 until len) v = (v shl 8) or (data[off + k].toLong() and 0xFF)
        return v
    }

    /** Initial SHA-256 state for token data (first 7 bytes), per drm.py. */
    private fun sha256Init(data: ByteArray): LongArray {
        val words = MutableList(14) { 0L }
        words.add(beWord(data, 0, 3))
        words.add(beWord(data, 3, 4))
        for (index in 16 until 30) {
            var value = SHA256_SCHEDULE[index - 16]
            if (index - 2 >= 14) {
                value += if (index == 16) sigma1(words[index - 2]) xor SHA256_SIGMA1_ADJUSTMENT
                         else sigma1(words[index - 2])
            }
            if (index - 7 >= 14) value += words[index - 7]
            if (index - 15 >= 14) {
                value += if (index == 29) sigma0(words[index - 15]) xor SHA256_SIGMA0_ADJUSTMENT
                         else sigma0(words[index - 15])
            }
            words.add(u32(value))
        }
        words.add(u32(sigma1(words[28]) + words[23] + sigma0(words[15]) + words[14] +
            SHA256_ADJUSTMENT - SHA256_ROUND_CONSTANTS[14]))
        expandSchedule(words, 31)
        val working = sha256Rounds(SHA256_STATE, words, 14)
        return LongArray(8) { u32(SHA256_INITIAL[it] + working[it]) }
    }

    private fun sha256Digest(data: ByteArray): ByteArray {
        require(data.size >= 7) { "Token salt must contain at least seven bytes" }
        val length = 57 + data.size
        val zeroPad = ((55 - length) % 64 + 64) % 64
        val padded = ByteArray(data.size - 7 + 1 + zeroPad + 8)
        System.arraycopy(data, 7, padded, 0, data.size - 7)
        padded[data.size - 7] = 0x80.toByte()
        var bitLen = length.toLong() * 8
        for (k in 7 downTo 0) { padded[padded.size - 8 + k] = bitLen.toByte(); bitLen = bitLen ushr 8 }
        var state = sha256Init(data.copyOfRange(0, 7))
        var offset = 0
        while (offset < padded.size) {
            val words = MutableList(16) { beWord(padded, offset + it * 4, 4) }
            expandSchedule(words)
            val working = sha256Rounds(state, words)
            state = LongArray(8) { u32(state[it] + working[it]) }
            offset += 64
        }
        val out = ByteArray(32)
        for (i in 0 until 8) for (k in 0 until 4)
            out[i * 4 + k] = (state[i] ushr (24 - 8 * k)).toByte()
        return out
    }

    private fun wordsLe4Even(data: ByteArray): List<Long> {
        val padded = data.copyOf(data.size + ((4 - data.size % 4) % 4))
        if (padded.isEmpty()) return emptyList()
        val words = MutableList(padded.size / 4) { w ->
            var v = 0L
            for (k in 3 downTo 0) v = (v shl 8) or (padded[w * 4 + k].toLong() and 0xFF)
            v
        }
        if (words.size % 2 == 1) words.add(0L)
        return words
    }

    private fun leWord(data: ByteArray, off: Int): Long {
        var v = 0L
        for (k in 3 downTo 0) v = (v shl 8) or (data[off + k].toLong() and 0xFF)
        return v
    }

    /** CS64 digest words for token data, per drm.py. */
    private fun cs64Digest(data: ByteArray, digest: ByteArray): Pair<Long, Long> {
        val keyA = leWord(digest, 0) or 1L
        val keyB = leWord(digest, 4) or 1L
        val factors = longArrayOf(u32(keyA * CS64_FACTOR), u32(keyB * CS64_FACTOR))
        val terms = CS64_COEFFICIENTS.mapIndexed { i, (coef, _) -> u32(coef * factors[i % 2]) }
            .toMutableList()
        val offsets = CS64_COEFFICIENTS.map { it.second }.toMutableList()
        val salted = ByteArray(data.size + 1)
        System.arraycopy(data, 0, salted, 1, data.size)
        for ((index, word) in wordsLe4Even(salted).withIndex()) {
            var term = word * (if (index % 2 == 0) keyA else keyB)
            var off = rol16(word) * (if (index % 2 == 0) 0xEF0569FBL else 0xC31713DBL)
            if (index == 0) {
                term += CS64_ADJUSTMENT0 * factors[0]
                off += CS64_ADJUSTMENT1
            }
            terms.add(u32(term))
            offsets.add(u32(off))
        }
        var swapAcc = 0L; var swapLast = 0L; var state = 0L; var acc = 0L
        var index = 0
        while (index < terms.size) {
            val x = terms[index]; val y = terms[index + 1]
            var t = rol16(u32(offsets[index] + x))
            var q = u32(t * 0x76F50F34L)
            swapAcc = u32(swapAcc + u32(rol16(q) * 0xC3EFEA97L + q))
            t = rol16(u32(offsets[index + 1] + y))
            q = u32(t * 0x1881CE3CL)
            swapLast = u32(rol16(q) * 0x35BD1EC9L + q)
            swapAcc = u32(swapAcc + swapLast)

            state = u32(state * keyA + x)
            state = u32(rol16(state) * 0xCF98B111L)
            state = u32(rol16(state) * 0x87085B9FL)
            state = u32(rol16(state) * 0x12CEB96DL)
            state = u32(rol16(state) * 0x257E1D83L)
            acc += state
            t = u32(state * keyB + y)
            t = u32(rol16(t) * 0xA27416F5L)
            t = u32(rol16(t) * 0xD38396FFL)
            state = u32(rol16(u32(rol16(t) * 0x7C932B89L)) * 0xBFA49F69L)
            acc = u32(acc + state)
            index += 2
        }
        return (swapLast xor state) to u32(swapAcc xor acc)
    }

    private fun hexUpper(bytes: ByteArray): String =
        bytes.joinToString("") { "%02X".format(it) }

    /** Sec-MS-GEC v2 token: "<16 hex CS64>-<64 hex SHA-256>". */
    private fun secMsGec(unixSeconds: Long = System.currentTimeMillis() / 1000): String {
        var ticks = unixSeconds + 11_644_473_600L
        ticks -= ticks % 300                 // round down to nearest 5 min
        ticks *= 10_000_000L                 // 100ns Windows file-time ticks
        val data = "$ticks$TRUSTED_CLIENT_TOKEN".toByteArray(Charsets.US_ASCII)
        val digest = sha256Digest(data)
        val (csLo, csHi) = cs64Digest(data, digest)
        val csBytes = ByteArray(8)
        for (k in 0 until 4) {
            csBytes[k] = (csLo ushr (8 * k)).toByte()
            csBytes[4 + k] = (csHi ushr (8 * k)).toByte()
        }
        return "${hexUpper(csBytes)}-${hexUpper(digest)}"
    }

    private fun path(connId: String): String =
        "$BASE_PATH?TrustedClientToken=$TRUSTED_CLIENT_TOKEN" +
            "&Sec-MS-GEC=${secMsGec()}&Sec-MS-GEC-Version=$GEC_VERSION&ConnectionId=$connId"

    /** One Edge voice: [name] is the SSML voice name, [label] is for the UI. */
    data class EdgeVoice(val name: String, val label: String, val locale: String, val female: Boolean)

    /**
     * Every Chinese voice on the Edge read-aloud endpoint (verified against
     * the endpoint's voices/list, 2026-12-14), whatever the book's locale:
     * Taiwan + mainland Mandarin + dialect voices + Hong Kong Cantonese
     * (labelled 粵語 — those really do read in Cantonese). Cantonese
     * (zh-HK) voices are excluded from auto-assignment (Ku) and are
     * manual-only; dialect voices （東北/陝西） stay auto-eligible. The
     * user can still choose any of them manually from the list.
     * (曉萱/Xiaoxuan is an Azure voice, not on this endpoint — excluded,
     * it would only produce silence.)
     */
    val catalog = listOf(
        EdgeVoice("zh-TW-HsiaoChenNeural", "曉臻（台灣·女）", "zh-TW", true),
        EdgeVoice("zh-TW-HsiaoYuNeural", "曉雨（台灣·女）", "zh-TW", true),
        EdgeVoice("zh-TW-YunJheNeural", "雲哲（台灣·男）", "zh-TW", false),
        EdgeVoice("zh-CN-XiaoxiaoNeural", "曉曉（大陸·女）", "zh-CN", true),
        EdgeVoice("zh-CN-XiaoyiNeural", "曉伊（大陸·女）", "zh-CN", true),
        EdgeVoice("zh-CN-YunxiNeural", "雲希（大陸·男）", "zh-CN", false),
        EdgeVoice("zh-CN-YunjianNeural", "雲健（大陸·男）", "zh-CN", false),
        EdgeVoice("zh-CN-YunxiaNeural", "雲夏（大陸·男）", "zh-CN", false),
        EdgeVoice("zh-CN-YunyangNeural", "雲揚（大陸·男）", "zh-CN", false),
        EdgeVoice("zh-CN-liaoning-XiaobeiNeural", "曉北（東北話·女）", "zh-CN", true),
        EdgeVoice("zh-CN-shaanxi-XiaoniNeural", "曉妮（陝西話·女）", "zh-CN", true),
        EdgeVoice("zh-HK-HiuGaaiNeural", "曉佳（粵語·女）", "zh-HK", true),
        EdgeVoice("zh-HK-HiuMaanNeural", "曉曼（粵語·女）", "zh-HK", true),
        EdgeVoice("zh-HK-WanLungNeural", "雲龍（粵語·男）", "zh-HK", false),
    )

    val voices: List<String> get() = catalog.map { it.name }

    /** Returns MP3 bytes, or throws after retries on network/protocol failure.
     *  Connection resets are transient on this endpoint (Ku: connected,
     *  then "connection reset", then connected again): retry up to 3 times
     *  with backoff, fresh socket/token each attempt. 雲哲 (YunJhe) was
     *  muted on device while every other voice worked although the name
     *  zh-TW-YunJheNeural and zh-TW SSML lang are correct, so if it still
     *  yields no usable audio, substitute 雲希 (mainland male) rather
     *  than leaving the character silent. */
    fun synthesize(text: String, voice: String, pitchHz: Int, ratePct: Int,
                   timeoutMs: Int = 12_000, maxAttempts: Int = 3): ByteArray {
        var last: Throwable? = null
        for (attempt in 0 until maxAttempts) {
            try {
                val bytes = synthesizeOnce(text, voice, pitchHz, ratePct, timeoutMs)
                if (bytes.size >= 1024) return bytes
                last = IllegalStateException("edge-tts: audio too small (${bytes.size} bytes) for $voice")
            } catch (e: Throwable) {
                last = e
                val msg = (e.message ?: "") + e.javaClass.simpleName
                val transient = msg.contains("reset", true) || msg.contains("EOF", true) ||
                    msg.contains("closed", true) || msg.contains("no audio", true) ||
                    msg.contains("timed out", true) || msg.contains("timeout", true) ||
                    e is java.io.IOException
                if (!transient) break
            }
            if (attempt < maxAttempts - 1) runCatching { Thread.sleep(if (attempt == 0) 300L else 800L) }
        }
        if (voice == "zh-TW-YunJheNeural") {
            // Never silent: substitute another male voice, same prosody.
            return synthesizeOnce(text, "zh-CN-YunxiNeural", pitchHz, ratePct, timeoutMs)
                .also { if (it.size < 1024) throw IllegalStateException("edge-tts: substitute voice also empty") }
        }
        throw last ?: IllegalStateException("edge-tts: failed")
    }

    /** Quick health check for the background recovery probe. */
    fun probe(voice: String): Boolean = runCatching {
        synthesizeOnce("你好", voice, 0, 0, 5_000).isNotEmpty()
    }.getOrDefault(false)

    private fun synthesizeOnce(text: String, voice: String, pitchHz: Int, ratePct: Int,
                               timeoutMs: Int = 12_000): ByteArray {
        val connId = UUID.randomUUID().toString().replace("-", "")
        val socket = connect(timeoutMs)
        try {
            socket.soTimeout = timeoutMs
            val out = socket.outputStream
            val input = BufferedInputStream(socket.inputStream)
            handshake(out, input, connId)
            sendText(out, configMessage())
            sendText(out, ssmlMessage(text, voice, pitchHz, ratePct))
            val audio = ByteArrayOutputStream()
            while (true) {
                val frame = readFrame(input) ?: break
                when (frame.opcode) {
                    0x1 -> if (String(frame.payload, Charsets.UTF_8).contains("Path:turn.end")) {
                        if (audio.size() == 0) throw IllegalStateException("edge-tts: no audio")
                        return audio.toByteArray()
                    }
                    0x2 -> appendAudio(frame.payload, audio)
                    0x8 -> break
                    0x9 -> sendFrame(out, 0xA, frame.payload)   // ping -> pong
                }
            }
            if (audio.size() == 0) throw IllegalStateException("edge-tts: connection closed, no audio")
            return audio.toByteArray()
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun connect(timeoutMs: Int = 12_000): Socket {
        val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
        val socket = factory.createSocket() as SSLSocket
        socket.soTimeout = timeoutMs
        socket.connect(java.net.InetSocketAddress(HOST, 443), timeoutMs)
        runCatching {
            val params = socket.sslParameters
            params.serverNames = listOf(SNIHostName(HOST))
            socket.sslParameters = params
        }
        socket.startHandshake()
        return socket
    }

    /** Random MUID cookie, as edge-tts sends (DRM.headers_with_muid). */
    private fun muid(): String {
        val b = ByteArray(16).also { SecureRandom().nextBytes(it) }
        return b.joinToString("") { "%02X".format(it) }
    }

    private fun handshake(out: OutputStream, input: InputStream, connId: String) {
        val key = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val req = buildString {
            append("GET ${path(connId)} HTTP/1.1\r\n")
            append("Host: $HOST\r\n")
            append("Upgrade: websocket\r\n")
            append("Connection: Upgrade\r\n")
            append("Sec-WebSocket-Key: ${Base64.encodeToString(key, Base64.NO_WRAP)}\r\n")
            append("Sec-WebSocket-Version: 13\r\n")
            append("Origin: chrome-extension://jdiccldimpdaibmpdkjnbmckianbfold\r\n")
            append("User-Agent: Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/143.0.0.0 Safari/537.36 Edg/143.0.0.0\r\n")
            append("Sec-CH-UA: \" Not;A Brand\";v=\"99\", \"Microsoft Edge\";v=\"143\", \"Chromium\";v=\"143\"\r\n")
            append("Sec-CH-UA-Mobile: ?0\r\n")
            append("Sec-CH-UA-Platform: \"Windows\"\r\n")
            append("Cookie: muid=${muid()};\r\n")
            append("Accept-Language: en-US,en;q=0.9\r\n")
            append("Cache-Control: no-cache\r\n")
            append("Pragma: no-cache\r\n")
            append("\r\n")
        }
        out.write(req.toByteArray(Charsets.US_ASCII)); out.flush()
        // Read status line + headers up to the blank line.
        val head = ByteArrayOutputStream()
        var matched = 0
        val end = byteArrayOf(13, 10, 13, 10)
        while (matched < 4) {
            val b = input.read()
            if (b < 0) throw IllegalStateException("edge-tts: handshake EOF")
            head.write(b)
            matched = if (b.toByte() == end[matched]) matched + 1 else if (b == 13) 1 else 0
            if (head.size() > 16_384) throw IllegalStateException("edge-tts: handshake too large")
        }
        val headText = String(head.toByteArray(), Charsets.US_ASCII)
        val status = headText.lineSequence().firstOrNull().orEmpty()
        if (!status.contains("101")) {
            val detail = headText.lineSequence().drop(1)
                .filter { it.isNotBlank() }.take(3).joinToString(" | ")
            throw IllegalStateException("edge-tts handshake: $status" +
                if (detail.isNotEmpty()) " ($detail)" else "")
        }
    }

    private fun configMessage(): String =
        "Path: speech.config\r\n" +
        "Content-Type: application/json; charset=utf-8\r\n\r\n" +
        "{\"context\":{\"synthesis\":{\"audio\":{\"metadataoptions\":" +
        "{\"sentenceBoundaryEnabled\":\"false\",\"wordBoundaryEnabled\":\"false\"}," +
        "\"outputFormat\":\"audio-24khz-48kbitrate-mono-mp3\"}}}}"

    private fun ssmlMessage(text: String, voice: String, pitchHz: Int, ratePct: Int): String {
        val pitch = (if (pitchHz >= 0) "+" else "") + pitchHz + "Hz"
        val rate = (if (ratePct >= 0) "+" else "") + ratePct + "%"
        val esc = text.filter { it.code >= 0x20 || it == '\n' }
            .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            .replace("\"", "&quot;").replace("'", "&apos;")
        val lang = catalog.firstOrNull { it.name == voice }?.locale ?: "zh-TW"
        val ssml = "<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='$lang'>" +
            "<voice name='$voice'><prosody pitch='$pitch' rate='$rate' volume='+0%'>$esc</prosody></voice></speak>"
        return "X-RequestId:${UUID.randomUUID().toString().replace("-", "")}\r\n" +
            "Content-Type: application/ssml+xml\r\n" +
            "Path: ssml\r\n\r\n" + ssml
    }

    private fun appendAudio(payload: ByteArray, audio: ByteArrayOutputStream) {
        if (payload.size < 2) return
        val headerLen = ((payload[0].toInt() and 0xFF) shl 8) or (payload[1].toInt() and 0xFF)
        if (2 + headerLen > payload.size) return
        val header = String(payload, 2, headerLen, Charsets.US_ASCII)
        if (!header.contains("Path:audio")) return
        audio.write(payload, 2 + headerLen, payload.size - 2 - headerLen)
    }

    // ---- RFC 6455 framing ---------------------------------------------------

    private class Frame(val opcode: Int, val payload: ByteArray)

    /** Reads one complete message, reassembling fragmented frames. */
    private fun readFrame(input: InputStream): Frame? {
        var opcode = -1
        val data = ByteArrayOutputStream()
        while (true) {
            val b0 = input.read(); if (b0 < 0) return null
            val b1 = input.read(); if (b1 < 0) return null
            val fin = b0 and 0x80 != 0
            val op = b0 and 0x0F
            val masked = b1 and 0x80 != 0
            var len = (b1 and 0x7F).toLong()
            if (len == 126L) len = (readByte(input) shl 8 or readByte(input)).toLong()
            else if (len == 127L) { len = 0; repeat(8) { len = len shl 8 or readByte(input).toLong() } }
            if (len > 8_000_000) throw IllegalStateException("edge-tts: frame too large")
            val mask = if (masked) ByteArray(4) { readByte(input).toByte() } else null
            val payload = ByteArray(len.toInt())
            var off = 0
            while (off < payload.size) {
                val n = input.read(payload, off, payload.size - off)
                if (n < 0) return null
                off += n
            }
            if (mask != null) for (i in payload.indices) payload[i] = (payload[i].toInt() xor mask[i % 4].toInt()).toByte()
            if (op == 0x9 || op == 0xA || op == 0x8) return Frame(op, payload)  // control frames are never fragmented
            if (op != 0x0) opcode = op
            data.write(payload)
            if (fin) return Frame(if (opcode < 0) 0x1 else opcode, data.toByteArray())
        }
    }

    private fun readByte(input: InputStream): Int {
        val b = input.read()
        if (b < 0) throw IllegalStateException("edge-tts: unexpected EOF")
        return b
    }

    private fun sendText(out: OutputStream, text: String) = sendFrame(out, 0x1, text.toByteArray(Charsets.UTF_8))

    /** Client frames must be masked. */
    private fun sendFrame(out: OutputStream, opcode: Int, payload: ByteArray) {
        val mask = ByteArray(4).also { SecureRandom().nextBytes(it) }
        val head = ByteArrayOutputStream()
        head.write(0x80 or opcode)
        when {
            payload.size < 126 -> head.write(0x80 or payload.size)
            payload.size < 65_536 -> { head.write(0x80 or 126); head.write(payload.size shr 8); head.write(payload.size) }
            else -> {
                head.write(0x80 or 127)
                var v = payload.size.toLong()
                val ext = ByteArray(8)
                for (i in 7 downTo 0) { ext[i] = v.toByte(); v = v shr 8 }
                head.write(ext)
            }
        }
        head.write(mask)
        out.write(head.toByteArray())
        val masked = ByteArray(payload.size) { (payload[it].toInt() xor mask[it % 4].toInt()).toByte() }
        out.write(masked)
        out.flush()
    }
}
