package com.example.ioskb

import android.content.Context

object K {
    const val BLACK = "black_keys"
    const val STYLE_PORT = "style_port"
    const val STYLE_LAND = "style_land"
    const val ZY_SOFT = "zy_soft"
    const val ZY_HARD = "zy_hard"
    const val SND_ON = "snd_on"
    const val SND_TYPE = "snd_type"
    const val VIB = "vib"
    const val NUM_ROW = "num_row"
    const val FAN_ANIM = "fan_anim"
    const val ALL_ANIM = "all_anim"
    const val TOOLBAR = "toolbar"
    const val FAN_ITEMS = "fan_items"
    const val SWIPE = "swipe"
    const val ZY_POS = "zy_pos"
    const val WORD_N = "word_n"
    const val FUZZY = "fuzzy"
    const val ASSOC = "assoc"
    const val PREVIEW = "preview"
    const val AUTOCAP = "autocap"
    const val VOICE_LANG = "voice_lang"
    const val DICT_EXT = "dict_ext"
}

object Prefs {
    private fun sp(c: Context) = c.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)
    fun bool(c: Context, k: String, d: Boolean) = sp(c).getBoolean(k, d)
    fun str(c: Context, k: String, d: String): String = sp(c).getString(k, d) ?: d
    fun int(c: Context, k: String, d: Int): Int = str(c, k, d.toString()).toIntOrNull() ?: d
    fun set(c: Context, k: String, v: Any) {
        val e = sp(c).edit()
        if (v is Boolean) e.putBoolean(k, v) else e.putString(k, v.toString())
        e.apply()
    }
}
