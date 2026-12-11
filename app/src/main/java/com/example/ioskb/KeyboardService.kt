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
    private var zhuyinMode = false
    private var zhuyin = ""
    private var candidates = emptyList<String>()

    // 常用離線注音候選字。沒有網路時仍可輸入中文；未收錄音節會保留注音文字。
    private val zhuyinDict = mapOf(
        "ㄅㄚ" to "八把吧爸拔巴芭靶罷", "ㄆㄚ" to "爬怕帕耙", "ㄇㄚ" to "嗎馬媽麻嘛碼罵", "ㄈㄚ" to "發法髮乏伐",
        "ㄉㄚ" to "大打答達搭瘩", "ㄊㄚ" to "他她它塔踏塌", "ㄋㄚ" to "那哪納拿吶", "ㄌㄚ" to "拉啦辣蠟臘",
        "ㄍㄜ" to "個各歌哥格隔革葛", "ㄎㄜ" to "可科課客刻渴克", "ㄏㄜ" to "和何喝河合賀荷",
        "ㄐㄧ" to "機基幾雞積激及級急吉集記計季寄技既", "ㄑㄧ" to "七期其起氣器奇旗齊棋棄妻", "ㄒㄧ" to "西希息吸洗喜戲細系係習席膝",
        "ㄓ" to "之只知支織枝直值紙指止志治至制質", "ㄔ" to "吃池持遲尺齒赤翅", "ㄕ" to "是時十事市使始史式師詩失室實食世視試適",
        "ㄖ" to "日人認任忍仁仍如若入肉", "ㄗ" to "字子自資滋紫", "ㄘ" to "次詞此差", "ㄙ" to "四思斯司私死絲似",
        "ㄧ" to "一以已意衣醫依宜移義議疑易益亦億", "ㄨ" to "五無我午武務物屋吳舞", "ㄩ" to "與於魚雨語玉育遇預餘",
        "ㄧㄚ" to "呀壓亞牙雅涯", "ㄧㄝ" to "也業夜野葉頁液", "ㄧㄠ" to "要腰邀咬藥耀", "ㄧㄡ" to "有又友由油遊優右郵",
        "ㄨㄚ" to "哇挖瓦娃", "ㄨㄛ" to "我握窩臥沃", "ㄨㄞ" to "外歪", "ㄨㄟ" to "為位未味唯維微危威委尾偉",
        "ㄨㄢ" to "完玩萬晚碗彎灣丸", "ㄨㄣ" to "文問聞溫穩紋", "ㄨㄤ" to "王往網望忘旺", "ㄨㄥ" to "中種重終眾鐘忠",
        "ㄢ" to "安按案暗岸俺", "ㄣ" to "恩嗯", "ㄤ" to "昂盎", "ㄥ" to "冷能等登燈仍成生聲",
        "ㄦ" to "兒而爾耳二餌", "ㄚ" to "啊阿哪呀", "ㄛ" to "喔哦", "ㄜ" to "鵝額俄惡餓",
        "ㄞ" to "愛矮礙哀", "ㄟ" to "欸", "ㄠ" to "好號毫浩耗豪", "ㄡ" to "偶藕歐嘔",
        "ㄋㄧ" to "你妳尼泥逆擬", "ㄏㄠ" to "好號毫浩豪", "ㄕㄨㄟ" to "水誰睡說", "ㄔㄨ" to "出處初除楚廚",
        "ㄓㄨㄥ" to "中終鐘忠種重眾", "ㄨㄣˊ" to "文聞雲蚊", "ㄊㄞˊ" to "台臺抬苔", "ㄊㄞ" to "太台態泰胎",
        "ㄊㄞㄨㄢ" to "台灣臺灣", "ㄓㄨㄥㄨㄣ" to "中文", "ㄉㄧㄢㄋㄠ" to "電腦", "ㄕㄡㄐㄧ" to "手機",
        "ㄋㄧㄏㄠ" to "你好", "ㄗㄞㄐㄧㄢ" to "再見", "ㄒㄧㄝㄒㄧㄝ" to "謝謝", "ㄨㄛㄞㄋㄧ" to "我愛你"
    )

    // 歷史紀錄相關狀態
    private var sensitive = false
    private var lastText = ""
    private var lastSaved = ""
    private val idle = Runnable { save(currentText(), false) }

    private val repDel = object : Runnable {
        override fun run() { deleteOne(); h.postDelayed(this, 60) }
    }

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
        zhuyin = ""
        candidates = emptyList()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        h.removeCallbacks(idle)
        if (!sensitive) save(currentText(), false)
        super.onFinishInputView(finishingInput)
    }

    override fun onUpdateSelection(oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int,
                                   candidatesStart: Int, candidatesEnd: Int) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        onChanged()
    }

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
        lastText = ""; lastSaved = ""; h.removeCallbacks(idle)
        currentInputConnection?.deleteSurroundingText(10000, 10000)
        startActivity(Intent(this, HistoryActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return true
    }

    private fun commit(s: String) { currentInputConnection?.commitText(s, 1); onChanged() }

    private fun enter() {
        if (zhuyin.isNotEmpty()) chooseCandidate(0)
        val info = currentInputEditorInfo
        val action = info.imeOptions and EditorInfo.IME_MASK_ACTION
        val isAction = (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) == 0 &&
                action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED
        if (isAction) {
            if (!sensitive) { h.removeCallbacks(idle); save(currentText(), true) }
            currentInputConnection?.performEditorAction(action)
        } else sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
    }

    private fun appendZhuyin(s: String) {
        zhuyin += s
        candidates = findCandidates(zhuyin)
        render()
    }

    private fun findCandidates(s: String): List<String> {
        val exact = zhuyinDict[s]
        if (exact != null) return exact.map { it.toString() }.distinct().take(18)
        // 大多數離線候選不區分聲調；輸入 ˊˇˋ˙ 後回退到無聲調音節。
        val base = s.filterNot { it == 'ˊ' || it == 'ˇ' || it == 'ˋ' || it == '˙' }
        val baseExact = zhuyinDict[base]
        if (baseExact != null) return baseExact.map { it.toString() }.distinct().take(18)
        return zhuyinDict.entries.filter { it.key.startsWith(base) }.flatMap { it.value.map { ch -> ch.toString() } }.distinct().take(12)
    }

    private fun chooseCandidate(index: Int) {
        val c = candidates.getOrNull(index)
        if (c != null) commit(c) else if (zhuyin.isNotEmpty()) commit(zhuyin)
        zhuyin = ""
        candidates = emptyList()
        render()
    }

    private fun deleteOne() {
        if (zhuyin.isNotEmpty()) {
            zhuyin = zhuyin.dropLast(1)
            candidates = findCandidates(zhuyin)
            render()
        } else sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
    }

    private fun dark() = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun key(label: String, weight: Float = 1f, special: Boolean = false,
                    repeat: Boolean = false, onTap: () -> Unit): View = TextView(this).apply {
        text = label
        gravity = Gravity.CENTER
        textSize = if (label.length > 1) 15f else 22f
        setTextColor(if (dark()) Color.WHITE else Color.BLACK)
        background = GradientDrawable().apply {
            cornerRadius = dp(6).toFloat()
            setColor(if (dark()) Color.parseColor(if (special) "#4A4A4C" else "#6B6B6E")
                     else Color.parseColor(if (special) "#ADB3BC" else "#FFFFFF"))
        }
        layoutParams = LinearLayout.LayoutParams(0, dp(46), weight).apply { setMargins(dp(3), dp(6), dp(3), 0) }
        if (repeat) setOnTouchListener { _, e ->
            when (e.action) { MotionEvent.ACTION_DOWN -> { onTap(); h.postDelayed(repDel, 400) }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> h.removeCallbacks(repDel) }
            true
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

    private fun renderZhuyin() {
        val r = root ?: return
        if (zhuyin.isNotEmpty() || candidates.isNotEmpty()) {
            val preview = row(listOf(key(if (zhuyin.isEmpty()) "選字" else "「$zhuyin」", 1.8f, true) { chooseCandidate(0) }))
            candidates.take(7).forEachIndexed { i, c -> preview.addView(key(c.toString(), 1f) { chooseCandidate(i) }) }
            r.addView(preview)
        }
        val rows = listOf("ㄅㄆㄇㄈㄉㄊㄋㄌㄍㄎㄏ", "ㄐㄑㄒㄓㄔㄕㄖㄗㄘㄙ", "ㄚㄛㄜㄝㄞㄟㄠㄡㄢㄣ", "ㄤㄥㄦㄧㄨㄩ")
        rows.forEach { chars -> r.addView(row(chars.map { key(it.toString()) { appendZhuyin(it.toString()) } })) }
        r.addView(row(listOf(
            key("ˊ", 1f, true) { appendZhuyin("ˊ") }, key("ˇ", 1f, true) { appendZhuyin("ˇ") },
            key("ˋ", 1f, true) { appendZhuyin("ˋ") }, key("˙", 1f, true) { appendZhuyin("˙") },
            key("⌫", 1.4f, true, repeat = true) { deleteOne() }
        )))
    }

    private fun render() {
        val r = root ?: return
        r.removeAllViews()
        if (zhuyinMode && !numMode) renderZhuyin() else {
            val rows = if (numMode) listOf("1234567890", "-/:;()\$&@\"", ".,?!'")
            else listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
            r.addView(row(rows[0].map { charKey(it) }))
            r.addView(row(rows[1].map { charKey(it) }, if (numMode) 0 else 16))
            val third = mutableListOf<View>()
            if (!numMode) third += key(if (shift) "⇪" else "⇧", 1.4f, true) { shift = !shift; render() }
            third += rows[2].map { charKey(it) }
            third += key("⌫", 1.4f, true, repeat = true) { deleteOne() }
            r.addView(row(third))
        }
        r.addView(row(listOf(
            key(if (numMode) "ABC" else if (zhuyinMode) "ABC" else "注音", 1.3f, true) {
                if (numMode) numMode = false else if (zhuyinMode) { zhuyinMode = false; zhuyin = ""; candidates = emptyList() } else zhuyinMode = true
                render()
            },
            key(if (zhuyinMode) "英" else "🌐", 1f, true) {
                if (zhuyinMode) { zhuyinMode = false; zhuyin = ""; candidates = emptyList(); render() }
                else (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
            },
            key("密碼", 1.3f, true) { commit("密碼") },
            key("space", 3.2f) { if (zhuyin.isNotEmpty()) chooseCandidate(0) else commit(" ") },
            key("return", 1.6f, true) { enter() }
        )))
    }
}
