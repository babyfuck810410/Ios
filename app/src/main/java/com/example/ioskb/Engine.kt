package com.example.ioskb

import java.io.InputStream
import java.util.TreeMap

class UWord(val w: String, val z: String, val src: String)
class Cand(val text: String, val used: Int)

/** 注音字詞引擎：單字、詞彙、整句組字、簡拼、聯想 */
object Engine {
    const val TONES = "ˊˇˋ˙"
    val chars = TreeMap<String, String>()   // 音節 -> 漢字（依字頻）
    val words = TreeMap<String, String>()   // "音節 音節" -> 詞 詞 …（依詞頻）
    private val assocMap = HashMap<Char, List<String>>()
    private val rev = HashMap<Char, String>()
    @Volatile var ready = false

    fun hasTone(s: String) = s.any { TONES.indexOf(it) >= 0 }

    @Synchronized
    fun load(open: (String) -> InputStream) {
        if (ready) return
        runCatching {
            open("zhuyin.txt").bufferedReader().useLines { ls ->
                ls.forEach { l -> val i = l.indexOf(' '); if (i > 0) chars[l.substring(0, i)] = l.substring(i + 1) }
            }
        }
        runCatching {
            open("words.txt").bufferedReader().useLines { ls ->
                ls.forEach { l -> val i = l.indexOf('\t'); if (i > 0) words[l.substring(0, i)] = l.substring(i + 1) }
            }
        }
        runCatching {
            open("assoc.txt").bufferedReader().useLines { ls ->
                ls.forEach { l ->
                    val i = l.indexOf('\t')
                    if (i == 1) assocMap[l[0]] = l.substring(2).split(' ')
                }
            }
        }
        val rank = HashMap<Char, Int>()
        for ((s, cs) in chars) {
            for (i in cs.indices) {
                val c = cs[i]
                val old = rank[c]
                if (old == null || i < old) { rank[c] = i; rev[c] = s }
            }
        }
        ready = true
    }

    fun assoc(last: Char): List<String> = assocMap[last] ?: emptyList()

    /** 姓名轉注音（取每個字最常見的讀音，破音字可能不準） */
    fun nameToZhuyin(name: String): String? {
        val parts = ArrayList<String>()
        for (c in name) parts.add(rev[c] ?: return null)
        return parts.joinToString(" ")
    }

    fun candidates(done: List<String>, cur: String, wordN: Int, uw: List<UWord>): List<Cand> {
        if (!ready) return emptyList()
        val seq: List<String> = if (cur.isEmpty()) done else done + cur
        val n = seq.size
        if (n == 0) return emptyList()
        val out = LinkedHashMap<String, Cand>()
        fun add(t: String, used: Int) { if (out.size < 80 && !out.containsKey(t)) out[t] = Cand(t, used) }

        if (n >= wordN && n >= 2) sentence(seq)?.let { add(it, n) }

        for (k in n downTo 1) {
            val partial = (k == n && cur.isNotEmpty())
            val pre = seq.subList(0, k)
            for (u in uw) {
                val zs = u.z.split(' ')
                if (zs.size != k) continue
                var ok = true
                for (i in 0 until k) {
                    val last = (i == k - 1 && partial)
                    val match = if (last) zs[i].startsWith(pre[i]) else zs[i] == pre[i]
                    if (!match) { ok = false; break }
                }
                if (ok) add(u.w, k)
            }
            if (k == 1) {
                val s = pre[0]
                chars[s]?.forEach { add(it.toString(), 1) }
                if (partial && !hasTone(s)) {
                    for ((key, v) in chars.subMap(s, s + '\uFFFF')) {
                        if (key == s) continue
                        v.forEach { add(it.toString(), 1) }
                        if (out.size >= 80) break
                    }
                }
            } else {
                val key = pre.joinToString(" ")
                if (!partial) {
                    words[key]?.split(' ')?.forEach { add(it, k) }
                } else {
                    for ((key2, v) in words.subMap(key, key + '\uFFFF')) {
                        if (key2.count { it == ' ' } != k - 1) continue
                        v.split(' ').take(5).forEach { add(it, k) }
                        if (out.size >= 80) break
                    }
                }
            }
        }
        return out.values.toList()
    }

    /** 簡拼：只打每個字的聲母／第一個符號（依聯想詞頻排序） */
    fun abbr(cur: String): List<Cand> {
        if (!ready || cur.length < 2) return emptyList()
        val hits = ArrayList<Pair<Int, String>>()
        for ((key, v) in words) {
            val syl = key.split(' ')
            if (syl.size != cur.length) continue
            var ok = true
            for (i in syl.indices) {
                val s = syl[i].trimStart('\u02D9')
                if (s.isEmpty() || s[0] != cur[i]) { ok = false; break }
            }
            if (!ok) continue
            v.split(' ').take(6).forEachIndexed { j, w ->
                val r = assocMap[w[0]]?.indexOf(w.substring(1)) ?: -1
                hits.add(Pair(if (r >= 0) r else 50 + j, w))
            }
        }
        return hits.sortedBy { it.first }.map { it.second }.distinct().take(60).map { Cand(it, cur.length) }
    }

    private fun sentence(seq: List<String>): String? {
        val n = seq.size
        var pos = 0
        var segs = 0
        val sb = StringBuilder()
        while (pos < n) {
            var found: String? = null
            var len = minOf(6, n - pos)
            while (len >= 1) {
                val key = seq.subList(pos, pos + len).joinToString(" ")
                val w = if (len == 1) chars[key]?.firstOrNull()?.toString() else words[key]?.substringBefore(' ')
                if (w != null) { found = w; break }
                len--
            }
            if (found == null) return null
            sb.append(found)
            pos += len
            segs++
        }
        return if (segs >= 2) sb.toString() else null
    }
}
