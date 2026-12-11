package com.example.ioskb

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

class KeyboardService : InputMethodService() {

    companion object {
        @Volatile var pending: String? = null   // 語音輸入結果
    }

    private val h = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()

    // ---- 介面 ----
    private var root: LinearLayout? = null
    private var keysBox: LinearLayout? = null
    private var candRow: LinearLayout? = null
    private var bufView: TextView? = null
    private var aboveView: TextView? = null
    private var previewPop: PopupWindow? = null
    private var fanPop: PopupWindow? = null
    private var candidatePop: PopupWindow? = null
    private var keyH = 0

    // ---- 狀態 ----
    private var shift = false
    private var numMode = false
    private var zhuyinMode = true
    private val done = ArrayList<String>()   // 已完成的音節
    private var cur = ""                     // 正在輸入的音節
    private var cands: List<Cand> = emptyList()
    private var assocList: List<String> = emptyList()
    private var phraseMode = false
    private var abbrMode = false
    private var inlineShown = ""             // 直接顯示在輸入欄的組字內容

    // ---- 歷史紀錄 ----
    private var sensitive = false
    private var lastText = ""
    private var lastSaved = ""
    private val idle = Runnable { save(currentText(), false) }

    // ---- 注音排列 ----
    private val dachen = mapOf(
        '1' to 'ㄅ', '2' to 'ㄉ', '3' to 'ˇ', '4' to 'ˋ', '5' to 'ㄓ', '6' to 'ˊ', '7' to '˙', '8' to 'ㄚ', '9' to 'ㄞ', '0' to 'ㄢ', '-' to 'ㄦ',
        'q' to 'ㄆ', 'w' to 'ㄊ', 'e' to 'ㄍ', 'r' to 'ㄐ', 't' to 'ㄔ', 'y' to 'ㄗ', 'u' to 'ㄧ', 'i' to 'ㄛ', 'o' to 'ㄟ', 'p' to 'ㄣ',
        'a' to 'ㄇ', 's' to 'ㄋ', 'd' to 'ㄎ', 'f' to 'ㄑ', 'g' to 'ㄕ', 'h' to 'ㄘ', 'j' to 'ㄨ', 'k' to 'ㄜ', 'l' to 'ㄠ', ';' to 'ㄤ',
        'z' to 'ㄈ', 'x' to 'ㄌ', 'c' to 'ㄏ', 'v' to 'ㄒ', 'b' to 'ㄖ', 'n' to 'ㄙ', 'm' to 'ㄩ', ',' to 'ㄝ', '.' to 'ㄡ', '/' to 'ㄥ'
    )
    private val pcRows = listOf("1234567890-", "qwertyuiop", "asdfghjkl;", "zxcvbnm,./")
    private val dachenRows: List<String> by lazy { pcRows.map { r -> r.map { dachen[it] ?: ' ' }.joinToString("") } }
    private val seqRows = listOf("ㄅㄆㄇㄈㄉㄊㄋㄌㄍㄎㄏ", "ㄐㄑㄒㄓㄔㄕㄖㄗㄘㄙ", "ㄧㄨㄩㄚㄛㄜㄝㄞㄟㄠ", "ㄡㄢㄣㄤㄥㄦˊˇˋ˙")
    private fun zyLayout(): List<String> = if (Prefs.str(this, K.ZY_SOFT, "dachen") == "seq") seqRows else dachenRows

    // ================= 生命週期 =================
    override fun onCreate() {
        super.onCreate()
        Thread {
            Engine.load { assets.open(it) }
            UserData.ensure(this)
            h.post { refreshBar() }
        }.start()
    }

