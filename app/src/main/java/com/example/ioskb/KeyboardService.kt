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
import android.widget.LinearLayout
import android.widget.TextView
import java.util.concurrent.Executors

class KeyboardService : InputMethodService() {

    private val h = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private var root: LinearLayout? = null
    private var shift = false
    private var numMode = false

    // 歷史紀錄相關狀態
    private var sensitive = false      // 密碼欄位 / 無痕模式 → 不記錄
    private var lastText = ""          // 欄位上一次的內容
    private var lastSaved = ""         // 最近一次存進歷史的內容
    private val idle = Runnable { save(currentText(), false) }   // 停留 5 秒

    private val repDel = object : Runnable {
        override fun run() { sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL); h.postDelayed(this, 60) }
    }

    // ================= 生命週期 =================
    override fun onCreateInputView(): View {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(if (dark()) Color.parseColor("#2B2B2D") else Color.parseColor("#D1D3D9"))
            setPadding(dp(3), dp(2), dp(3), dp(8))
        }
        render()
        return root!!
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
        lastSaved = ""
        lastText = if (sensitive) "" else currentText()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        h.removeCallbacks(idle)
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
        repeat: Boolean = false, onTap: () -> Unit
    ): View = TextView(this).apply {
        text = label
        gravity = Gravity.CENTER
        textSize = if (label.length > 1) 15f else 22f
        setTextColor(if (dark()) Color.WHITE else Color.BLACK)
        background = GradientDrawable().apply {
            cornerRadius = dp(6).toFloat()
            setColor(
                if (dark()) Color.parseColor(if (special) "#4A4A4C" else "#6B6B6E")
                else Color.parseColor(if (special) "#ADB3BC" else "#FFFFFF")
            )
        }
        layoutParams = LinearLayout.LayoutParams(0, dp(46), weight).apply { setMargins(dp(3), dp(6), dp(3), 0) }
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

    private fun render() {
        val r = root ?: return
        r.removeAllViews()
        val rows = if (numMode) listOf("1234567890", "-/:;()\$&@\"", ".,?!'")
        else listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")

        r.addView(row(rows[0].map { charKey(it) }))
        r.addView(row(rows[1].map { charKey(it) }, if (numMode) 0 else 16))

        val third = mutableListOf<View>()
        if (!numMode) third += key(if (shift) "⇪" else "⇧", 1.4f, true) { shift = !shift; render() }
        third += rows[2].map { charKey(it) }
        third += key("⌫", 1.4f, true, repeat = true) { sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL) }
        r.addView(row(third))

        r.addView(row(listOf(
            key(if (numMode) "ABC" else "123", 1.3f, true) { numMode = !numMode; render() },
            key("🌐", 1f, true) {
                (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
            },
            key("密碼", 1.3f, true) { commit("密碼") },
            key("space", 3.2f) { commit(" ") },
            key("return", 1.6f, true) { enter() }
        )))
    }
}
