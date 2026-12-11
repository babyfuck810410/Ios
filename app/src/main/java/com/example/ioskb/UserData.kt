package com.example.ioskb

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.charset.StandardCharsets

/** 使用者詞庫（聯絡人姓名）與常用短語；內部以 JSON 儲存，匯出為 SQLite .db。 */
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

    /** Create an SQLite backup using the user_word/user_phrase table family in the supplied DB template. */
    @Synchronized
    fun toDatabaseBytes(c: Context): ByteArray {
        ensure(c)
        val temp = File(c.cacheDir, "ioskb_backup_${System.nanoTime()}.db")
        val db = SQLiteDatabase.openOrCreateDatabase(temp, null)
        try {
            db.beginTransaction()
            try {
                db.execSQL("CREATE TABLE android_metadata (locale VARCHAR)")
                db.insert("android_metadata", null, ContentValues().apply { put("locale", "zh_TW") })
                db.execSQL("CREATE TABLE user_word (word TEXT, icmcvwsn TEXT, time_grid INTEGER, usage_cnt INTEGER)")
                db.execSQL("CREATE INDEX idx_user_word_0 ON user_word (icmcvwsn, time_grid, usage_cnt)")
                db.execSQL("CREATE TABLE user_phrase (phrase TEXT, time_grid INTEGER, usage_cnt INTEGER, type TEXT)")
                db.execSQL("CREATE INDEX idx_user_phrase_0 ON user_phrase (phrase, time_grid, usage_cnt)")
                for (n in 2..8) {
                    val phoneticColumns = (1..n).joinToString("") { ",i$it TEXT,m$it TEXT,v$it TEXT,s$it TEXT" }
                    db.execSQL("CREATE TABLE user_phrase_$n (phrase TEXT, time_grid INTEGER, usage_cnt INTEGER$phoneticColumns,type TEXT)")
                    db.execSQL("CREATE INDEX idx_user_phrase_${n}_0 ON user_phrase_$n (phrase)")
                    db.execSQL("CREATE INDEX idx_user_phrase_$n ON user_phrase_$n (" + (1..n).joinToString(",") { "i$it" } + ")")
                }
                db.execSQL("CREATE TABLE user_shortcuts (id INTEGER PRIMARY KEY AUTOINCREMENT, seq INTEGER NOT NULL, shortcut TEXT NOT NULL)")

                // Preserve app-specific source labels and phrase ordering while keeping the template tables usable.
                db.execSQL("CREATE TABLE iosk_user_words (word TEXT NOT NULL, zhuyin TEXT NOT NULL, source TEXT NOT NULL)")
                db.execSQL("CREATE TABLE iosk_user_phrases (position INTEGER NOT NULL, phrase TEXT NOT NULL)")
                for (w in words) {
                    val values = ContentValues().apply {
                        put("word", w.w); put("icmcvwsn", w.z); put("time_grid", 0); put("usage_cnt", 0)
                    }
                    db.insertOrThrow("user_word", null, values)
                    db.insertOrThrow("iosk_user_words", null, ContentValues().apply {
                        put("word", w.w); put("zhuyin", w.z); put("source", w.src)
                    })
                }
                phrases.forEachIndexed { index, phrase ->
                    db.insertOrThrow("user_phrase", null, ContentValues().apply {
                        put("phrase", phrase); put("time_grid", 0); put("usage_cnt", 0); put("type", "user")
                    })
                    db.insertOrThrow("iosk_user_phrases", null, ContentValues().apply {
                        put("position", index); put("phrase", phrase)
                    })
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        } finally {
            db.close()
        }
        return try { temp.readBytes() } finally { temp.delete() }
    }

    @Synchronized
    fun restore(c: Context, json: String): Boolean = try {
        ensure(c); parse(json); save(c); true
    } catch (e: Exception) { false }

    /** Restore the SQLite template, while accepting previous JSON backups (including JSON files named .db). */
    @Synchronized
    fun restoreBackup(c: Context, bytes: ByteArray): Boolean {
        ensure(c)
        val sqliteHeader = "SQLite format 3\u0000".toByteArray(StandardCharsets.US_ASCII)
        return if (bytes.size >= sqliteHeader.size && sqliteHeader.indices.all { bytes[it] == sqliteHeader[it] }) {
            restoreDatabase(c, bytes)
        } else {
            restore(c, String(bytes, StandardCharsets.UTF_8))
        }
    }

    private fun tableExists(db: SQLiteDatabase, name: String): Boolean =
        db.rawQuery("SELECT 1 FROM sqlite_master WHERE type='table' AND name=?", arrayOf(name)).use { it.moveToFirst() }

    private fun columns(db: SQLiteDatabase, table: String): Set<String> =
        db.rawQuery("PRAGMA table_info($table)", null).use { cursor ->
            buildSet { while (cursor.moveToNext()) add(cursor.getString(1)) }
        }

    private fun restoreDatabase(c: Context, bytes: ByteArray): Boolean {
        val temp = File(c.cacheDir, "ioskb_restore_${System.nanoTime()}.db")
        return try {
            temp.writeBytes(bytes)
            val db = SQLiteDatabase.openDatabase(temp.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
            try {
                val hasWords = tableExists(db, "iosk_user_words") || tableExists(db, "user_word")
                val hasPhrases = tableExists(db, "iosk_user_phrases") || tableExists(db, "user_phrase")
                if (!hasWords && !hasPhrases) return false

                val restoredWords = ArrayList<UWord>()
                if (tableExists(db, "iosk_user_words")) {
                    db.rawQuery("SELECT word, zhuyin, source FROM iosk_user_words", null).use { cursor ->
                        while (cursor.moveToNext()) {
                            val word = cursor.getString(0) ?: continue
                            val z = cursor.getString(1) ?: continue
                            restoredWords.add(UWord(word, z, cursor.getString(2) ?: "user"))
                        }
                    }
                } else if (tableExists(db, "user_word")) {
                    val cols = columns(db, "user_word")
                    if ("word" in cols && "icmcvwsn" in cols) {
                        db.rawQuery("SELECT word, icmcvwsn FROM user_word", null).use { cursor ->
                            while (cursor.moveToNext()) {
                                val word = cursor.getString(0) ?: continue
                                val z = cursor.getString(1) ?: continue
                                restoredWords.add(UWord(word, z, "user"))
                            }
                        }
                    }
                }

                val restoredPhrases = ArrayList<String>()
                if (tableExists(db, "iosk_user_phrases")) {
                    db.rawQuery("SELECT phrase FROM iosk_user_phrases ORDER BY position", null).use { cursor ->
                        while (cursor.moveToNext()) cursor.getString(0)?.let { restoredPhrases.add(it) }
                    }
                } else {
                    for (table in listOf("user_phrase") + (2..8).map { "user_phrase_$it" }) {
                        if (!tableExists(db, table) || "phrase" !in columns(db, table)) continue
                        db.rawQuery("SELECT phrase FROM $table", null).use { cursor ->
                            while (cursor.moveToNext()) cursor.getString(0)?.let { if (it !in restoredPhrases) restoredPhrases.add(it) }
                        }
                    }
                }

                words.clear(); words.addAll(restoredWords)
                phrases.clear(); phrases.addAll(restoredPhrases)
                version++
                save(c)
                true
            } finally {
                db.close()
            }
        } catch (e: Exception) {
            false
        } finally {
            temp.delete()
        }
    }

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
