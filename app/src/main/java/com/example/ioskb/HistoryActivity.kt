package com.example.ioskb

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.BaseAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class HistoryActivity : Activity() {
    private var items: List<Entry> = emptyList()
    private val fmt = SimpleDateFormat("yyyy/MM/dd HH:mm:ss", Locale.getDefault())
    private lateinit var adapter: BaseAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)

        val header = TextView(this).apply {
            text = "歷史訊息（點一下複製・長按刪除）"
            textSize = 16f
            setPadding(48, 48, 48, 24)
        }
        val lv = ListView(this)
        adapter = object : BaseAdapter() {
            override fun getCount() = items.size
            override fun getItem(i: Int) = items[i]
            override fun getItemId(i: Int) = items[i].id
            override fun getView(i: Int, v: View?, p: ViewGroup): View {
                val view = v ?: layoutInflater.inflate(android.R.layout.simple_list_item_2, p, false)
                val e = items[i]
                view.findViewById<TextView>(android.R.id.text1).text = e.text
                view.findViewById<TextView>(android.R.id.text2).text =
                    fmt.format(Date(e.ts)) + "  ·  " + if (e.sent) "已送出" else "未送出"
                return view
            }
        }
        lv.adapter = adapter
        lv.setOnItemClickListener { _, _, i, _ ->
            (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                .setPrimaryClip(ClipData.newPlainText("history", items[i].text))
            Toast.makeText(this, "已複製", Toast.LENGTH_SHORT).show()
        }
        lv.setOnItemLongClickListener { _, _, i, _ ->
            AlertDialog.Builder(this).setMessage("刪除這則紀錄？")
                .setPositiveButton("刪除") { _, _ -> SecureStore.delete(this, items[i].id); load() }
                .setNegativeButton("取消", null).show()
            true
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            addView(header)
            addView(lv, LinearLayout.LayoutParams(-1, 0, 1f))
        })
        load()
    }

    private fun load() { items = SecureStore.list(this); adapter.notifyDataSetChanged() }
}
