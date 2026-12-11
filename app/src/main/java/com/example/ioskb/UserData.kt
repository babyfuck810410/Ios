package com.example.ioskb

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** 使用者詞庫（聯絡人姓名）＋ 常用短語，存成 JSON，可放內部或外部儲存、可備份還原 */
object UserData {
    private val words = ArrayList<UWord>()
    private val phrases = ArrayList<String>()
    private var loaded = false
    private var cache: List<UWord> = emptyList()
    private var cacheVer = -1
    @Volatile private var version = 0

    fun isExternal(c: Context) = Prefs.bool(c, K.DICT_EXT, false)

    private fun dirOf(c: Context, external: Boolean): File =
        if (external) (c.getExternalFilesDir(null) ?: c.filesDir) else c.filesDir

    private fun file(c: Context) = File(dirOf(c, isExternal(c)), "userdata.json")

    @Synchronized
    fun ensure(c: Context) {
        if (loaded) return
        runCatching { val f = file(c); if (f.exists()) parse(f.readText()) }
        loaded = true
    }

    private fun parse(s: String) {
        val o = JSONObject(s)
        words.clear(); phrases.clear()
        o.optJSONArray("words")?.let { a ->
            for (i in 0 until a.length()) {
                val x = a.getJSONObject(i)
                words.add(UWord(x.getString("w"), x.getString("z"), x.optString("s", "user")))
            }
        }
        o.optJSONArray("phrases")?.let { a -> for (i in 0 until a.length()) phrases.add(a.getString(i)) }
        version++
    }

    @Synchronized
    fun toJson(c: Context): String {
        ensure(c)
        val o = JSONObject()
        val wa = JSONArray()
        for (w in words) wa.put(JSONObject().put("w", w.w).put("z", w.z).put("s", w.src))
        o.put("words", wa)
        o.put("phrases", JSONArray(phrases))
        return o.toString()
    }

    @Synchronized
    fun restore(c: Context, json: String): Boolean = try {
        ensure(c); parse(json); save(c); true
    } catch (e: Exception) { false }

    @Synchronized
    private fun save(c: Context) {
        val f = file(c)
        f.parentFile?.mkdirs()
        f.writeText(toJson(c))
    }

    @Synchronized
    fun getWords(c: Context): List<UWord> {
        ensure(c)
        if (cacheVer != version) { cache = ArrayList(words); cacheVer = version }
        return cache
    }

    @Synchronized
    fun addWords(c: Context, list: List<UWord>) {
        ensure(c)
        val have = words.map { it.w + "|" + it.z }.toHashSet()
        for (w in list) if (have.add(w.w + "|" + w.z)) words.add(w)
        version++; save(c)
    }

    @Synchronized
    fun removeBySrc(c: Context, src: String): Int {
        ensure(c)
        val n = words.size
        words.removeAll { it.src == src }
        version++; save(c)
        return n - words.size
    }

    @Synchronized
    fun getPhrases(c: Context): MutableList<String> { ensure(c); return ArrayList(phrases) }

    @Synchronized
    fun setPhrases(c: Context, list: List<String>) {
        ensure(c); phrases.clear(); phrases.addAll(list); version++; save(c)
    }

    @Synchronized
    fun moveTo(c: Context, external: Boolean): Boolean {
        ensure(c)
        val old = file(c)
        Prefs.set(c, K.DICT_EXT, external)
        return try {
            save(c)
            if (old.exists() && old.absolutePath != file(c).absolutePath) old.delete()
            true
        } catch (e: Exception) {
            Prefs.set(c, K.DICT_EXT, !external)
            false
        }
    }
}