    override fun onCreateInputView(): View {
        val rootView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(2), dp(2), dp(2), dp(8))
        }
        aboveView = TextView(this).apply {
            textSize = 15f; setPadding(dp(12), 0, dp(12), 0); gravity = Gravity.CENTER_VERTICAL
            setTextColor(Color.parseColor("#0A84FF")); visibility = View.GONE
        }
        bufView = TextView(this).apply {
            textSize = 16f; setPadding(dp(10), 0, dp(6), 0); gravity = Gravity.CENTER_VERTICAL
            setTextColor(Color.parseColor("#0A84FF")); visibility = View.GONE
        }
        candRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val scroller = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(candRow)
        }
        val barRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(bufView, LinearLayout.LayoutParams(-2, dp(40)))
            addView(scroller, LinearLayout.LayoutParams(0, dp(40), 1f))
        }
        keysBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        rootView.addView(aboveView, LinearLayout.LayoutParams(-1, dp(24)))
        rootView.addView(barRow, LinearLayout.LayoutParams(-1, -2))
        rootView.addView(keysBox)
        root = rootView
        render()
        return rootView
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        render()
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
        done.clear(); cur = ""; cands = emptyList(); inlineShown = ""
        assocList = emptyList(); phraseMode = false
        lastSaved = ""
        lastText = if (sensitive) "" else currentText()
        render()
        if (!zhuyinMode && !numMode) autoShift()
        pending?.let { t -> pending = null; h.postDelayed({ commit(t) }, 250) }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        h.removeCallbacks(idle)
        dismissPopups()
        if (inlineShown.isNotEmpty()) { currentInputConnection?.finishComposingText(); inlineShown = "" }
        done.clear(); cur = ""; cands = emptyList()
        if (!sensitive) save(currentText(), false)
        super.onFinishInputView(finishingInput)
    }

    override fun onUpdateSelection(
        oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int,
        candidatesStart: Int, candidatesEnd: Int
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        onChanged()
    }

    // ================= 實體鍵盤 =================
    private fun hwChar(code: Int): Char? = when (code) {
        in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> '0' + (code - KeyEvent.KEYCODE_0)
        in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z -> 'a' + (code - KeyEvent.KEYCODE_A)
        KeyEvent.KEYCODE_MINUS -> '-'
        KeyEvent.KEYCODE_SEMICOLON -> ';'
        KeyEvent.KEYCODE_COMMA -> ','
        KeyEvent.KEYCODE_PERIOD -> '.'
        KeyEvent.KEYCODE_SLASH -> '/'
        else -> null
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val mode = Prefs.str(this, K.ZY_HARD, "abbr")
        if (mode != "off" && zhuyinMode && !numMode && !event.isCtrlPressed && !event.isAltPressed && !event.isMetaPressed) {
            val ch = hwChar(keyCode)?.let { dachen[it] }
            if (ch != null) { zyType(ch, mode == "abbr"); return true }
            if (composing()) {
                when (keyCode) {
                    KeyEvent.KEYCODE_SPACE -> { space(); return true }
                    KeyEvent.KEYCODE_DEL -> { backspace(); return true }
                    KeyEvent.KEYCODE_ENTER -> { enter(); return true }
                    KeyEvent.KEYCODE_ESCAPE -> { clearComp(); update(); return true }
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    // ================= 歷史紀錄 =================
    private fun currentText(): String {
        val ic = currentInputConnection ?: return ""
        var b = (ic.getTextBeforeCursor(10000, 0) ?: "").toString()
        val a = (ic.getTextAfterCursor(10000, 0) ?: "").toString()
        if (inlineShown.isNotEmpty() && b.endsWith(inlineShown)) b = b.removeSuffix(inlineShown)
        return "$b$a"
    }

    private fun onChanged() {
        if (sensitive) return
        val t = currentText()
        if (checkSecret(t)) return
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
            if (SecureStore.isSet(ctx) && SecureStore.verify(ctx, raw)) return@execute
            SecureStore.add(ctx, text, sent)
        }
    }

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
    private fun commit(s: String) {
        currentInputConnection?.commitText(s, 1)
        if (assocList.isNotEmpty()) { assocList = emptyList(); refreshBar() }
        onChanged()
        if (!zhuyinMode && !numMode) autoShift()
    }

    private fun capCondition(): Boolean {
        val b = (currentInputConnection?.getTextBeforeCursor(3, 0) ?: "").toString()
        return b.isEmpty() || b.endsWith("\n") || Regex("[.!?]\\s+\$").containsMatchIn(b)
    }

    private fun autoShift() {
        val want = Prefs.bool(this, K.AUTOCAP, true) && capCondition()
        if (want != shift) { shift = want; render() }
    }

    private fun enter() {
        if (composing()) {
            val t = compText()
            inlineShown = ""
            commit(t)
            clearComp(); update()
            return
        }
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

    private fun space() {
        if (zhuyinMode && cur.isNotEmpty()) {              // 空白 = 一聲
            if (cur == "˙") return
            done.add(cur); cur = ""; update(); return
        }
        if (zhuyinMode && done.isNotEmpty()) {             // 再按一次空白 = 選第一個候選
            cands.firstOrNull()?.let { pickCand(it) }
            return
        }
        commit(" ")
    }

    private fun backspace() {
        if (cur.isNotEmpty()) { cur = cur.dropLast(1); update(); return }
        if (done.isNotEmpty()) {
            var s = done.removeAt(done.size - 1)
            if (s.isNotEmpty() && "ˊˇˋ".indexOf(s.last()) >= 0) s = s.dropLast(1)
            if (s.startsWith("˙")) s = s.substring(1)
            cur = s; update(); return
        }
        if (assocList.isNotEmpty()) { assocList = emptyList(); refreshBar() }
        sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
    }

    private fun clearAll() {
        if (composing()) { clearComp(); update(); return }
        if (!sensitive) save(currentText(), false)
        currentInputConnection?.deleteSurroundingText(10000, 10000)
    }

    private fun switchLang() {
        zhuyinMode = !zhuyinMode
        numMode = false
        clearComp(); phraseMode = false; assocList = emptyList()
        render()
        if (!zhuyinMode) autoShift()
    }

    // ================= 注音組字 =================
    private fun composing() = done.isNotEmpty() || cur.isNotEmpty()
    private fun compText(): String = (if (cur.isEmpty()) done else done + cur).joinToString(" ")

    private fun clearComp() {
        done.clear(); cur = ""; cands = emptyList(); abbrMode = false
        syncInline()
    }

    private fun zyType(c: Char, abbr: Boolean = true) {
        phraseMode = false; assocList = emptyList()
        abbrMode = abbr
        when (c) {
            'ˊ', 'ˇ', 'ˋ' -> {
                if (cur.isEmpty() || cur == "˙") return
                cur += c; done.add(cur); cur = ""
            }
            '˙' -> {
                if (cur.isEmpty()) cur = "˙"
                else if (!cur.startsWith("˙")) { done.add("˙" + cur); cur = "" }
            }
            else -> { if (cur.length >= 4) return; cur += c }
        }
        update()
    }

    private fun update() {
        cands = if (composing()) calcCands() else emptyList()
        if (composing()) { assocList = emptyList(); phraseMode = false }
        syncInline()
        refreshBar()
    }

    private fun slideZyTarget(c: Char, dx: Float, dy: Float): Char? {
        if (maxOf(abs(dx), abs(dy)) < dp(14)) return null
        val rows = zyLayout()
        val rowIndex = rows.indexOfFirst { it.contains(c) }
        if (rowIndex < 0) return null
        val colIndex = rows[rowIndex].indexOf(c)
        if (abs(dx) >= abs(dy)) {
            val nextCol = colIndex + if (dx > 0) 1 else -1
            return rows[rowIndex].getOrNull(nextCol)
        }
        val nextRow = rowIndex + if (dy > 0) 1 else -1
        if (nextRow !in rows.indices) return null
        val fraction = (colIndex + 0.5f) / rows[rowIndex].length
        val nextCol = (fraction * rows[nextRow].length).toInt().coerceIn(0, rows[nextRow].lastIndex)
        return rows[nextRow].getOrNull(nextCol)
    }

    private fun neighbors(c: Char): List<Char> {
        val rows = zyLayout()
        val out = ArrayList<Char>()
        for (r in rows.indices) {
            val i = rows[r].indexOf(c)
            if (i < 0) continue
            if (i > 0) out.add(rows[r][i - 1])
            if (i < rows[r].length - 1) out.add(rows[r][i + 1])
            if (r > 0 && i < rows[r - 1].length) out.add(rows[r - 1][i])
            if (r < rows.size - 1 && i < rows[r + 1].length) out.add(rows[r + 1][i])
        }
        return out.filter { Engine.TONES.indexOf(it) < 0 }
    }

    private fun calcCands(): List<Cand> {
        val uw = UserData.getWords(this)
        val wn = Prefs.int(this, K.WORD_N, 4)
        var list = Engine.candidates(done, cur, wn, uw)
        if (list.isEmpty() && abbrMode && done.isEmpty() && cur.length >= 2) list = Engine.abbr(cur)
        if (list.isEmpty() && cur.isNotEmpty() && Prefs.bool(this, K.FUZZY, false)) {   // 智慧鄰近修正
            val out = LinkedHashMap<String, Cand>()
            for (i in cur.indices) {
                for (nb in neighbors(cur[i])) {
                    val v = cur.substring(0, i) + nb + cur.substring(i + 1)
                    for (c in Engine.candidates(done, v, wn, uw)) if (!out.containsKey(c.text)) out[c.text] = c
                }
                if (out.size > 40) break
            }
            list = out.values.toList()
        }
        return list
    }

    private fun syncInline() {
        val ic = currentInputConnection ?: return
        val want = if (Prefs.str(this, K.ZY_POS, "above") == "inline") compText() else ""
        if (want == inlineShown) return
        if (want.isEmpty()) { ic.setComposingText("", 1); ic.finishComposingText() } else ic.setComposingText(want, 1)
        inlineShown = want
    }

    private fun pickCand(cd: Cand) {
        candidatePop?.dismiss(); candidatePop = null
        val seq = ArrayList(done)
        if (cur.isNotEmpty()) seq.add(cur)
        inlineShown = ""
        commit(cd.text)
        val rest: List<String> = if (cd.used >= seq.size) emptyList() else seq.subList(cd.used, seq.size).toList()
        val hadCur = cur.isNotEmpty()
        done.clear()
        if (rest.isEmpty()) cur = ""
        else if (hadCur) { done.addAll(rest.dropLast(1)); cur = rest.last() }
        else { done.addAll(rest); cur = "" }
        if (rest.isEmpty()) assocList = if (Prefs.bool(this, K.ASSOC, true)) Engine.assoc(cd.text.last()) else emptyList()
        update()
    }

    // ================= 候選列／工具列 =================
    private fun barItem(text: String, maxW: Int = 0, onClick: () -> Unit): View = TextView(this).apply {
        this.text = text
        textSize = if (text.length > 6) 16f else 21f
        gravity = Gravity.CENTER
        setTextColor(textColor())
        setPadding(dp(12), 0, dp(12), 0)
        if (maxW > 0) { maxWidth = dp(maxW); setSingleLine(true); ellipsize = TextUtils.TruncateAt.END }
        layoutParams = LinearLayout.LayoutParams(-2, dp(40))
        setOnClickListener { onClick() }
    }

    private fun refreshBar() {
        val row = candRow ?: return
        row.removeAllViews()
        val comp = composing()
        val pos = Prefs.str(this, K.ZY_POS, "above")
        val txt = compText()
        aboveView?.visibility = if (comp && pos == "above") View.VISIBLE else View.GONE
        aboveView?.text = txt
        bufView?.visibility = if (comp && pos == "left") View.VISIBLE else View.GONE
        bufView?.text = txt
        when {
            comp -> {
                if (cands.size > 5) row.addView(barItem("▾", 32) { showCandidatePopup(row) })
                cands.forEach { c -> row.addView(barItem(c.text) { pickCand(c) }) }
            }
            phraseMode -> {
                row.addView(barItem("✕") { phraseMode = false; refreshBar() })
                val ps = UserData.getPhrases(this)
                if (ps.isEmpty()) row.addView(barItem("尚無常用短語，請到設定新增") { })
                ps.forEach { p -> row.addView(barItem(p, 180) { commit(p); phraseMode = false; refreshBar() }) }
            }
            assocList.isNotEmpty() -> assocList.forEach { s ->
                row.addView(barItem(s) { commit(s); assocList = Engine.assoc(s.last()); refreshBar() })
            }
            else -> Prefs.str(this, K.TOOLBAR, "voice,phrase,ime,settings").split(',').forEach { id ->
                when (id) {
                    "voice" -> row.addView(barItem("🎤") { startVoice() })
                    "phrase" -> row.addView(barItem("💬") { phraseMode = true; refreshBar() })
                    "paste" -> row.addView(barItem("📋") { paste() })
                    "ime" -> row.addView(barItem("🌐") { pickIme() })
                    "settings" -> row.addView(barItem("⚙") { openSettings() })
                }
            }
        }
    }

    private fun showCandidatePopup(anchor: View) {
        if (cands.isEmpty()) return
        candidatePop?.dismiss()
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6), dp(6), dp(6), dp(6))
            setBackgroundColor(bgColor())
        }
        cands.chunked(4).forEach { group ->
            val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            group.forEach { cand ->
                val item = TextView(this).apply {
                    text = cand.text
                    textSize = 18f
                    gravity = Gravity.CENTER
                    setTextColor(textColor())
                    background = GradientDrawable().apply {
                        cornerRadius = dp(7).toFloat()
                        setColor(keyColor(false))
                    }
                    layoutParams = LinearLayout.LayoutParams(0, dp(46), 1f).apply {
                        setMargins(dp(3), dp(2), dp(3), dp(2))
                    }
                    setOnClickListener { pickCand(cand) }
                }
                line.addView(item)
            }
            list.addView(line)
        }
        val scroll = ScrollView(this).apply { addView(list) }
        val width = minOf(resources.displayMetrics.widthPixels - dp(16), dp(480))
        val height = minOf(dp(240), dp(56 + ((cands.size + 3) / 4) * 50))
        val popup = PopupWindow(scroll, width, height, true).apply {
            setBackgroundDrawable(GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(bgColor())
            })
            isOutsideTouchable = true
            elevation = dp(8).toFloat()
            setOnDismissListener { if (candidatePop === this) candidatePop = null }
        }
        val location = IntArray(2)
        anchor.getLocationOnScreen(location)
        try {
            popup.showAtLocation(anchor, Gravity.NO_GRAVITY, dp(8), location[1] + anchor.height)
            candidatePop = popup
        } catch (_: Exception) { }
    }

    private fun startVoice() =
        startActivity(Intent(this, VoiceActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    private fun openSettings() =
        startActivity(Intent(this, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    private fun pickIme() =
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()

    private fun paste() {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val t = cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()
        if (!t.isNullOrEmpty()) commit(t)
    }

    // ================= 外觀 =================
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun black() = Prefs.bool(this, K.BLACK, false)
    private fun darkUi() = black() ||
            (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    private fun textColor() = if (darkUi()) Color.WHITE else Color.BLACK
    private fun bgColor() = Color.parseColor(if (black()) "#0B0B0C" else if (darkUi()) "#2B2B2D" else "#D1D3D9")
    private fun keyColor(special: Boolean) = Color.parseColor(
        if (black()) (if (special) "#2C2C2E" else "#1C1C1E")
        else if (darkUi()) (if (special) "#4A4A4C" else "#6B6B6E")
        else (if (special) "#ADB3BC" else "#FFFFFF")
    )
    private fun animOn() = Prefs.bool(this, K.ALL_ANIM, true)
    private fun swipeOn(id: String) = Prefs.str(this, K.SWIPE, "space,delete,up,zhuyin").split(',').contains(id)

    // ---- 按鍵回饋 ----
    private fun feedback() {
        if (Prefs.bool(this, K.SND_ON, false)) {
            val fx = when (Prefs.str(this, K.SND_TYPE, "std")) {
                "click" -> AudioManager.FX_KEYPRESS_RETURN
                "soft" -> AudioManager.FX_KEYPRESS_SPACEBAR
                else -> AudioManager.FX_KEYPRESS_STANDARD
            }
            (getSystemService(Context.AUDIO_SERVICE) as AudioManager).playSoundEffect(fx)
        }
        val vib = Prefs.str(this, K.VIB, "off")
        if (vib != "off") {
            val ms = if (vib == "weak") 12L else 35L
            getSystemService(Vibrator::class.java)?.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }

    private fun showPreview(v: View, label: String) {
        hidePreview()
        if (!Prefs.bool(this, K.PREVIEW, true)) return
        val tv = TextView(this).apply {
            text = label; textSize = 28f; gravity = Gravity.CENTER
            setTextColor(if (darkUi()) Color.WHITE else Color.BLACK)
            background = GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(keyColor(false)); setStroke(dp(1), Color.GRAY) }
        }
        val w = maxOf(dp(52), v.width + dp(10))
        val ph = dp(64)
        val loc = IntArray(2)
        v.getLocationOnScreen(loc)
        val pop = PopupWindow(tv, w, ph, false)
        pop.isTouchable = false
        try {
            pop.showAtLocation(v, Gravity.NO_GRAVITY, loc[0] + v.width / 2 - w / 2, loc[1] - ph - dp(4))
            previewPop = pop
        } catch (e: Exception) { }
    }

    private fun hidePreview() { previewPop?.dismiss(); previewPop = null }
    private fun dismissPopups() {
        hidePreview(); fanPop?.dismiss(); fanPop = null
        candidatePop?.dismiss(); candidatePop = null
    }

    // ---- 單一按鍵 ----
    private fun key(
        label: String, weight: Float = 1f, special: Boolean = false, size: Float = 0f,
        repeat: Boolean = false, preview: Boolean = false,
        longPress: ((View) -> Unit)? = null, swipe: ((Float, Float) -> Boolean)? = null,
        onTap: () -> Unit
    ): View {
        val tv = TextView(this)
        tv.text = label
        tv.gravity = Gravity.CENTER
        tv.textSize = if (size > 0) size else if (label.length > 1) 15f else 22f
        tv.setTextColor(textColor())
        tv.background = GradientDrawable().apply { cornerRadius = dp(6).toFloat(); setColor(keyColor(special)) }
        tv.layoutParams = LinearLayout.LayoutParams(0, keyH, weight).apply { setMargins(dp(2), dp(5), dp(2), 0) }
        var x0 = 0f
        var y0 = 0f
        var fired = false
        val lp = Runnable { fired = true; longPress?.invoke(tv) }
        val rep = object : Runnable {
            override fun run() { fired = true; onTap(); h.postDelayed(this, 60) }
        }
        fun press(down: Boolean) {
            if (!animOn()) return
            val s = if (down) 0.93f else 1f
            tv.animate().scaleX(s).scaleY(s).setDuration(60).start()
        }
        tv.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    fanPop?.dismiss(); fanPop = null
                    x0 = e.rawX; y0 = e.rawY; fired = false
                    feedback(); press(true)
                    if (preview) showPreview(v, label)
                    if (repeat) h.postDelayed(rep, 400)
                    else if (longPress != null) h.postDelayed(lp, 350)
                }
                MotionEvent.ACTION_UP -> {
                    h.removeCallbacks(rep); h.removeCallbacks(lp)
                    press(false); hidePreview()
                    if (!fired) {
                        val handled = swipe?.invoke(e.rawX - x0, e.rawY - y0) ?: false
                        if (!handled) onTap()
                    }
                }
                MotionEvent.ACTION_CANCEL -> {
                    h.removeCallbacks(rep); h.removeCallbacks(lp)
                    press(false); hidePreview()
                }
            }
            true
        }
        return tv
    }

    private fun row(views: List<View>, pad: Int = 0) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(dp(pad), 0, dp(pad), 0)
        views.forEach { addView(it) }
    }

    private fun charKey(c: Char, up: Char? = null): View {
        val label = if (shift && !numMode) c.uppercase() else c.toString()
        val sw: ((Float, Float) -> Boolean)? = if (up != null) { _, dy ->
            if (swipeOn("up") && dy < -dp(30)) { commit(up.toString()); true } else false
        } else null
        return key(label, preview = true, swipe = sw) { commit(label) }
    }

    private fun zyKey(c: Char): View = key(
        c.toString(), 1f, Engine.TONES.indexOf(c) >= 0, size = 18f, preview = true,
        swipe = { dx, dy ->
            if (!swipeOn("zhuyin")) false
            else slideZyTarget(c, dx, dy)?.let { zyType(it); true } ?: false
        }
    ) { zyType(c) }

    private fun pcKey(k: Char): View {
        val sym = dachen[k] ?: k
        return key("$k\n$sym", size = 13f) { zyType(sym) }
    }

    // ================= 版面 =================
    private fun render() {
        val box = keysBox ?: return
        root?.setBackgroundColor(bgColor())
        box.removeAllViews()
        val land = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        keyH = dp(if (land) 34 else 42)
        val pc = Prefs.str(this, if (land) K.STYLE_LAND else K.STYLE_PORT, if (land) "pc" else "full") == "pc"
        refreshBar()

        if (numMode) {
            listOf("1234567890", "-/:;()\$&@\"", ".,?!'", "，。、？！：；「」").forEach { r ->
                box.addView(row(r.map { charKey(it) }))
            }
        } else if (zhuyinMode) {
            if (pc) pcRows.forEach { r -> box.addView(row(r.map { pcKey(it) })) }
            else zyLayout().forEach { r -> box.addView(row(r.map { zyKey(it) })) }
        } else {
            if (Prefs.bool(this, K.NUM_ROW, false) || pc) {
                val digits = "1234567890"
                val syms = "!@#\$%^&*()"
                box.addView(row((if (shift) syms else digits).map { charKey(it) }))
            }
            val rows = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
            box.addView(row(rows[0].mapIndexed { i, c -> charKey(c, "1234567890"[i]) }))
            box.addView(row(rows[1].map { charKey(it) }, 16))
            box.addView(row(
                listOf(key(if (shift) "⇪" else "⇧", 1.4f, true) { shift = !shift; render() }) +
                rows[2].map { charKey(it) } +
                listOf(key("⌫", 1.4f, true, repeat = true, swipe = delSwipe()) { backspace() })
            ))
        }

        val bottom = ArrayList<View>()
        bottom.add(key(if (numMode) (if (zhuyinMode) "注音" else "ABC") else "123", 1.2f, true) {
            clearComp(); numMode = !numMode; render()
        })
        bottom.add(key("🌐", 1f, true, longPress = { showFan(it) }) { pickIme() })
        bottom.add(key(if (zhuyinMode) "注音" else "EN", 1.2f, true) { switchLang() })
        bottom.add(key(if (zhuyinMode) "空白(一聲)" else "space", 3f, swipe = { dx, dy ->
            if (swipeOn("space") && abs(dx) > dp(60) && abs(dy) < dp(50)) { switchLang(); true } else false
        }) { space() })
        if (numMode || zhuyinMode) bottom.add(key("⌫", 1.2f, true, repeat = true, swipe = delSwipe()) { backspace() })
        bottom.add(key("return", 1.5f, true) { enter() })
        box.addView(row(bottom))
    }

    private fun delSwipe(): (Float, Float) -> Boolean = { dx, dy ->
        if (swipeOn("delete") && dx < -dp(60) && abs(dy) < dp(50)) { clearAll(); true } else false
    }

    // ================= 鍵盤選擇扇子 =================
    private fun fanLabel(id: String) = when (id) {
        "zhuyin" -> "注音"; "english" -> "EN"; "symbol" -> "123"
        "voice" -> "🎤"; "phrase" -> "💬"; else -> "🌐"
    }

    private fun fanAction(id: String) {
        when (id) {
            "zhuyin" -> { zhuyinMode = true; numMode = false; clearComp(); render() }
            "english" -> { zhuyinMode = false; numMode = false; clearComp(); render(); autoShift() }
            "symbol" -> { clearComp(); numMode = true; render() }
            "voice" -> startVoice()
            "phrase" -> { phraseMode = true; refreshBar() }
            else -> pickIme()
        }
    }

    private fun showFan(anchor: View) {
        fanPop?.dismiss()
        val ids = Prefs.str(this, K.FAN_ITEMS, "zhuyin,english,symbol,voice,phrase,ime").split(',').filter { it.isNotEmpty() }
        if (ids.isEmpty()) return
        val pw = dp(300)
        val ph = dp(150)
        val s = dp(52)
        val r = dp(105)
        val cx = pw / 2
        val cy = ph - dp(28)
        val animate = Prefs.bool(this, K.FAN_ANIM, true) && animOn()
        val fl = FrameLayout(this)
        val n = ids.size
        ids.forEachIndexed { i, id ->
            val a = if (n == 1) Math.PI / 2 else Math.PI * (0.88 - 0.76 * i / (n - 1))
            val lp = FrameLayout.LayoutParams(s, s)
            lp.leftMargin = (cx + r * cos(a) - s / 2).toInt()
            lp.topMargin = (cy - r * sin(a) - s / 2).toInt()
            val tv = TextView(this).apply {
                text = fanLabel(id); gravity = Gravity.CENTER; textSize = 15f; setTextColor(Color.WHITE)
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.parseColor("#EE3A3A3C")) }
                setOnClickListener { fanPop?.dismiss(); fanPop = null; fanAction(id) }
            }
            fl.addView(tv, lp)
            if (animate) {
                tv.alpha = 0f
                tv.translationX = (cx - s / 2 - lp.leftMargin).toFloat()
                tv.translationY = (cy - s / 2 - lp.topMargin).toFloat()
                tv.animate().alpha(1f).translationX(0f).translationY(0f).setDuration(180).setStartDelay(i * 25L).start()
            }
        }
        val pop = PopupWindow(fl, pw, ph, false)
        pop.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        val loc = IntArray(2)
        anchor.getLocationOnScreen(loc)
        val x = (loc[0] + anchor.width / 2 - pw / 2).coerceIn(0, maxOf(0, resources.displayMetrics.widthPixels - pw))
        try {
            pop.showAtLocation(anchor, Gravity.NO_GRAVITY, x, loc[1] - ph + dp(10))
            fanPop = pop
            h.postDelayed({ if (fanPop === pop) { pop.dismiss(); fanPop = null } }, 5000)
        } catch (e: Exception) { }
    }
}
