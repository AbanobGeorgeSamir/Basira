package com.basira.app

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Teaching samples, stored locally in SharedPreferences as JSON.
 * Pack format is identical to the PWA (pack/unpack in index.html) so samples
 * are byte-compatible with the web version:
 *   [n: UInt32 LE][points: n*2 x UInt16 LE][descriptors: n*8 x UInt32 LE], Base64.
 */
class SampleStore(context: Context) {
    private val prefs = context.getSharedPreferences("basira", Context.MODE_PRIVATE)

    fun load(): MutableList<Sample> {
        val out = mutableListOf<Sample>()
        try {
            val arr = JSONArray(prefs.getString("orb2", "[]") ?: "[]")
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(unpack(o.getString("l"), o.getString("d")))
            }
        } catch (_: Exception) {
            // Corrupt storage: start empty, like the PWA's try/catch.
        }
        return out
    }

    fun save(samples: List<Sample>): Boolean {
        return try {
            val arr = JSONArray()
            for (s in samples) {
                val o = JSONObject()
                o.put("l", s.label)
                o.put("d", pack(s))
                arr.put(o)
            }
            prefs.edit().putString("orb2", arr.toString()).apply()
            true
        } catch (_: Exception) {
            false
        }
    }

    fun pack(s: Sample): String {
        val buf = ByteBuffer.allocate(4 + s.n * 4 + s.n * 32).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(s.n)
        for (i in 0 until s.n * 2) buf.putShort(s.pts[i].toInt().toShort())
        for (i in 0 until s.n * 8) buf.putInt(s.des[i])
        return Base64.encodeToString(buf.array(), Base64.NO_WRAP)
    }

    fun unpack(label: String, b64: String): Sample {
        val u8 = Base64.decode(b64, Base64.DEFAULT)
        val buf = ByteBuffer.wrap(u8).order(ByteOrder.LITTLE_ENDIAN)
        val n = buf.int
        val pts = FloatArray(n * 2)
        for (i in 0 until n * 2) pts[i] = (buf.short.toInt() and 0xFFFF).toFloat()
        val des = IntArray(n * 8)
        for (i in 0 until n * 8) des[i] = buf.int
        return Sample(label, n, pts, des)
    }

    /** Counts per label, like the PWA's groups(). */
    fun groups(samples: List<Sample>): List<Pair<String, Int>> {
        val c = linkedMapOf<String, Int>()
        for (s in samples) c[s.label] = (c[s.label] ?: 0) + 1
        return c.entries.map { it.key to it.value }
    }
}
