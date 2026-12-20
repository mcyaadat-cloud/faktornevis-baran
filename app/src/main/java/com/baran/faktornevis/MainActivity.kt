package com.baran.faktornevis

import android.app.Activity
import android.os.Bundle
import android.os.Build
import android.view.WindowInsets
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.*

class MainActivity : Activity() {
    private val blue = Color.rgb(0, 76, 190)
    private val darkBlue = Color.rgb(0, 43, 145)
    private val ink = Color.rgb(18, 38, 120)
    private val pale = Color.rgb(239, 247, 255)
    private var locked = false
    private var selected = 0
    private val names = mutableListOf("نام مشتری", "تاریخ فاکتور", "شماره فاکتور")
    private val values = mutableListOf("", "", "")
    private lateinit var fields: LinearLayout
    private lateinit var lockButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = darkBlue
        window.navigationBarColor = darkBlue
        // Keep app content inside the usable area between the system status and navigation bars.
        // Android 15+ may draw edge-to-edge by default, so apply system-bar insets explicitly.
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(5), dp(5), dp(5), dp(5))
            clipChildren = true
            clipToPadding = true
            setBackgroundColor(pale)
        }
        root.setOnApplyWindowInsetsListener { view, insets ->
            val safeInsets = if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                bars.top to bars.bottom
            } else {
                @Suppress("DEPRECATION")
                (insets.systemWindowInsetTop to insets.systemWindowInsetBottom)
            }
            view.setPadding(dp(5), dp(5) + safeInsets.first, dp(5), dp(5) + safeInsets.second)
            insets
        }
        // Exact approved 14-part layout of the usable app height: 1 + 1 + 7 + 4 + 1.
        root.addView(makeHeader(), LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(makeActions(), LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(makeCanvas(), LinearLayout.LayoutParams(-1, 0, 7f))
        root.addView(makeFieldPanel(), LinearLayout.LayoutParams(-1, 0, 4f))
        root.addView(makeBottom(), LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    private fun makeHeader(): View {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; background = shape(darkBlue, 16); setPadding(dp(4), dp(2), dp(4), dp(2)) }
        row.addView(button("☰", darkBlue, Color.WHITE) { toast("منوی تنظیمات در مرحله بعد تکمیل می‌شود") }, LinearLayout.LayoutParams(0, -1, .8f))
        row.addView(TextView(this).apply { text = "فاکتورنویس باران"; textSize = 20f; typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER; setTextColor(Color.WHITE) }, LinearLayout.LayoutParams(0, -1, 3.4f))
        row.addView(TextView(this).apply { text = "باران"; textSize = 16f; typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER; setTextColor(darkBlue); background = shape(Color.WHITE, 14) }, LinearLayout.LayoutParams(0, -1, 1f).apply { setMargins(dp(3), dp(2), dp(2), dp(2)) })
        return row
    }

    private fun makeActions(): View {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(3), 0, dp(3)) }
        row.addView(button("🛒 فاکتور فروش", Color.WHITE, ink) { toast("حالت فاکتور فروش؛ ثبت نهایی هنوز پیاده‌سازی نشده است") }, weighted())
        row.addView(button("🔄 تبدیل به فاکتور", Color.WHITE, ink) { toast("تبدیل نهایی در مرحله بعد پیاده‌سازی می‌شود") }, weighted())
        row.addView(button("▤ پیش‌فاکتور", blue, Color.WHITE) { toast("حالت پیش‌فاکتور انتخاب شد") }, weighted())
        return row
    }

    private fun makeCanvas(): View {
        val frame = LinearLayout(this).apply { setPadding(dp(4), dp(4), dp(4), dp(4)); background = shape(Color.WHITE, 14, Color.rgb(120, 185, 235), dp(2)) }
        frame.addView(TextView(this).apply { text = "فضای نمایش قالب فاکتور\n\nاز تنظیمات، تصویر یا PDF قالب را بارگذاری کنید."; textSize = 15f; gravity = Gravity.CENTER; setTextColor(Color.rgb(110, 125, 145)); background = shape(Color.WHITE, 9) }, LinearLayout.LayoutParams(-1, -1))
        return frame
    }

    private fun makeFieldPanel(): View {
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(2), dp(3), dp(2), dp(2)) }
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; background = shape(blue, 12) }
        head.addView(button("‹ فیلد قبلی", blue, Color.WHITE) { selected = (selected - 1 + names.size) % names.size; rebuildFields() }, LinearLayout.LayoutParams(0, -1, 1f))
        head.addView(TextView(this).apply { text = "مدیریت فیلدها و درگاه‌ها"; textSize = 15f; typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER; setTextColor(Color.WHITE) }, LinearLayout.LayoutParams(0, -1, 2.4f))
        head.addView(button("فیلد بعدی ›", blue, Color.WHITE) { selected = (selected + 1) % names.size; rebuildFields() }, LinearLayout.LayoutParams(0, -1, 1f))
        panel.addView(head, LinearLayout.LayoutParams(-1, 0, .8f))
        val tools = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        lockButton = button("🔒 قفل همه", Color.WHITE, ink) { locked = !locked; lockButton.text = if (locked) "🔓 بازکردن قفل" else "🔒 قفل همه"; rebuildFields() }
        tools.addView(lockButton, weighted())
        tools.addView(button("🗑 حذف فیلد", Color.WHITE, Color.RED) {
            if (locked) toast("ابتدا قفل را باز کنید") else if (names.size > 1) { names.removeAt(selected); values.removeAt(selected); selected = selected.coerceAtMost(names.lastIndex); rebuildFields() } else toast("حداقل یک فیلد باید باقی بماند")
        }, weighted())
        tools.addView(button("＋ ایجاد فیلد", Color.WHITE, ink) { if (locked) toast("ابتدا قفل را باز کنید") else { names.add("فیلد جدید " + (names.size + 1)); values.add(""); selected = names.lastIndex; rebuildFields() } }, weighted())
        panel.addView(tools, LinearLayout.LayoutParams(-1, 0, .8f))
        val scroll = ScrollView(this)
        fields = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = shape(Color.WHITE, 10) }
        scroll.addView(fields)
        panel.addView(scroll, LinearLayout.LayoutParams(-1, 0, 3.07f))
        rebuildFields()
        return panel
    }

    private fun rebuildFields() {
        if (!::fields.isInitialized) return
        fields.removeAllViews()
        names.forEachIndexed { index, name ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(3), dp(2), dp(3), dp(2)); setBackgroundColor(if (index == selected) Color.rgb(222, 239, 255) else Color.WHITE) }
            row.addView(TextView(this).apply { text = "⠿"; textSize = 22f; gravity = Gravity.CENTER; setTextColor(ink) }, LinearLayout.LayoutParams(dp(30), -1))
            val edit = EditText(this).apply {
                setSingleLine(true); textSize = 14f; hint = "مقدار قابل چاپ"; setText(values[index]); isEnabled = !locked; setPadding(dp(5), 0, dp(5), 0); background = shape(Color.WHITE, 7, Color.rgb(190, 215, 240), dp(1))
                addTextChangedListener(object : android.text.TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { values[index] = s?.toString() ?: "" }
                    override fun afterTextChanged(s: android.text.Editable?) {}
                })
            }
            row.addView(edit, LinearLayout.LayoutParams(0, dp(38), 1.35f).apply { setMargins(dp(2), dp(2), dp(4), dp(2)) })
            row.addView(TextView(this).apply { text = name; textSize = 13f; typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER; setTextColor(ink); maxLines = 2 }, LinearLayout.LayoutParams(0, -1, 1f))
            row.setOnClickListener { selected = index; rebuildFields() }
            fields.addView(row, LinearLayout.LayoutParams(-1, dp(42)))
        }
    }

    private fun makeBottom(): View {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(3), 0, 0) }
        val arrows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val ud = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        ud.addView(button("▲", Color.rgb(255, 190, 0), ink) { move("بالا") }, LinearLayout.LayoutParams(0, -1, 1f))
        ud.addView(button("▼", Color.rgb(255, 190, 0), ink) { move("پایین") }, LinearLayout.LayoutParams(0, -1, 1f))
        arrows.addView(ud, LinearLayout.LayoutParams(-1, 0, 1f))
        val lr = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        lr.addView(button("◀", Color.rgb(255, 190, 0), ink) { move("چپ") }, LinearLayout.LayoutParams(0, -1, 1f))
        lr.addView(button("▶", Color.rgb(255, 190, 0), ink) { move("راست") }, LinearLayout.LayoutParams(0, -1, 1f))
        arrows.addView(lr, LinearLayout.LayoutParams(-1, 0, 1f))
        row.addView(arrows, LinearLayout.LayoutParams(0, -1, 1.35f))
        row.addView(button("🔍\nپیش‌نمایش", Color.WHITE, ink) { toast("پیش‌نمایش کامل در مرحله بعد ساخته می‌شود") }, LinearLayout.LayoutParams(0, -1, 1.35f))
        row.addView(button("↶\nواگرد", Color.WHITE, ink) { toast("واگرد هنوز فعال نشده است") }, LinearLayout.LayoutParams(0, -1, .8f))
        row.addView(button("↻\nتکرار", Color.WHITE, ink) { toast("تکرار تغییر هنوز فعال نشده است") }, LinearLayout.LayoutParams(0, -1, .8f))
        row.addView(button("▣\nذخیره", Color.WHITE, ink) { toast("ذخیره موقت در مرحله بعد فعال می‌شود") }, LinearLayout.LayoutParams(0, -1, .8f))
        row.addView(button("✕\nخروج", Color.WHITE, Color.RED) { finish() }, LinearLayout.LayoutParams(0, -1, .8f))
        return row
    }

    private fun move(direction: String) { toast(if (locked) "قفل فعال است؛ ابتدا قفل را باز کنید" else "جهت $direction انتخاب شد؛ اتصال جابه‌جایی به بوم در مرحله بعد انجام می‌شود") }
    private fun button(label: String, bg: Int, fg: Int, action: () -> Unit) = Button(this).apply {
        text = label; textSize = 11f; typeface = Typeface.DEFAULT_BOLD; setTextColor(fg); setAllCaps(false); gravity = Gravity.CENTER; setPadding(dp(1), dp(1), dp(1), dp(1)); background = shape(bg, 10, Color.rgb(175, 210, 245), dp(1)); setOnClickListener { action() }
    }
    private fun weighted() = LinearLayout.LayoutParams(0, -1, 1f).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) }
    private fun shape(color: Int, radius: Int, stroke: Int? = null, width: Int = 0) = GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat(); if (stroke != null && width > 0) setStroke(width, stroke) }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
}
