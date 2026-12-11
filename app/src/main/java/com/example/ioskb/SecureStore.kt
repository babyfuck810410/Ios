package com.example.ioskb

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec

data class Entry(val id: Long, val ts: Long, val sent: Boolean, val text: String)

/** 隱私密碼（PBKDF2 雜湊）＋ 歷史訊息（Android Keystore AES-GCM 加密後存 SQLite） */
object SecureStore {
    private const val ALIAS = "ioskb_history_key"
    private const val MAX_ENTRIES = 500
    private var helper: Db? = null

    private class Db(c: Context) : SQLiteOpenHelper(c, "history.db", null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE h(id INTEGER PRIMARY KEY AUTOINCREMENT, ts INTEGER, sent INTEGER, txt TEXT)")
        }
        override fun onUpgrade(db: SQLiteDatabase, o: Int, n: Int) {}
    }

    private fun db(c: Context): SQLiteDatabase =
        (helper ?: Db(c.applicationContext).also { helper = it }).writableDatabase

    // ---------- 加解密 ----------
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        g.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
        )
        return g.generateKey()
    }

    private fun enc(s: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        return Base64.encodeToString(c.iv + c.doFinal(s.toByteArray()), Base64.NO_WRAP)
    }

    private fun dec(s: String): String {
        val b = Base64.decode(s, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b, 0, 12))
        return String(c.doFinal(b, 12, b.size - 12))
    }

    // ---------- 隱私密碼 ----------
    private fun prefs(c: Context) = c.getSharedPreferences("ioskb", Context.MODE_PRIVATE)
    fun isSet(c: Context) = prefs(c).contains("hash")

    private fun derive(p: String, salt: ByteArray): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(p.toCharArray(), salt, 120_000, 256)).encoded

    fun setPassword(c: Context, p: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        prefs(c).edit()
            .putString("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString("hash", Base64.encodeToString(derive(p, salt), Base64.NO_WRAP))
            .apply()
    }

    fun verify(c: Context, p: String): Boolean {
        if (p.isEmpty()) return false
        val s = prefs(c).getString("salt", null) ?: return false
        val h = prefs(c).getString("hash", null) ?: return false
        return MessageDigest.isEqual(
            Base64.decode(h, Base64.NO_WRAP),
            derive(p, Base64.decode(s, Base64.NO_WRAP))
        )
    }

    // ---------- 歷史訊息 ----------
    @Synchronized
    fun add(c: Context, text: String, sent: Boolean) {
        val d = db(c)
        d.rawQuery("SELECT id, txt FROM h ORDER BY id DESC LIMIT 1", null).use { cur ->
            if (cur.moveToFirst() && runCatching { dec(cur.getString(1)) }.getOrNull() == text) {
                if (sent) d.update(
                    "h",
                    ContentValues().apply { put("sent", 1); put("ts", System.currentTimeMillis()) },
                    "id=?", arrayOf(cur.getLong(0).toString())
                )
                return
            }
        }
        d.insert("h", null, ContentValues().apply {
            put("ts", System.currentTimeMillis()); put("sent", if (sent) 1 else 0); put("txt", enc(text))
        })
        d.execSQL("DELETE FROM h WHERE id NOT IN (SELECT id FROM h ORDER BY id DESC LIMIT $MAX_ENTRIES)")
    }

    @Synchronized
    fun list(c: Context): List<Entry> {
        val out = mutableListOf<Entry>()
        db(c).rawQuery("SELECT id, ts, sent, txt FROM h ORDER BY id DESC", null).use { cur ->
            while (cur.moveToNext()) {
                val t = runCatching { dec(cur.getString(3)) }.getOrNull() ?: continue
                out += Entry(cur.getLong(0), cur.getLong(1), cur.getInt(2) == 1, t)
            }
        }
        return out
    }

    @Synchronized
    fun delete(c: Context, id: Long) { db(c).delete("h", "id=?", arrayOf(id.toString())) }
}
