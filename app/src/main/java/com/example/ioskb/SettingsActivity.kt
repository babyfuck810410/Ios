package com.example.ioskb

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.provider.ContactsContract
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 鍵盤參數設定 */
class SettingsActivity : Activity() {
    private lateinit var box: LinearLayout
    private val RC_BACKUP = 11
    private val RC_RESTORE = 12
    private val RC_PERM = 21

    private val STYLE = listOf("full" to "標準全鍵", "pc" to "電腦鍵盤")
    private val SOFT = listOf("dachen" to "標準式（大千式）", "seq" to "注音順序式")
    private val HARD = listOf("abbr" to "標準大千式（簡拼）", "full" to "標準大千式（完整）", "off" to "關閉（直接輸入英文）")
    private val SNDT = listOf("std" to "標準聲", "click" to "清脆聲", "soft" to "低沉聲")
    private val VIB = listOf("off" to "不振動", "weak" to "輕微振動", "strong" to "強力振動")
    private val TOOLBAR = listOf("voice" to "語音輸入", "phrase" to "常用短語", "paste" to "貼上", "ime" to "切換輸入法", "settings" to "鍵盤設定")
    private val FAN = listOf("zhuyin" to "注音", "english" to "英文", "symbol" to "數字符號", "voice" to "語音輸入", "phrase" to "常用短語", "ime" to "切換輸入法")
    private val SWIPE = listOf("space" to "空白鍵左右滑動切換中英文", "delete" to "刪除鍵向左滑動清除", "up" to "英文字母上排按鍵上滑輸入數字", "zhuyin" to "注音按鍵輕滑選取相鄰符號")
    private val ZYPOS = listOf("above" to "固定在候選字上方", "left" to "顯示在候選字左側", "inline" to "直接顯示在輸入欄")
    private val WORDN = (2..8).map { it.toString() to it.toString() }
    private val LANGS = listOf("zh-TW" to "國語（臺灣）", "yue-HK" to "粵語（香港）", "en-US" to "English", "ja-JP" to "日本語")

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val sv = ScrollView(this)
        sv.fitsSystemWindows = true
        sv.addView(box)
        setContentView(sv)
        build()
    }

    // ---------------- 畫面 ----------------
    private fun build() {
        box.removeAllViews()
        box.addView(TextView(this).apply {
            text = "鍵盤參數設定"; textSize = 24f; setPadding(dp(20), dp(24), dp(20), dp(8))
        })
        item("隱私密碼與歷史訊息", "設定／變更隱私密碼、啟用鍵盤") { startActivity(Intent(this, SetupActivity::class.java)) }

        header("鍵盤外觀與輸入")
        toggle("黑鍵帽", K.BLACK, false, "使用黑色鍵帽與深色鍵盤背景")
        item("鍵盤樣式", "直立：${label(STYLE, K.STYLE_PORT, "full")}、橫置：${label(STYLE, K.STYLE_LAND, "pc")}") {
            choose("直立鍵盤樣式", K.STYLE_PORT, STYLE, "full") {
                choose("橫置鍵盤樣式", K.STYLE_LAND, STYLE, "pc", null)
            }
        }
        item("軟鍵盤注音排列", label(SOFT, K.ZY_SOFT, "dachen")) { choose("軟鍵盤注音排列", K.ZY_SOFT, SOFT, "dachen", null) }
        item("硬鍵盤注音排列", label(HARD, K.ZY_HARD, "abbr")) { choose("硬鍵盤注音排列", K.ZY_HARD, HARD, "abbr", null) }
        item("按鍵聲音與振動", soundSummary()) { soundDialog() }
        toggle("英文鍵盤上排固定顯示數字", K.NUM_ROW, false, "大寫模式顯示符號")
        toggle("動畫顯示鍵盤選擇扇子", K.FAN_ANIM, true, null)
        toggle("啟用所有動畫顯示效果", K.ALL_ANIM, true, null)
        item("工具列按鈕顯示設定", "選擇要在工具列顯示的按鈕") { multi("工具列按鈕", K.TOOLBAR, TOOLBAR, "voice,phrase,ime,settings") }
        item("扇子中顯示項目", "可以關掉不想在扇子中顯示的項目（長按 🌐 鍵開啟）") {
            multi("扇子中顯示項目", K.FAN_ITEMS, FAN, "zhuyin,english,symbol,voice,phrase,ime")
        }
        item("鍵盤滑動功能", "可以關掉不想在鍵盤上滑動時觸發某功能") { multi("鍵盤滑動功能", K.SWIPE, SWIPE, "space,delete,up,zhuyin") }
        item("輸入注音的顯示位置", label(ZYPOS, K.ZY_POS, "above")) { choose("輸入注音的顯示位置", K.ZY_POS, ZYPOS, "above", null) }
        item("開始延長找詞的字數", Prefs.int(this, K.WORD_N, 4).toString()) {
            choose("連續輸入幾個音節後，開始自動組整句", K.WORD_N, WORDN, "4", null)
        }
        toggle("智慧鄰近修正", K.FUZZY, false, "根據鄰近按鍵預測可能要輸入的詞彙")
        toggle("顯示聯想字詞", K.ASSOC, true, "根據前一個字或詞提出建議")
        toggle("顯示按鍵預覽氣泡", K.PREVIEW, true, null)
        toggle("自動調整英文大小寫", K.AUTOCAP, true, null)

        header("語音輸入")
        item("語音輸入設定", "辨識語言：${label(LANGS, K.VOICE_LANG, "zh-TW")}") { choose("語音辨識語言", K.VOICE_LANG, LANGS, "zh-TW", null) }

        header("使用者詞庫相關")
        item("常用短語", "管理常用短語（共 ${UserData.getPhrases(this).size} 則）") { phrases() }
        item("匯入聯絡人姓名", "把通訊錄中的中文姓名加入使用者詞庫") { importContacts() }
        item("清除聯絡人姓名", "從使用者詞庫中刪除現存聯絡人") {
            val n = UserData.removeBySrc(this, "contact"); toast("已清除 $n 筆聯絡人姓名")
        }
        item("詞庫移至外部儲存", if (UserData.isExternal(this)) "目前詞庫在外部儲存（點一下移回內部）" else "目前詞庫在內部儲存") { moveDict() }
        item("備份使用者詞庫", "備份為 .db 檔到手機儲存空間") { backup() }
        item("還原使用者詞庫", "從備份檔還原（會取代目前的詞庫與常用短語）") { restore() }
    }

    private fun header(t: String) {
        box.addView(TextView(this).apply {
            text = t; textSize = 14f; setTextColor(Color.parseColor("#6750A4"))
            setPadding(dp(20), dp(22), dp(20), dp(6))
        })
    }

    private fun rowView(title: String, summary: String?, sw: Switch?): Pair<LinearLayout, TextView> {
        val sum = TextView(this).apply {
            text = summary ?: ""; textSize = 13f; setTextColor(Color.parseColor("#7A7A7A"))
            visibility = if (summary.isNullOrEmpty()) View.GONE else View.VISIBLE
        }
        val left = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(context).apply { text = title; textSize = 17f; setTextColor(Color.BLACK) })
            addView(sum)
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(12))
            addView(left, LinearLayout.LayoutParams(0, -2, 1f))
            if (sw != null) addView(sw)
        }
        return Pair(row, sum)
    }

    private fun item(title: String, summary: String?, onClick: () -> Unit) {
        val (row, _) = rowView(title, summary, null)
        row.setOnClickListener { onClick() }
        box.addView(row)
    }

    private fun toggle(title: String, key: String, def: Boolean, summary: String?) {
        val sw = Switch(this)
        sw.isChecked = Prefs.bool(this, key, def)
        sw.isClickable = false
        val (row, sum) = rowView(title, summary ?: if (sw.isChecked) "開啟" else "關閉", sw)
        row.setOnClickListener {
            sw.isChecked = !sw.isChecked
            Prefs.set(this, key, sw.isChecked)
            if (summary == null) sum.text = if (sw.isChecked) "開啟" else "關閉"
        }
        box.addView(row)
    }

    // ---------------- 對話框工具 ----------------
    private fun label(opts: List<Pair<String, String>>, key: String, def: String): String {
        val v = Prefs.str(this, key, def)
        return opts.firstOrNull { it.first == v }?.second ?: ""
    }

    private fun choose(title: String, key: String, opts: List<Pair<String, String>>, def: String, next: (() -> Unit)?) {
        val cur = Prefs.str(this, key, def)
        val idx = opts.indexOfFirst { it.first == cur }
        AlertDialog.Builder(this).setTitle(title)
            .setSingleChoiceItems(opts.map { it.second }.toTypedArray(), idx) { d, i ->
                Prefs.set(this, key, opts[i].first)
                d.dismiss()
                if (next != null) next() else build()
            }
            .setNegativeButton("取消", null).show()
    }

    private fun multi(title: String, key: String, opts: List<Pair<String, String>>, def: String) {
        val cur = Prefs.str(this, key, def).split(',').filter { it.isNotEmpty() }.toSet()
        val checked = BooleanArray(opts.size) { opts[it].first in cur }
        AlertDialog.Builder(this).setTitle(title)
            .setMultiChoiceItems(opts.map { it.second }.toTypedArray(), checked) { _, i, c -> checked[i] = c }
            .setPositiveButton("確定") { _, _ ->
                Prefs.set(this, key, opts.filterIndexed { i, _ -> checked[i] }.joinToString(",") { it.first })
                build()
            }
            .setNegativeButton("取消", null).show()
    }

    private fun soundSummary(): String {
        val on = Prefs.bool(this, K.SND_ON, false)
        return (if (on) "有聲" else "靜音") + "，按鍵音：" + label(SNDT, K.SND_TYPE, "std") + "，" + label(VIB, K.VIB, "off")
    }

    private fun soundDialog() {
        AlertDialog.Builder(this).setTitle("按鍵聲音")
            .setSingleChoiceItems(arrayOf("靜音", "有聲"), if (Prefs.bool(this, K.SND_ON, false)) 1 else 0) { d, i ->
                Prefs.set(this, K.SND_ON, i == 1)
                d.dismiss()
                choose("按鍵音", K.SND_TYPE, SNDT, "std") {
                    choose("按鍵振動", K.VIB, VIB, "off", null)
                }
            }.setNegativeButton("取消", null).show()
    }

    // ---------------- 常用短語 ----------------
    private fun phrases() {
        val list = UserData.getPhrases(this)
        val labels = list.map { if (it.length > 30) it.take(30) + "…" else it } + "＋ 新增常用短語"
        AlertDialog.Builder(this).setTitle("常用短語")
            .setItems(labels.toTypedArray()) { _, i -> editPhrase(if (i == list.size) null else i) }
            .setNegativeButton("關閉") { _, _ -> build() }
            .setOnCancelListener { build() }
            .show()
    }

    private fun editPhrase(idx: Int?) {
        val et = EditText(this)
        et.hint = "輸入常用短語"
        et.minLines = 2
        if (idx != null) et.setText(UserData.getPhrases(this)[idx])
        val b = AlertDialog.Builder(this).setTitle(if (idx == null) "新增常用短語" else "編輯常用短語").setView(et)
            .setPositiveButton("儲存") { _, _ ->
                val t = et.text.toString().trim()
                if (t.isNotEmpty()) {
                    val l = UserData.getPhrases(this)
                    if (idx == null) l.add(t) else l[idx] = t
                    UserData.setPhrases(this, l)
                }
                phrases()
            }
            .setNegativeButton("取消") { _, _ -> phrases() }
        if (idx != null) b.setNeutralButton("刪除") { _, _ ->
            val l = UserData.getPhrases(this); l.removeAt(idx); UserData.setPhrases(this, l); phrases()
        }
        b.show()
    }

    // ---------------- 聯絡人 ----------------
    private fun importContacts() {
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), RC_PERM)
            return
        }
        toast("匯入中…")
        Thread {
            Engine.load { assets.open(it) }
            val out = ArrayList<UWord>()
            val seen = HashSet<String>()
            val re = Regex("^[\\u4e00-\\u9fff]{2,6}\$")
            contentResolver.query(ContactsContract.Contacts.CONTENT_URI, arrayOf(ContactsContract.Contacts.DISPLAY_NAME), null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val n = c.getString(0)?.trim() ?: continue
                    if (!re.matches(n) || !seen.add(n)) continue
                    val z = Engine.nameToZhuyin(n) ?: continue
                    out.add(UWord(n, z, "contact"))
                }
            }
            UserData.addWords(this, out)
            runOnUiThread { toast("已匯入 ${out.size} 筆聯絡人姓名"); build() }
        }.start()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == RC_PERM) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) importContacts()
            else toast("未授權讀取聯絡人")
        }
    }

    // ---------------- 詞庫位置／備份 ----------------
    private fun moveDict() {
        val toExt = !UserData.isExternal(this)
        AlertDialog.Builder(this).setTitle(if (toExt) "移至外部儲存？" else "移回內部儲存？")
            .setMessage(if (toExt) "詞庫將存放在 App 專用的外部儲存空間。" else "詞庫將存放在 App 私有的內部儲存空間。")
            .setPositiveButton("移動") { _, _ ->
                toast(if (UserData.moveTo(this, toExt)) "已移動" else "移動失敗")
                build()
            }.setNegativeButton("取消", null).show()
    }

    private fun backup() {
        val name = "ioskb_userdict_" + SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date()) + ".db"
        val i = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE, name)
        startActivityForResult(i, RC_BACKUP)
    }

    private fun restore() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
        startActivityForResult(i, RC_RESTORE)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data ?: return
        if (resultCode != RESULT_OK) return
        try {
            if (requestCode == RC_BACKUP) {
                contentResolver.openOutputStream(uri)?.use { it.write(UserData.toDatabaseBytes(this)) }
                toast("已備份")
            } else if (requestCode == RC_RESTORE) {
                val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: byteArrayOf()
                toast(if (UserData.restoreBackup(this, bytes)) "已還原" else "備份檔格式不正確")
                build()
            }
        } catch (e: Exception) {
            toast("失敗：" + e.message)
        }
    }
}
