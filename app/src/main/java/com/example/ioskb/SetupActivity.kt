package com.example.ioskb

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.inputmethod.InputMethodManager
import android.widget.*

class SetupActivity : Activity() {
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        build()
    }

    private fun build() {
        val ll = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(48), dp(20), dp(24))
        }
        fun label(t: String, size: Float = 15f) = TextView(this).apply {
            text = t; textSize = size; setPadding(0, dp(12), 0, dp(4))
        }
        fun pwd(hint: String) = EditText(this).apply {
            this.hint = hint
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }

        val isSet = SecureStore.isSet(this)
        ll.addView(label(if (isSet) "變更隱私密碼" else "初次使用：設定隱私密碼", 20f))
        val old = pwd("目前的密碼").also { if (isSet) ll.addView(it) }
        val p1 = pwd("新密碼（至少 4 碼）").also { ll.addView(it) }
        val p2 = pwd("再輸入一次").also { ll.addView(it) }
        ll.addView(Button(this).apply {
            text = "儲存密碼"
            setOnClickListener {
                val a = p1.text.toString()
                when {
                    isSet && !SecureStore.verify(context, old.text.toString()) -> toast("目前的密碼不正確")
                    a.length < 4 -> toast("密碼至少 4 碼")
                    a != p2.text.toString() -> toast("兩次輸入不一致")
                    else -> { SecureStore.setPassword(context, a); toast("已儲存"); build() }
                }
            }
        })

        ll.addView(label("鍵盤設定", 20f))
        ll.addView(Button(this).apply {
            text = "鍵盤參數設定（外觀、注音、語音、詞庫…）"
            setOnClickListener { startActivity(Intent(context, SettingsActivity::class.java)) }
        })
        ll.addView(Button(this).apply {
            text = "1. 啟用 iOS Keyboard"
            setOnClickListener { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
        })
        ll.addView(Button(this).apply {
            text = "2. 切換成 iOS Keyboard"
            setOnClickListener {
                (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
            }
        })
        ll.addView(label("測試輸入欄："))
        ll.addView(EditText(this).apply { hint = "在這裡試打" })
        ll.addView(label(
            "使用說明：\n" +
            "• 打好字後停留超過 5 秒、整欄被清空、或離開輸入欄，內容都會自動存進加密歷史。\n" +
            "• 要查看歷史：在任何輸入欄輸入「隱私密碼」，後面再用注音打「密碼」兩字（ㄇㄧˋ 選「密」、ㄇㄚˇ 選「碼」），即會跳出歷史訊息。\n" +
            "• 注音：打完音節後按聲調鍵或「空白」（一聲），可連續打多個音節組詞／整句，點候選字送出；再按一次空白選第一個。\n" +
            "• 長按 🌐 鍵開啟鍵盤選擇扇子；其他功能請到「鍵盤參數設定」。\n" +
            "• 密碼欄位與無痕模式不會被記錄。"
        ))
        setContentView(ScrollView(this).apply { addView(ll) })
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
