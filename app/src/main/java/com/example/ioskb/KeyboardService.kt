package com.example.ioskb

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.HorizontalScrollView
import java.util.TreeMap
import android.widget.LinearLayout
import android.widget.TextView
import java.util.concurrent.Executors

class KeyboardService : InputMethodService() {

    private val h = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private var root: LinearLayout? = null
    private var shift = false
    private var numMode = false
    private var zhuyinMode = true               // 預設注音，可切換英文
    private var buf = ""                        // 注音組字中的符號
    private val dict = TreeMap<String, String>() // 音節 -> 依字頻排序的漢字
    private var keysBox: LinearLayout? = null
    private var candRow: LinearLayout? = null
    private var bufView: TextView? = null
    private var bar: LinearLayout? = null

    // 歷史紀錄相關狀態
    private var sensitive = false      // 密碼欄位 / 無痕模式 → 不記錄
    private var lastText = ""          // 欄位上一次的內容
    private var lastSaved = ""         // 最近一次存進歷史的內容
    private val idle = Runnable { save(currentText(), false) }   // 停留 5 秒

    private val repDel = object : Runnable {
        override fun run() { sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL); h.postDelayed(this, 60) }
    }

    // ================= 生命週期 =================
    override fun onCreate() {
        super.onCreate()
        runCatching {
            assets.open("zhuyin.txt").bufferedReader().useLines { ls ->
                ls.forEach { l -> val i = l.indexOf(' '); if (i > 0) dict[l.substring(0, i)] = l.substring(i + 1) }
            }
        }
    }

    override fun onCreateInputView(): View {
        val rootView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(if (dark()) Color.parseColor("#2B2B2D") else Color.parseColor("#D1D3D9"))
            setPadding(dp(2), dp(2), dp(2), dp(8))
        }
        bufView = TextView(this).apply {
            textSize = 16f; setPadding(dp(10), 0, dp(10), 0); gravity = Gravity.CENTER_VERTICAL
            setTextColor(Color.parseColor("#0A84FF"))
        }
        candRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(bufView, LinearLayout.LayoutParams(-2, dp(40)))
            addView(HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                addView(candRow)
            }, LinearLayout.LayoutParams(0, dp(40), 1f))
        }
        keysBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        rootView.addView(bar, LinearLayout.LayoutParams(-1, -2))
        rootView.addView(keysBox)
        root = rootView
        render()
        return rootView
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        val cls = info.inputType and InputType.TYPE_MASK_CLASS
        val v = info.inputType and InputType.TYPE_MASK_VARIATION
        sensitive =
            (cls == InputType.TYPE_CLASS_TEXT && (v == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                    v == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                    v == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)) ||
            (cls == InputType.TYPE_CLASS_NUMBER && v == InputType.TYPE_NUMBER_VARIATION_PASSWORD) ||
            (info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0
        h.removeCallbacks(idle)
        buf = ""; refreshCands()
        lastSaved = ""
        lastText = if (sensitive) "" else currentText()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        h.removeCallbacks(idle)
        buf = ""; refreshCands()
        if (!sensitive) save(currentText(), false)   // 離開輸入欄位時，未送出的文字也留底
        super.onFinishInputView(finishingInput)
    }

    override fun onUpdateSelection(
        oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int,
        candidatesStart: Int, candidatesEnd: Int
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        onChanged()
    }

    // ================= 歷史紀錄邏輯 =================
    private fun currentText(): String {
        val ic = currentInputConnection ?: return ""
        val b = ic.getTextBeforeCursor(10000, 0) ?: ""
        val a = ic.getTextAfterCursor(10000, 0) ?: ""
        return "$b$a"
    }

    private fun onChanged() {
        if (sensitive) return
        val t = currentText()
        if (checkSecret(t)) return
        // 整欄被清空（全選刪除、App 送出後清空…）→ 立刻把清空前的內容存起來
        if (t.isEmpty() && lastText.isNotEmpty()) save(lastText, false)
        lastText = t
        h.removeCallbacks(idle)
        if (t.isNotBlank()) h.postDelayed(idle, 5000)
    }

    private fun save(raw: String, sent: Boolean) {
        val text = raw.trim()
        if (text.isEmpty() || (text == lastSaved && !sent)) return
        lastSaved = text
        val ctx = applicationContext
        io.execute {
            // 避免把「只打了密碼、還沒打『密碼』兩字」的內容記進歷史
            if (SecureStore.isSet(ctx) && SecureStore.verify(ctx, raw)) return@execute
            SecureStore.add(ctx, text, sent)
        }
    }

    /** 欄位內容 = 隱私密碼 + 「密碼」 → 清空欄位並開啟歷史訊息 */
    private fun checkSecret(t: String): Boolean {
        if (!t.endsWith("密碼") || !SecureStore.isSet(this)) return false
        if (!SecureStore.verify(this, t.removeSuffix("密碼"))) return false
        lastText = ""; lastSaved = ""
        h.removeCallbacks(idle)
        currentInputConnection?.deleteSurroundingText(10000, 10000)
        startActivity(Intent(this, HistoryActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return true
    }

    // ================= 輸入動作 =================
    private fun commit(s: String) { currentInputConnection?.commitText(s, 1); onChanged() }

    private fun enter() {
        if (buf.isNotEmpty()) { commit(buf); buf = ""; refreshCands(); return }
        val info = currentInputEditorInfo
        val action = info.imeOptions and EditorInfo.IME_MASK_ACTION
        val isAction = (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) == 0 &&
                action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED
        if (isAction) {
            if (!sensitive) { h.removeCallbacks(idle); save(currentText(), true) }
            currentInputConnection?.performEditorAction(action)
        } else {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        }
    }

    // ================= iOS 風格鍵盤 UI =================
    private fun dark() =
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun key(
        label: String, weight: Float = 1f, special: Boolean = false,
        repeat: Boolean = false, size: Float = 0f, onTap: () -> Unit
    ): View = TextView(this).apply {
        text = label
        gravity = Gravity.CENTER
        textSize = if (size > 0) size else if (label.length > 1) 15f else 22f
        setTextColor(if (dark()) Color.WHITE else Color.BLACK)
        background = GradientDrawable().apply {
            cornerRadius = dp(6).toFloat()
            setColor(
                if (dark()) Color.parseColor(if (special) "#4A4A4C" else "#6B6B6E")
                else Color.parseColor(if (special) "#ADB3BC" else "#FFFFFF")
            )
        }
        layoutParams = LinearLayout.LayoutParams(0, dp(42), weight).apply { setMargins(dp(2), dp(5), dp(2), 0) }
        if (repeat) {
            setOnTouchListener { _, e ->
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> { onTap(); h.postDelayed(repDel, 400) }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> h.removeCallbacks(repDel)
                }
                true
            }
        } else setOnClickListener { onTap() }
    }

    private fun row(views: List<View>, pad: Int = 0) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(dp(pad), 0, dp(pad), 0)
        views.forEach { addView(it) }
    }

    private fun charKey(c: Char): View {
        val label = if (shift && !numMode) c.uppercase() else c.toString()
        return key(label) { commit(label); if (shift) { shift = false; render() } }
    }

    // ---------- 注音 ----------
    private val zyRows = listOf(
        "ㄅㄉˇˋㄓˊ˙ㄚㄞㄢㄦ",
        "ㄆㄊㄍㄐㄔㄗㄧㄛㄟㄣ",
        "ㄇㄋㄎㄑㄕㄘㄨㄜㄠㄤ",
        "ㄈㄌㄏㄒㄖㄙㄩㄝㄡㄥ"
    )
    private val tones = "ˊˇˋ˙"

    private fun zyKey(c: Char): View = key(c.toString(), 1f, tones.indexOf(c) >= 0, size = 18f) {
        buf = if (c == '˙') "˙" + buf.removePrefix("˙")
        else if (tones.indexOf(c) >= 0 && buf.any { tones.indexOf(it) >= 0 && it != '˙' }) buf // 已有聲調
        else buf + c
        refreshCands()
    }

    private fun candidates(b: String): List<String> {
        if (b.isEmpty()) return emptyList()
        val out = ArrayList<String>()
        dict[b]?.forEach { out += it.toString() }
        if (b.none { tones.indexOf(it) >= 0 }) {
            for ((k, v) in dict.subMap(b, b + '\uFFFF')) {
                if (k == b) continue
                v.forEach { out += it.toString() }
                if (out.size >= 80) break
            }
        }
        return out.distinct().take(80)
    }

    private fun refreshCands() {
        bufView?.text = buf
        val row = candRow ?: return
        row.removeAllViews()
        candidates(buf).forEach { c ->
            row.addView(TextView(this).apply {
                text = c; textSize = 22f; gravity = Gravity.CENTER
                setTextColor(if (dark()) Color.WHITE else Color.BLACK)
                setPadding(dp(12), 0, dp(12), 0)
                setOnClickListener { commit(c); buf = ""; refreshCands() }
            }, LinearLayout.LayoutParams(-2, dp(40)))
        }
    }

    private fun space() {
        if (zhuyinMode && buf.isNotEmpty()) {          // 空白 = 一聲，選第一個字
            val first = dict[buf]?.firstOrNull()?.toString() ?: candidates(buf).firstOrNull()
            if (first != null) commit(first)
            buf = ""; refreshCands()
        } else commit(" ")
    }

    private fun backspace() {
        if (buf.isNotEmpty()) { buf = buf.dropLast(1); refreshCands() }
        else sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
    }

    private fun render() {
        val box = keysBox ?: return
        box.removeAllViews()
        bar?.visibility = if (zhuyinMode && !numMode) View.VISIBLE else View.GONE
        refreshCands()

        if (numMode) {
            val rows = listOf("1234567890", "-/:;()\$&@\"", ".,?!'", "，。、？！：；「」")
            rows.forEach { box.addView(row(it.map { c -> charKey(c) })) }
            box.addView(row(listOf(
                key(if (zhuyinMode) "注音" else "ABC", 1.4f, true) { numMode = false; render() },
                key("🌐", 1f, true) { pickIme() },
                key("space", 3.4f) { space() },
                key("⌫", 1.3f, true, repeat = true) { backspace() },
                key("return", 1.6f, true) { enter() }
            )))
            return
        }

        if (zhuyinMode) {
            zyRows.forEach { box.addView(row(it.map { c -> zyKey(c) })) }
        } else {
            val rows = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
            box.addView(row(rows[0].map { charKey(it) }))
            box.addView(row(rows[1].map { charKey(it) }, 16))
            box.addView(row(
                listOf(key(if (shift) "⇪" else "⇧", 1.4f, true) { shift = !shift; render() }) +
                rows[2].map { charKey(it) } +
                listOf(key("⌫", 1.4f, true, repeat = true) { backspace() })
            ))
        }
        box.addView(row(listOf(
            key("123", 1.2f, true) { numMode = true; render() },
            key("🌐", 1f, true) { pickIme() },
            key(if (zhuyinMode) "注音" else "EN", 1.2f, true) { zhuyinMode = !zhuyinMode; buf = ""; render() },
            key(if (zhuyinMode) "空白(一聲)" else "space", 3f) { space() },
            *(if (zhuyinMode) arrayOf(key("⌫", 1.2f, true, repeat = true) { backspace() }) else emptyArray<View>()),
            key("return", 1.5f, true) { enter() }
        )))
    }

    private fun pickIme() =
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
}
