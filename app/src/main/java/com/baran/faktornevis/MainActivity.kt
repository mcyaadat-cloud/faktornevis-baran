package com.baran.faktornevis

import android.app.Activity
import android.app.AlertDialog
import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

private const val BLUE = 0xFF0757A6.toInt()
private const val DARK_BLUE = 0xFF06366F.toInt()
private const val PALE_BLUE = 0xFFEAF3FF.toInt()
private const val INK = 0xFF1D2D42.toInt()
private const val MUTED = 0xFF68788D.toInt()
private const val WHITE = Color.WHITE

private enum class DocType { PREINVOICE, SALES_INVOICE }
private data class InvoiceField(
    val id: String,
    var internalName: String,
    var value: String = "",
    var x: Float = 8f,
    var y: Float = 12f,
    var w: Float = 42f,
    var h: Float = 5f,
    var fontSize: Float = 12f,
    var bold: Boolean = false,
    var required: Boolean = false,
    var numeric: Boolean = false,
    var thousands: Boolean = false,
    var locked: Boolean = false
)
private data class InvoiceDoc(
    var id: String,
    var type: DocType,
    var buyer: String = "",
    var date: String = "",
    var number: String = "",
    var status: String = "پیش‌نویس",
    var pageSize: String = "A4",
    var landscape: Boolean = false,
    var backgroundUri: String = "",
    var marginMm: Float = 10f,
    var taxPercent: Double = 0.0,
    var discountValue: Double = 0.0,
    var discountIsPercent: Boolean = false,
    var amountNumeric: String = "",
    var amountWords: String = "",
    var fields: MutableList<InvoiceField> = mutableListOf()
)

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("baran_invoice", MODE_PRIVATE) }
    private val handler = Handler(Looper.getMainLooper())
    private var activeType = DocType.PREINVOICE
    private lateinit var preDoc: InvoiceDoc
    private lateinit var salesDoc: InvoiceDoc
    private lateinit var root: LinearLayout
    private lateinit var canvasView: InvoiceCanvas
    private lateinit var fieldPanel: LinearLayout
    private lateinit var titleText: TextView
    private var selectedFieldId: String? = null
    private var lockedAll = false
    private var pendingExportDoc: InvoiceDoc? = null
    private var loadedBackground: Bitmap? = null
    private var touchStartX = 0f
    private var touchStartY = 0f
    private var dragArmed = false
    private var dragFieldId: String? = null
    private val launchImagePicker = 301
    private val launchPdfPicker = 302
    private val launchBackupPicker = 303
    private val autoSaveTask = object : Runnable { override fun run() { saveState(); handler.postDelayed(this, 5000) } }

    private fun currentDoc() = if (activeType == DocType.PREINVOICE) preDoc else salesDoc

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = DARK_BLUE
        window.navigationBarColor = DARK_BLUE
        window.decorView.layoutDirection = View.LAYOUT_DIRECTION_RTL
        loadState()
        buildUi()
        refreshAll()
        handler.postDelayed(autoSaveTask, 5000)
    }
    override fun onDestroy() { handler.removeCallbacks(autoSaveTask); saveState(); loadedBackground?.recycle(); super.onDestroy() }

    private fun newDoc(type: DocType) = InvoiceDoc(
        id = java.util.UUID.randomUUID().toString(), type = type,
        date = jalaliToday(),
        fields = mutableListOf(
            InvoiceField("buyer", "نام خریدار", "", 8f, 13f, 45f, 5f, 12f),
            InvoiceField("date", "تاریخ سند", jalaliToday(), 8f, 21f, 30f, 5f, 12f),
            InvoiceField("amount", "مبلغ نهایی", "", 8f, 29f, 38f, 5f, 12f, bold = true),
            InvoiceField("amount_words", "مبلغ به حروف", "", 8f, 37f, 75f, 6f, 12f)
        )
    )

    private fun buildUi() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(5), dp(4), dp(5), dp(4))
            setBackgroundColor(0xFFF0F5FB.toInt())
            clipChildren = false
        }
        // Approved 14-unit layout: 1 + 1 + 7 + 4 + 1.
        root.addView(makeHeader(), LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(makeActions(), LinearLayout.LayoutParams(-1, 0, 1f))
        canvasView = InvoiceCanvas()
        root.addView(canvasView, LinearLayout.LayoutParams(-1, 0, 7f).apply { setMargins(0, dp(3), 0, dp(3)) })
        val panelScroll = ScrollView(this).apply {
            isFillViewport = true
            background = rounded(WHITE, 14, 0xFFD8E5F4.toInt())
        }
        fieldPanel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(7), dp(4), dp(7), dp(4)) }
        panelScroll.addView(fieldPanel)
        root.addView(panelScroll, LinearLayout.LayoutParams(-1, 0, 4f).apply { setMargins(0, dp(2), 0, dp(3)) })
        root.addView(makeBottom(), LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(dp(5), dp(4) + bars.top, dp(5), dp(4) + bars.bottom)
            insets
        }
    }

    private fun makeHeader(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = rounded(DARK_BLUE, 13)
            setPadding(dp(4), dp(2), dp(4), dp(2))
        }
        val menu = button("☰", DARK_BLUE, WHITE) { showSettingsMenu() }
        row.addView(menu, LinearLayout.LayoutParams(dp(42), -1))
        titleText = TextView(this).apply {
            text = "فاکتورنویس باران"; textSize = 18f; setTextColor(WHITE)
            typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
        }
        row.addView(titleText, LinearLayout.LayoutParams(0, -1, 1f))
        val logo = ImageView(this).apply {
            setImageResource(R.drawable.baran_logo)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setBackgroundColor(WHITE)
            contentDescription = "لوگوی باران"
        }
        row.addView(logo, LinearLayout.LayoutParams(dp(42), dp(42)).apply { setMargins(dp(2), 0, 0, 0) })
        return row
    }

    private fun makeActions(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        row.addView(button("پیش‌فاکتور", BLUE, WHITE) { switchType(DocType.PREINVOICE) }, weighted())
        row.addView(button("تبدیل به فاکتور", WHITE, BLUE) { convertToSales() }, weighted())
        row.addView(button("فاکتور فروش", WHITE, BLUE) { switchType(DocType.SALES_INVOICE) }, weighted())
        return row
    }
        private fun makeBottom(): View {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = rounded(WHITE, 12, 0xFFD5E1F0.toInt())
            setPadding(dp(2), dp(1), dp(2), dp(1))
        }
        wrap.addView(button("خروج", WHITE, INK) { exitApp() }, smallWeighted())
        wrap.addView(button("ذخیره موقت", WHITE, BLUE) { saveState(); setStatus("سند ذخیره شد") }, smallWeighted())
        wrap.addView(button("↶", WHITE, BLUE) { toast("واگرد در نسخه بعدی کامل می‌شود") }, LinearLayout.LayoutParams(dp(35), -1))
        wrap.addView(button("↷", WHITE, BLUE) { toast("تکرار تغییر در نسخه بعدی کامل می‌شود") }, LinearLayout.LayoutParams(dp(35), -1))
        wrap.addView(button("↑", WHITE, BLUE) { moveSelected(0f, -1f) }, LinearLayout.LayoutParams(dp(32), -1))
        wrap.addView(button("↓", WHITE, BLUE) { moveSelected(0f, 1f) }, LinearLayout.LayoutParams(dp(32), -1))
        wrap.addView(button("←", WHITE, BLUE) { moveSelected(-1f, 0f) }, LinearLayout.LayoutParams(dp(32), -1))
        wrap.addView(button("→", WHITE, BLUE) { moveSelected(1f, 0f) }, LinearLayout.LayoutParams(dp(32), -1))
        wrap.addView(button("پیش‌نمایش سند", BLUE, WHITE) { showPreview() }, smallWeighted())
        return wrap
    }

    private fun refreshAll() {
        titleText.text = if (activeType == DocType.PREINVOICE) "فاکتورنویس باران · پیش‌فاکتور" else "فاکتورنویس باران · فاکتور فروش"
        selectedFieldId = selectedFieldId?.takeIf { id -> currentDoc().fields.any { it.id == id } }
            ?: currentDoc().fields.firstOrNull()?.id
        refreshCanvas()
        refreshFieldPanel()
        saveState()
    }

    private fun refreshCanvas() {
        loadedBackground?.recycle()
        loadedBackground = decodeBackground(currentDoc().backgroundUri)
        canvasView.invalidate()
    }

    private fun refreshFieldPanel() {
        fieldPanel.removeAllViews()
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(TextView(this).apply {
            text = "مدیریت درگاه‌ها و فیلدها"; textSize = 14f; typeface = Typeface.DEFAULT_BOLD; setTextColor(BLUE)
        }, LinearLayout.LayoutParams(0, dp(38), 1f))
        head.addView(button("＋ افزودن فیلد", BLUE, WHITE) { addField() }, LinearLayout.LayoutParams(-2, dp(36)))
        fieldPanel.addView(head)
        if (currentDoc().type == DocType.SALES_INVOICE) {
            fieldPanel.addView(TextView(this).apply {
                text = "★ فیلدهای الزامی فقط در فاکتور فروش تعریف می‌شوند. ستاره‌ها در خروجی چاپی نمایش داده نمی‌شوند."
                textSize = 10f; setTextColor(MUTED); setPadding(0, 0, 0, dp(4))
            })
        }
        currentDoc().fields.forEach { f ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                background = rounded(if (f.id == selectedFieldId) PALE_BLUE else 0xFFF8FAFD.toInt(), 10, if (f.id == selectedFieldId) BLUE else 0xFFE0E7F0.toInt())
                setPadding(dp(4), dp(2), dp(4), dp(2))
            }
            val name = TextView(this).apply {
                text = (if (currentDoc().type == DocType.SALES_INVOICE && f.required) "★ " else "") + f.internalName + "\n" + (f.value.ifBlank { "(بدون مقدار)" })
                textSize = 11f; setTextColor(INK); gravity = Gravity.CENTER_VERTICAL
                maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
                setOnClickListener { selectedFieldId = f.id; refreshCanvas(); refreshFieldPanel() }
            }
            row.addView(name, LinearLayout.LayoutParams(0, dp(45), 1f))
            row.addView(button("ویرایش", WHITE, BLUE) { editField(f) }, LinearLayout.LayoutParams(-2, dp(35)))
            row.addView(button("⋮", WHITE, INK) { showFieldActions(f) }, LinearLayout.LayoutParams(dp(38), dp(35)))
            fieldPanel.addView(row, LinearLayout.LayoutParams(-1, dp(49)).apply { setMargins(0, dp(2), 0, dp(2)) })
        }
        val docTools = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        docTools.addView(button("پس‌زمینه تصویر", WHITE, BLUE) { pickBackground(false) }, weighted())
        docTools.addView(button("پس‌زمینه PDF", WHITE, BLUE) { pickBackground(true) }, weighted())
        docTools.addView(button("تنظیمات قالب", WHITE, BLUE) { showTemplateSettings() }, weighted())
        fieldPanel.addView(docTools, LinearLayout.LayoutParams(-1, dp(38)).apply { setMargins(0, dp(4), 0, dp(2)) })
    }

    private fun switchType(type: DocType) {
        if (activeType == type) return
        saveState()
        activeType = type
        selectedFieldId = currentDoc().fields.firstOrNull()?.id
        refreshAll()
        setStatus(if (type == DocType.PREINVOICE) "محیط پیش‌فاکتور" else "محیط فاکتور فروش")
    }

    private fun convertToSales() {
        val source = currentDoc()
        if (source.type == DocType.SALES_INVOICE) {
            toast("اکنون در محیط فاکتور فروش هستید")
            return
        }
        val options = arrayOf("حفظ مقصد و ساخت فاکتور جدید", "پاک‌کردن مقادیر مقصد پس از تأیید")
        AlertDialog.Builder(this).setTitle("تبدیل پیش‌فاکتور به فاکتور فروش")
            .setMessage("پیش‌فاکتور مبدأ حفظ می‌شود. در هر حالت، اطلاعات فیلدها فقط پس از انتخاب شما منتقل می‌شوند.")
            .setItems(options) { _, which ->
                if (which == 0) salesDoc = newDoc(DocType.SALES_INVOICE)
                else AlertDialog.Builder(this).setTitle("تأیید پاک‌کردن مقصد")
                    .setMessage("مقادیر جاری فاکتور فروش مقصد پاک می‌شوند. پیش‌فاکتور مبدأ دست‌نخورده می‌ماند. ادامه می‌دهید؟")
                    .setNegativeButton("انصراف", null).setPositiveButton("تأیید") { _, _ ->
                        salesDoc.fields.forEach { it.value = "" }
                        salesDoc.number = ""
                        salesDoc.status = "پیش‌نویس"
                        transferFields(source, salesDoc)
                    }.show()
                if (which == 0) {
                    transferFields(source, salesDoc)
                }
            }.setNegativeButton("انصراف", null).show()
    }

    private fun transferFields(source: InvoiceDoc, destination: InvoiceDoc) {
        val sourceByName = source.fields.associateBy { normalizeName(it.internalName) }
        val report = mutableListOf<String>()
        destination.fields.forEach { target ->
            val match = sourceByName[normalizeName(target.internalName)]
            if (match != null) {
                if (match.value.isNotBlank()) target.value = match.value
                else if (target.value.isNotBlank()) report.add("${target.internalName}: مبدأ خالی و مقصد پر بود؛ مقدار مقصد حفظ شد.")
            } else report.add("${target.internalName}: درگاه متناظر یافت نشد.")
        }
        destination.buyer = source.buyer
        destination.date = source.date
        destination.amountNumeric = source.amountNumeric
        destination.amountWords = source.amountWords
        if (report.isEmpty()) report.add("درگاه‌های هم‌نام بررسی شدند. لطفاً فیلدهای الزامی را پیش از ثبت نهایی تکمیل کنید.")
        AlertDialog.Builder(this).setTitle("گزارش انتقال")
            .setMessage(report.joinToString("\n"))
            .setPositiveButton("ادامه") { _, _ -> finishConversion() }
            .setNegativeButton("بازگشت به ویرایش", null).show()
    }

    private fun finishConversion() {
        activeType = DocType.SALES_INVOICE
        salesDoc.status = "پیش‌نویس"
        selectedFieldId = salesDoc.fields.firstOrNull()?.id
        refreshAll()
        setStatus("فاکتور فروش به‌صورت پیش‌نویس آماده شد")
    }

    private fun normalizeName(s: String) = s.trim().replace(Regex("\\s+"), " ")

    private fun addField() {
        if (lockedAll) { toast("قفل کلی فعال است"); return }
        val index = currentDoc().fields.size + 1
                val f = InvoiceField(java.util.UUID.randomUUID().toString(), "فیلد جدید $index", "", 8f, min(80f, 10f + index * 6f), 45f, 5f)
        currentDoc().fields.add(f)
        selectedFieldId = f.id
        editField(f)
    }

    private fun editField(f: InvoiceField) {
        if (lockedAll || f.locked) { toast("فیلد قفل است"); return }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(6), dp(18), 0) }
        val name = editText("نام داخلی فیلد (چاپ نمی‌شود)", f.internalName)
        val value = editText("مقدار قابل چاپ", f.value)
        val x = editText("موقعیت افقی درصدی", f.x.toString(), true)
        val y = editText("موقعیت عمودی درصدی", f.y.toString(), true)
        val w = editText("عرض درصدی", f.w.toString(), true)
        val h = editText("ارتفاع درصدی", f.h.toString(), true)
        val size = editText("اندازه قلم", f.fontSize.toString(), true)
        val bold = CheckBox(this).apply { text = "متن پررنگ"; isChecked = f.bold }
        val required = CheckBox(this).apply { text = "فیلد الزامی (فقط فاکتور فروش)"; isChecked = f.required; visibility = if (activeType == DocType.SALES_INVOICE) View.VISIBLE else View.GONE }
        val numeric = CheckBox(this).apply { text = "فیلد عددی"; isChecked = f.numeric }
        val thousands = CheckBox(this).apply { text = "جداکننده سه‌رقمی"; isChecked = f.thousands }
        listOf(name, value, x, y, w, h, size, bold, required, numeric, thousands).forEach { box.addView(it) }
        AlertDialog.Builder(this).setTitle("ویرایش فیلد")
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("اعمال") { _, _ ->
                f.internalName = name.text.toString().ifBlank { "فیلد" }
                f.value = value.text.toString()
                f.x = x.text.toString().toFloatOrNull()?.coerceIn(0f, 99f) ?: f.x
                f.y = y.text.toString().toFloatOrNull()?.coerceIn(0f, 99f) ?: f.y
                f.w = w.text.toString().toFloatOrNull()?.coerceIn(1f, 100f - f.x) ?: f.w
                f.h = h.text.toString().toFloatOrNull()?.coerceIn(1f, 100f - f.y) ?: f.h
                f.fontSize = size.text.toString().toFloatOrNull()?.coerceIn(6f, 48f) ?: f.fontSize
                f.bold = bold.isChecked
                f.required = activeType == DocType.SALES_INVOICE && required.isChecked
                f.numeric = numeric.isChecked
                f.thousands = thousands.isChecked
                if (f.id == "buyer") currentDoc().buyer = f.value
                if (f.id == "date") currentDoc().date = f.value
                if (f.id == "amount") currentDoc().amountNumeric = f.value
                if (f.id == "amount_words") currentDoc().amountWords = f.value
                selectedFieldId = f.id
                refreshAll()
            }.setNegativeButton("انصراف", null).show()
    }

    private fun showFieldActions(f: InvoiceField) {
        val items = arrayOf(if (f.locked) "بازکردن قفل فیلد" else "قفل‌کردن فیلد", "تغییر مقدار/مشخصات", "حذف فیلد")
        AlertDialog.Builder(this).setTitle(f.internalName).setItems(items) { _, which ->
            when (which) {
                0 -> { f.locked = !f.locked; refreshAll() }
                1 -> editField(f)
                2 -> AlertDialog.Builder(this).setTitle("حذف فیلد")
                    .setMessage("فیلد «${f.internalName}» حذف شود؟")
                    .setNegativeButton("انصراف", null).setPositiveButton("حذف") { _, _ ->
                        currentDoc().fields.removeAll { it.id == f.id }; if (selectedFieldId == f.id) selectedFieldId = null; refreshAll()
                    }.show()
            }
        }.show()
    }

    private fun moveSelected(dx: Float, dy: Float) {
        if (lockedAll) { toast("قفل کلی فعال است"); return }
        val f = currentDoc().fields.firstOrNull { it.id == selectedFieldId } ?: return
        if (f.locked) { toast("فیلد قفل است"); return }
        f.x = (f.x + dx).coerceIn(0f, 100f - f.w)
        f.y = (f.y + dy).coerceIn(0f, 100f - f.h)
        refreshCanvas(); saveState()
    }

    private fun showPreview() {
        val doc = currentDoc()
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(10), dp(18), dp(6)) }
        content.addView(TextView(this).apply {
            text = "نوع سند: ${if (doc.type == DocType.PREINVOICE) "پیش‌فاکتور" else "فاکتور فروش"}\nخریدار: ${doc.buyer.ifBlank { "تعیین نشده" }}\nتاریخ: ${doc.date}\nشماره: ${doc.number.ifBlank { "پس از ثبت نهایی صادر می‌شود" }}\nوضعیت: ${doc.status}"
            textSize = 14f; setTextColor(INK)
        })
        val dlg = AlertDialog.Builder(this).setTitle("پیش‌نمایش سند").setView(content).setNegativeButton("بستن", null).create()
        val actions = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), 0, dp(18), dp(8)) }
        actions.addView(button("خروجی PDF", BLUE, WHITE) { dlg.dismiss(); exportPdf(doc) }, LinearLayout.LayoutParams(-1, dp(44)).apply { setMargins(0, dp(3), 0, dp(3)) })
        actions.addView(button("خروجی JPG", WHITE, BLUE) { dlg.dismiss(); chooseJpgQuality(doc) }, LinearLayout.LayoutParams(-1, dp(44)).apply { setMargins(0, dp(3), 0, dp(3)) })
        actions.addView(button("اشتراک‌گذاری PDF", WHITE, BLUE) { dlg.dismiss(); exportPdf(doc, true) }, LinearLayout.LayoutParams(-1, dp(44)).apply { setMargins(0, dp(3), 0, dp(3)) })
        actions.addView(button("ثبت نهایی سند", WHITE, BLUE) { dlg.dismiss(); finalizeDocument(doc) }, LinearLayout.LayoutParams(-1, dp(44)).apply { setMargins(0, dp(3), 0, dp(3)) })
        actions.addView(button("تغییر وضعیت نمایشی", WHITE, INK) { dlg.dismiss(); editStatus(doc) }, LinearLayout.LayoutParams(-1, dp(44)).apply { setMargins(0, dp(3), 0, dp(3)) })
        content.addView(actions)
        dlg.show()
    }
        private fun finalizeDocument(doc: InvoiceDoc) {
        if (doc.type == DocType.SALES_INVOICE) {
            val missing = doc.fields.filter { it.required && it.value.isBlank() }
            if (missing.isNotEmpty()) {
                AlertDialog.Builder(this).setTitle("ثبت نهایی ممکن نیست")
                    .setMessage("این فیلدهای الزامی خالی هستند:\n" + missing.joinToString("\n") { "• ${it.internalName}" })
                    .setPositiveButton("اصلاح فیلدها") { _, _ -> selectedFieldId = missing.first().id; refreshAll(); editField(missing.first()) }
                    .setNegativeButton("انصراف", null).show()
                return
            }
        }
        if (doc.status == "ثبت نهایی‌شده" && doc.number.isNotBlank()) {
            AlertDialog.Builder(this).setTitle("ویرایش سند نهایی")
                .setMessage("شماره قبلی حفظ شود یا شماره جدید صادر شود؟")
                .setPositiveButton("حفظ شماره قبلی") { _, _ -> doc.status = "ثبت نهایی‌شده"; saveState(); setStatus("سند نهایی با شماره قبلی حفظ شد") }
                .setNegativeButton("شماره جدید") { _, _ -> issueFinalNumber(doc); saveState(); setStatus("شماره جدید صادر شد") }.show()
        } else {
            AlertDialog.Builder(this).setTitle("ثبت نهایی")
                .setMessage("پس از ثبت نهایی، شماره قطعی صادر می‌شود. ادامه می‌دهید؟")
                .setNegativeButton("انصراف", null).setPositiveButton("ثبت نهایی") { _, _ -> issueFinalNumber(doc); saveState(); refreshAll(); setStatus("سند ثبت نهایی شد: ${doc.number}") }.show()
        }
    }

    private fun issueFinalNumber(doc: InvoiceDoc) {
        val parts = doc.date.split("/")
        val year = parts.getOrNull(0)?.filter { it.isDigit() }?.take(4)?.toIntOrNull() ?: 1405
        val month = parts.getOrNull(1)?.filter { it.isDigit() }?.take(2)?.toIntOrNull()?.coerceIn(1, 12) ?: 1
        val key = "seq_${year}_${month.toString().padStart(2, '0')}"
        val seq = prefs.getInt(key, 0) + 1
        prefs.edit().putInt(key, seq).apply()
        val prefix = if (doc.type == DocType.PREINVOICE) prefs.getString("prefix_pre", "P") else prefs.getString("prefix_sales", "F")
        doc.number = "${prefix}-${year}-${month.toString().padStart(2, '0')}-${seq.toString().padStart(3, '0')}"
        doc.status = "ثبت نهایی‌شده"
    }

    private fun editStatus(doc: InvoiceDoc) {
        val values = arrayOf("در حال نگارش", "پیش‌نویس", "آماده ثبت نهایی", "ثبت نهایی‌شده", "لغوشده", "بایگانی‌شده")
        AlertDialog.Builder(this).setTitle("وضعیت نمایشی سند").setItems(values) { _, which ->
            if (values[which] == "ثبت نهایی‌شده" && doc.number.isBlank()) {
                toast("تغییر نمایشی وضعیت مجوز ثبت نهایی نیست؛ از گزینه ثبت نهایی استفاده کنید")
                doc.status = "پیش‌نویس"
            } else doc.status = values[which]
            saveState(); refreshAll()
        }.show()
    }

    private fun showSettingsMenu() {
        val items = arrayOf("تنظیمات صفحه و قالب", "محاسبه مبلغ فاکتور", "تنظیم نرخ مالیات", "ذخیره قالب جاری", "بازگردانی قالب ذخیره‌شده", "قفل/بازکردن کل ویرایش", "ذخیره پشتیبان JSON", "بازیابی پشتیبان JSON", "درباره برنامه")
        AlertDialog.Builder(this).setTitle("تنظیمات فاکتورنویس باران").setItems(items) { _, which ->
            when (which) {
                0 -> showTemplateSettings()
                1 -> editCalculation()
                2 -> editTax()
                3 -> saveTemplate()
                4 -> restoreTemplate()
                5 -> { lockedAll = !lockedAll; setStatus(if (lockedAll) "ویرایش قفل شد" else "قفل ویرایش باز شد"); refreshAll() }
                6 -> exportBackup()
                7 -> pickBackupRestore()
                8 -> AlertDialog.Builder(this).setTitle("درباره برنامه").setMessage("فاکتورنویس باران\nنسخه آزمایشی 1.0.0-alpha01\nحداقل اندروید: Android 9 (API 28)\nذخیره‌سازی محلی و بدون نیاز به اینترنت برای عملیات اصلی.").setPositiveButton("باشه", null).show()
            }
        }.show()
    }

    private fun showTemplateSettings() {
        val doc = currentDoc()
        val sizes = arrayOf("A4", "A5")
        val orientations = arrayOf("عمودی", "افقی")
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(8), dp(18), 0) }
        val sizeSpinner = Spinner(this).apply { adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, sizes); setSelection(sizes.indexOf(doc.pageSize).coerceAtLeast(0)) }
        val orientationSpinner = Spinner(this).apply { adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, orientations); setSelection(if (doc.landscape) 1 else 0) }
        val margin = editText("حاشیه همه طرف‌ها (میلی‌متر)", doc.marginMm.toString(), true)
        val prefix = editText("پیش‌شماره این نوع سند", prefs.getString(if (doc.type == DocType.PREINVOICE) "prefix_pre" else "prefix_sales", if (doc.type == DocType.PREINVOICE) "P" else "F") ?: "")
        wrap.addView(label("اندازه صفحه")); wrap.addView(sizeSpinner)
        wrap.addView(label("جهت صفحه")); wrap.addView(orientationSpinner)
        wrap.addView(margin); wrap.addView(prefix)
        AlertDialog.Builder(this).setTitle("تنظیمات قالب جاری").setView(wrap)
            .setPositiveButton("اعمال") { _, _ ->
                doc.pageSize = sizes[sizeSpinner.selectedItemPosition]
                doc.landscape = orientationSpinner.selectedItemPosition == 1
                doc.marginMm = margin.text.toString().toFloatOrNull()?.coerceIn(0f, 40f) ?: doc.marginMm
                prefs.edit().putString(if (doc.type == DocType.PREINVOICE) "prefix_pre" else "prefix_sales", prefix.text.toString().ifBlank { if (doc.type == DocType.PREINVOICE) "P" else "F" }).apply()
                saveState(); refreshAll()
            }.setNegativeButton("انصراف", null).show()
    }
        private fun editCalculation() {
        val doc = currentDoc()
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(8), dp(18), 0) }
        val subtotal = editText("جمع ردیف‌ها (ریال)", doc.amountNumeric.ifBlank { "0" }, true)
        val discount = editText("تخفیف کل (مبلغ یا درصد)", doc.discountValue.toString(), true)
        val percent = CheckBox(this).apply { text = "تخفیف به‌صورت درصد"; isChecked = doc.discountIsPercent }
        val tax = editText("نرخ مالیات (%)", doc.taxPercent.toString(), true)
        wrap.addView(subtotal); wrap.addView(discount); wrap.addView(percent); wrap.addView(tax)
        AlertDialog.Builder(this).setTitle("محاسبه مبلغ فاکتور").setView(wrap)
            .setPositiveButton("محاسبه و درج") { _, _ ->
                val base = parseMoney(subtotal.text.toString()).coerceAtLeast(0.0)
                doc.discountValue = parseMoney(discount.text.toString()).coerceAtLeast(0.0)
                doc.discountIsPercent = percent.isChecked
                doc.taxPercent = tax.text.toString().toDoubleOrNull()?.coerceIn(0.0, 100.0) ?: doc.taxPercent
                val discountAmount = if (doc.discountIsPercent) (base * doc.discountValue / 100.0).coerceAtMost(base) else doc.discountValue.coerceAtMost(base)
                val taxable = (base - discountAmount).coerceAtLeast(0.0)
                val taxAmount = taxable * doc.taxPercent / 100.0
                val total = taxable + taxAmount
                doc.amountNumeric = total.toLong().toString()
                doc.amountWords = numberToPersianWords(total.toLong()) + " ریال"
                doc.fields.firstOrNull { it.id == "amount" }?.value = doc.amountNumeric
                doc.fields.firstOrNull { it.id == "amount_words" }?.value = doc.amountWords
                saveState(); refreshAll(); setStatus("مبلغ نهایی محاسبه و درج شد")
                AlertDialog.Builder(this).setTitle("نتیجه محاسبه")
                    .setMessage("جمع اولیه: ${base.toLong()} ریال\nتخفیف: ${discountAmount.toLong()} ریال\nمالیات: ${taxAmount.toLong()} ریال\nمبلغ نهایی: ${total.toLong()} ریال\n\n${doc.amountWords}")
                    .setPositiveButton("باشه", null).show()
            }.setNegativeButton("انصراف", null).show()
    }

    private fun parseMoney(s: String): Double = s.replace(",", "").replace("٬", "").replace("٫", ".").filter { it.isDigit() || it == '.' || it == '-' }.toDoubleOrNull() ?: 0.0

    private fun numberToPersianWords(value: Long): String {
        if (value == 0L) return "صفر"
        val ones = arrayOf("", "یک", "دو", "سه", "چهار", "پنج", "شش", "هفت", "هشت", "نه")
        val teens = arrayOf("ده", "یازده", "دوازده", "سیزده", "چهارده", "پانزده", "شانزده", "هفده", "هجده", "نوزده")
        val tens = arrayOf("", "", "بیست", "سی", "چهل", "پنجاه", "شصت", "هفتاد", "هشتاد", "نود")
        val hundreds = arrayOf("", "یکصد", "دویست", "سیصد", "چهارصد", "پانصد", "ششصد", "هفتصد", "هشتصد", "نهصد")
        fun under1000(n: Int): String {
            val parts = mutableListOf<String>(); val h = n / 100; val r = n % 100
            if (h > 0) parts.add(hundreds[h])
            when { r in 10..19 -> parts.add(teens[r - 10]); r >= 20 -> { parts.add(tens[r / 10]); if (r % 10 > 0) parts.add(ones[r % 10]) }; r in 1..9 -> parts.add(ones[r]) }
            return parts.joinToString(" و ")
        }
        val units = arrayOf("", "هزار", "میلیون", "میلیارد", "تریلیون")
        var n = value.coerceAtLeast(0); var group = 0; val parts = mutableListOf<String>()
        while (n > 0 && group < units.size) {
            val chunk = (n % 1000).toInt()
            if (chunk > 0) parts.add(under1000(chunk) + if (units[group].isNotEmpty()) " ${units[group]}" else "")
            n /= 1000; group++
        }
        return parts.asReversed().joinToString(" و ")
    }

    private fun saveTemplate() {
        val doc = currentDoc()
        val template = docToJson(doc).apply {
            put("number", ""); put("status", "پیش‌نویس"); put("buyer", ""); put("amountNumeric", ""); put("amountWords", "")
            val arr = optJSONArray("fields") ?: JSONArray()
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.put("value", "")
        }
        prefs.edit().putString(if (doc.type == DocType.PREINVOICE) "template_pre" else "template_sales", template.toString()).apply()
        setStatus("قالب جاری ذخیره شد؛ مقادیر سند پاک نشدند")
    }

    private fun restoreTemplate() {
        val doc = currentDoc()
        val raw = prefs.getString(if (doc.type == DocType.PREINVOICE) "template_pre" else "template_sales", null)
        if (raw.isNullOrBlank()) { toast("برای این نوع سند قالب ذخیره‌شده‌ای وجود ندارد"); return }
        AlertDialog.Builder(this).setTitle("بازگردانی قالب")
            .setItems(arrayOf("بازگردانی ظاهر و موقعیت‌ها با حفظ مقادیر جاری", "بازگردانی کامل قالب و پاک‌کردن مقادیر جاری")) { _, choice ->
                if (choice == 0) {
                    val saved = jsonToDoc(JSONObject(raw), doc.type)
                    val currentValues = doc.fields.associate { it.id to it.value }
                    doc.fields = saved.fields.onEach { f -> f.value = currentValues[f.id] ?: "" }.toMutableList()
                    doc.backgroundUri = saved.backgroundUri; doc.pageSize = saved.pageSize; doc.landscape = saved.landscape; doc.marginMm = saved.marginMm
                } else AlertDialog.Builder(this).setTitle("تأیید بازگردانی کامل")
                    .setMessage("مقادیر جاری سند با مقادیر قالب ذخیره‌شده جایگزین می‌شوند. ادامه می‌دهید؟")
                    .setNegativeButton("انصراف", null).setPositiveButton("بازگردانی کامل") { _, _ ->
                        val saved = jsonToDoc(JSONObject(raw), doc.type)
                        if (doc.type == DocType.PREINVOICE) preDoc = saved else salesDoc = saved
                        selectedFieldId = null; refreshAll(); setStatus("قالب کامل بازگردانی شد")
                    }.show()
                if (choice == 0) { selectedFieldId = null; refreshAll(); setStatus("قالب با حفظ مقادیر جاری بازگردانی شد") }
            }.setNegativeButton("انصراف", null).show()
    }
        private fun editTax() {
        val field = editText("نرخ مالیات بر ارزش افزوده (درصد)", currentDoc().taxPercent.toString(), true)
        AlertDialog.Builder(this).setTitle("تنظیم نرخ مالیات").setView(field)
            .setPositiveButton("ذخیره") { _, _ -> currentDoc().taxPercent = field.text.toString().toDoubleOrNull()?.coerceIn(0.0, 100.0) ?: 0.0; saveState(); setStatus("نرخ مالیات در سند جاری ذخیره شد") }
            .setNegativeButton("انصراف", null).show()
    }

    private fun pickBackground(pdf: Boolean) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = if (pdf) "application/pdf" else "image/*"
            if (pdf) putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/pdf"))
        }
        startActivityForResult(intent, if (pdf) launchPdfPicker else launchImagePicker)
    }

    @Deprecated("Legacy callback kept for compatibility with the minSdk-28 simple project.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: Exception) { }
        if (requestCode == launchImagePicker) {
            currentDoc().backgroundUri = uri.toString()
            saveState(); refreshCanvas(); setStatus("پس‌زمینه تصویر انتخاب شد")
        } else if (requestCode == launchPdfPicker) {
            choosePdfPage(uri)
        } else if (requestCode == launchBackupPicker) {
            restoreBackupFromUri(uri)
        }
    }

    private fun choosePdfPage(uri: Uri) {
        try {
            val pfd = contentResolver.openFileDescriptor(uri, "r") ?: throw Exception("فایل باز نشد")
            val renderer = android.graphics.pdf.PdfRenderer(pfd)
            if (renderer.pageCount == 0) { renderer.close(); pfd.close(); throw Exception("PDF صفحه ندارد") }
            val labels = Array(renderer.pageCount) { i -> "صفحه ${i + 1}" }
            AlertDialog.Builder(this).setTitle("انتخاب صفحه PDF برای قالب")
                .setItems(labels) { _, selected ->
                    try {
                        val page = renderer.openPage(selected)
                        val scale = min(3, max(2, 1800 / max(page.width, page.height)))
                        val bmp = Bitmap.createBitmap(page.width * scale, page.height * scale, Bitmap.Config.ARGB_8888)
                        val c = Canvas(bmp); c.drawColor(Color.WHITE)
                        page.render(bmp, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        page.close()
                        val savedUri = saveBitmapToMediaStore(bmp, "baran_template_${System.currentTimeMillis()}.png", "image/png")
                        if (savedUri != null) {
                            currentDoc().backgroundUri = savedUri.toString()
                            saveState(); refreshCanvas(); setStatus("صفحه ${selected + 1} از PDF به‌عنوان پس‌زمینه انتخاب شد")
                        } else toast("ذخیره صفحه انتخاب‌شده ناموفق بود")
                        bmp.recycle()
                    } catch (e: Exception) { toast("خواندن صفحه PDF ناموفق بود: ${e.message ?: "خطا"}") }
                    finally { renderer.close(); pfd.close() }
                }.setOnCancelListener { renderer.close(); pfd.close() }.show()
        } catch (e: Exception) { toast("خواندن PDF ناموفق بود: ${e.message ?: "خطا"}") }
    }

    private fun exportPdf(doc: InvoiceDoc, share: Boolean = false) {
        try {
            val width = if (doc.pageSize == "A4") 595 else 420
            val height = if (doc.pageSize == "A4") 842 else 595
            val w = if (doc.landscape) height else width
            val h = if (doc.landscape) width else height
            val pdf = PdfDocument()
            val page = pdf.startPage(PdfDocument.PageInfo.Builder(w, h, 1).create())
            drawDocument(page.canvas, doc, w.toFloat(), h.toFloat(), false)
            pdf.finishPage(page)
            val bytes = ByteArrayOutputStream(); pdf.writeTo(bytes); pdf.close()
            val uri = saveBytesToMediaStore(bytes.toByteArray(), outputName(doc, "pdf"), "application/pdf")
            if (uri != null) {
                setStatus("PDF ذخیره شد")
                if (share) shareUri(uri, "application/pdf", outputName(doc, "pdf"))
                else AlertDialog.Builder(this).setTitle("خروجی آماده است").setMessage("فایل PDF در پوشه Downloads ذخیره شد.\n${outputName(doc, "pdf")}")
                    .setPositiveButton("اشتراک‌گذاری") { _, _ -> shareUri(uri, "application/pdf", outputName(doc, "pdf")) }.setNegativeButton("باشه", null).show()
            } else toast("ذخیره PDF ناموفق بود")
        } catch (e: Exception) { toast("ساخت PDF ناموفق بود: ${e.message}") }
    }
        private fun chooseJpgQuality(doc: InvoiceDoc) {
        AlertDialog.Builder(this).setTitle("کیفیت خروجی JPG")
            .setItems(arrayOf("استاندارد", "کیفیت بالا برای چاپ")) { _, which -> exportJpg(doc, which == 1) }.setNegativeButton("انصراف", null).show()
    }

    private fun exportJpg(doc: InvoiceDoc, highQuality: Boolean = false) {
        try {
            val multiplier = if (highQuality) 2 else 1
            val width = (if (doc.pageSize == "A4") 1240 else 874) * multiplier
            val height = (if (doc.pageSize == "A4") 1754 else 1240) * multiplier
            val w = if (doc.landscape) height else width
            val h = if (doc.landscape) width else height
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap); canvas.drawColor(Color.WHITE)
            drawDocument(canvas, doc, w.toFloat(), h.toFloat(), true)
            val bytes = ByteArrayOutputStream(); bitmap.compress(Bitmap.CompressFormat.JPEG, if (highQuality) 96 else 84, bytes)
            val uri = saveBytesToMediaStore(bytes.toByteArray(), outputName(doc, "jpg"), "image/jpeg")
            bitmap.recycle()
            if (uri != null) AlertDialog.Builder(this).setTitle("خروجی JPG آماده است")
                .setMessage("تصویر در پوشه Downloads ذخیره شد.\n${outputName(doc, "jpg")}")
                .setPositiveButton("اشتراک‌گذاری") { _, _ -> shareUri(uri, "image/jpeg", outputName(doc, "jpg")) }
                .setNegativeButton("باشه", null).show()
            else toast("ذخیره JPG ناموفق بود")
        } catch (e: Exception) { toast("ساخت JPG ناموفق بود: ${e.message}") }
    }

    private fun drawDocument(canvas: Canvas, doc: InvoiceDoc, width: Float, height: Float, highRes: Boolean) {
        val bg = decodeBackground(doc.backgroundUri)
        if (bg != null) canvas.drawBitmap(bg, null, RectF(0f, 0f, width, height), Paint(Paint.ANTI_ALIAS_FLAG))
        val scale = width / 100f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = INK; textSize = (if (highRes) 22f else 10f); typeface = Typeface.create("sans-serif", Typeface.NORMAL) }
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = BLUE; textSize = if (highRes) 38f else 18f; typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER }
        if (bg == null) {
            canvas.drawText(if (doc.type == DocType.PREINVOICE) "پیش‌فاکتور" else "فاکتور فروش", width / 2f, height * .075f, titlePaint)
            paint.color = 0xFFB7C7DA.toInt(); paint.style = Paint.Style.STROKE; paint.strokeWidth = if (highRes) 2f else 1f
            canvas.drawRect(width * .04f, height * .04f, width * .96f, height * .96f, paint); paint.style = Paint.Style.FILL; paint.color = INK
        }
        doc.fields.filter { it.value.isNotBlank() }.forEach { f ->
            paint.color = INK
            paint.textSize = (if (highRes) 2f else .85f) * f.fontSize
            paint.typeface = if (f.bold) Typeface.create("sans-serif", Typeface.BOLD) else Typeface.create("sans-serif", Typeface.NORMAL)
            paint.textAlign = Paint.Align.RIGHT
            val x = width * (f.x + f.w) / 100f
            val y = height * (f.y + f.h * .72f) / 100f
            var text = f.value
            if (f.numeric && f.thousands) text = addThousandsSeparator(text)
            canvas.save(); canvas.clipRect(width * f.x / 100f, height * f.y / 100f, width * (f.x + f.w) / 100f, height * (f.y + f.h) / 100f)
            canvas.drawText(text, x, y, paint); canvas.restore()
        }
        bg?.recycle()
    }

    private fun outputName(doc: InvoiceDoc, ext: String): String {
        val kind = if (doc.type == DocType.PREINVOICE) "پیش‌فاکتور" else "فاکتور فروش"
        val buyer = doc.buyer.ifBlank { "بدون‌نام" }.replace(Regex("[\\\\/:*?\"<>|]"), "_")
        val number = doc.number.ifBlank { "پیش‌نویس" }
        return "$kind-$buyer-$number.$ext"
    }

    private fun saveBytesToMediaStore(bytes: ByteArray, name: String, mime: String): Uri? {
        val resolver = contentResolver
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                val isImage = mime.startsWith("image/")
                put(MediaStore.MediaColumns.RELATIVE_PATH, if (isImage) "Pictures/FaktornevisBaran" else "Download/FaktornevisBaran")
            }
            val collection = if (mime.startsWith("image/")) MediaStore.Images.Media.EXTERNAL_CONTENT_URI else MediaStore.Downloads.EXTERNAL_CONTENT_URI
            val uri = resolver.insert(collection, values) ?: return null
            resolver.openOutputStream(uri)?.use { it.write(bytes) } ?: return null
            return uri
        }
        return try {
            val dir = java.io.File(getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS), "FaktornevisBaran").apply { mkdirs() }
            val file = java.io.File(dir, name)
            file.writeBytes(bytes)
            androidx.core.content.FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
        } catch (_: Exception) { null }
    }

    private fun saveBitmapToMediaStore(bitmap: Bitmap, name: String, mime: String): Uri? {
        val bytes = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, bytes)
        return saveBytesToMediaStore(bytes.toByteArray(), name, mime)
    }

    private fun shareUri(uri: Uri, mime: String, title: String) {
        val intent = Intent(Intent.ACTION_SEND).apply { type = mime; putExtra(Intent.EXTRA_STREAM, uri); putExtra(Intent.EXTRA_SUBJECT, title); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        startActivity(Intent.createChooser(intent, "اشتراک‌گذاری سند"))
    }
    
private fun pickBackupRestore() {
    val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
        addCategory(Intent.CATEGORY_OPENABLE)
        type = "application/json"
    }
    startActivityForResult(intent, launchBackupPicker)
}

private fun restoreBackupFromUri(uri: Uri) {
    try {
        val raw = contentResolver.openInputStream(uri)
            ?.bufferedReader(Charsets.UTF_8)
            ?.use { it.readText() }
            ?: throw Exception("فایل قابل خواندن نیست")

        val root = JSONObject(raw)

        if (root.has("preinvoice") && root.has("salesInvoice")) {
            preDoc = jsonToDoc(
                root.getJSONObject("preinvoice"),
                DocType.PREINVOICE
            )
            salesDoc = jsonToDoc(
                root.getJSONObject("salesInvoice"),
                DocType.SALES_INVOICE
            )
            activeType = runCatching {
                DocType.valueOf(root.optString("activeType", "PREINVOICE"))
            }.getOrDefault(DocType.PREINVOICE)
        } else if (root.has("pre") && root.has("sales")) {
            preDoc = jsonToDoc(
                root.getJSONObject("pre"),
                DocType.PREINVOICE
            )
            salesDoc = jsonToDoc(
                root.getJSONObject("sales"),
                DocType.SALES_INVOICE
            )
            activeType = runCatching {
                DocType.valueOf(root.optString("active", "PREINVOICE"))
            }.getOrDefault(DocType.PREINVOICE)
        } else {
            throw Exception("ساختار فایل پشتیبان معتبر نیست")
        }

        selectedFieldId = null
        saveState()
        refreshAll()
        setStatus("بازیابی پشتیبان انجام شد")
    } catch (e: Exception) {
        toast("بازیابی ناموفق بود: ${e.message ?: "فایل نامعتبر"}")
    }
}

    private fun exportBackup() {
        val data = JSONObject().apply { put("preinvoice", docToJson(preDoc)); put("salesInvoice", docToJson(salesDoc)); put("activeType", activeType.name) }.toString(2)
        val uri = saveBytesToMediaStore(data.toByteArray(Charsets.UTF_8), "FaktornevisBaran-backup-${System.currentTimeMillis()}.json", "application/json")
        if (uri != null) AlertDialog.Builder(this).setTitle("پشتیبان آماده شد").setMessage("نسخه پشتیبان در پوشه Downloads ذخیره شد.")
            .setPositiveButton("اشتراک‌گذاری") { _, _ -> shareUri(uri, "application/json", "پشتیبان فاکتورنویس باران") }.setNegativeButton("باشه", null).show()
    }

    private fun exitApp() {
        if (hasUnsavedChanges()) AlertDialog.Builder(this).setTitle("خروج از برنامه")
            .setMessage("اطلاعات جاری به‌صورت محلی ذخیره شده‌اند. خارج می‌شوید؟")
            .setNegativeButton("ادامه کار", null).setPositiveButton("خروج") { _, _ -> saveState(); finish() }.show()
        else finish()
    }

    private fun hasUnsavedChanges() = currentDoc().fields.any { it.value.isNotBlank() }

    private fun loadState() {
        try {
            val raw = prefs.getString("state", null)
            if (raw.isNullOrBlank()) { preDoc = newDoc(DocType.PREINVOICE); salesDoc = newDoc(DocType.SALES_INVOICE); return }
            val root = JSONObject(raw)
            preDoc = jsonToDoc(root.getJSONObject("pre"), DocType.PREINVOICE)
            salesDoc = jsonToDoc(root.getJSONObject("sales"), DocType.SALES_INVOICE)
            activeType = runCatching { DocType.valueOf(root.optString("active", "PREINVOICE")) }.getOrDefault(DocType.PREINVOICE)
        } catch (_: Exception) { preDoc = newDoc(DocType.PREINVOICE); salesDoc = newDoc(DocType.SALES_INVOICE) }
    }

    private fun saveState() {
        try {
            prefs.edit().putString("state", JSONObject().apply {
                put("pre", docToJson(preDoc)); put("sales", docToJson(salesDoc)); put("active", activeType.name)
            }.toString()).apply()
        } catch (_: Exception) { }
    }

    private fun docToJson(doc: InvoiceDoc) = JSONObject().apply {
        put("id", doc.id); put("type", doc.type.name); put("buyer", doc.buyer); put("date", doc.date); put("number", doc.number); put("status", doc.status)
        put("pageSize", doc.pageSize); put("landscape", doc.landscape); put("backgroundUri", doc.backgroundUri); put("marginMm", doc.marginMm)
        put("taxPercent", doc.taxPercent); put("discountValue", doc.discountValue); put("discountIsPercent", doc.discountIsPercent); put("amountNumeric", doc.amountNumeric); put("amountWords", doc.amountWords)
        val arr = JSONArray(); doc.fields.forEach { f -> arr.put(JSONObject().apply {
            put("id", f.id); put("internalName", f.internalName); put("value", f.value); put("x", f.x); put("y", f.y); put("w", f.w); put("h", f.h); put("fontSize", f.fontSize)
            put("bold", f.bold); put("required", f.required); put("numeric", f.numeric); put("thousands", f.thousands); put("locked", f.locked)
        }) }; put("fields", arr)
    }

    private fun jsonToDoc(o: JSONObject, fallbackType: DocType): InvoiceDoc {
        val doc = InvoiceDoc(o.optString("id", java.util.UUID.randomUUID().toString()), fallbackType)
        doc.buyer = o.optString("buyer", ""); doc.date = o.optString("date", jalaliToday()); doc.number = o.optString("number", ""); doc.status = o.optString("status", "پیش‌نویس")
        doc.pageSize = o.optString("pageSize", "A4"); doc.landscape = o.optBoolean("landscape", false); doc.backgroundUri = o.optString("backgroundUri", ""); doc.marginMm = o.optDouble("marginMm", 10.0).toFloat()
        doc.taxPercent = o.optDouble("taxPercent", 0.0); doc.discountValue = o.optDouble("discountValue", 0.0); doc.discountIsPercent = o.optBoolean("discountIsPercent", false); doc.amountNumeric = o.optString("amountNumeric", ""); doc.amountWords = o.optString("amountWords", "")
        val arr = o.optJSONArray("fields") ?: JSONArray()
        for (i in 0 until arr.length()) {
            val f = arr.optJSONObject(i) ?: continue
            doc.fields.add(InvoiceField(f.optString("id", java.util.UUID.randomUUID().toString()), f.optString("internalName", "فیلد"), f.optString("value", ""), f.optDouble("x", 8.0).toFloat(), f.optDouble("y", 12.0).toFloat(), f.optDouble("w", 40.0).toFloat(), f.optDouble("h", 5.0).toFloat(), f.optDouble("fontSize", 12.0).toFloat(), f.optBoolean("bold", false), f.optBoolean("required", false), f.optBoolean("numeric", false), f.optBoolean("thousands", false), f.optBoolean("locked", false)))
        }
        if (doc.fields.isEmpty()) doc.fields = newDoc(fallbackType).fields
        return doc
    }

    private fun decodeBackground(value: String): Bitmap? {
        if (value.isBlank()) return null
        return try { contentResolver.openInputStream(Uri.parse(value))?.use { BitmapFactory.decodeStream(it) } } catch (_: Exception) { null }
    }

    private fun jalaliToday(): String {
        val c = Calendar.getInstance(); val gYear = c.get(Calendar.YEAR); val gMonth = c.get(Calendar.MONTH) + 1; val gDay = c.get(Calendar.DAY_OF_MONTH)
        val gy = gYear - 1600; val gm = gMonth - 1; val gd = gDay - 1
        val gdm = intArrayOf(0,31,59,90,120,151,181,212,243,273,304,334)
        var gDayNo = 365 * gy + (gy + 3) / 4 - (gy + 99) / 100 + (gy + 399) / 400 + gdm[gm] + gd
        if (gm > 1 && ((gYear % 4 == 0 && gYear % 100 != 0) || gYear % 400 == 0)) gDayNo++
        var jDayNo = gDayNo - 79
        val jNp = jDayNo / 12053; jDayNo %= 12053
        var jy = 979 + 33 * jNp + 4 * (jDayNo / 1461); jDayNo %= 1461
        if (jDayNo >= 366) { jy += (jDayNo - 1) / 365; jDayNo = (jDayNo - 1) % 365 }
        val jm: Int; val jd: Int
        if (jDayNo < 186) { jm = 1 + jDayNo / 31; jd = 1 + jDayNo % 31 }
        else { jm = 7 + (jDayNo - 186) / 30; jd = 1 + (jDayNo - 186) % 30 }
        return "%04d/%02d/%02d".format(Locale.US, jy, jm, jd)
    }

    private fun addThousandsSeparator(s: String): String {
        val digits = s.filter { it.isDigit() }
        if (digits.isBlank()) return s
        return digits.reversed().chunked(3).joinToString(",").reversed()
    }

    private fun shownValue(f: InvoiceField): String = if (f.numeric && f.thousands) addThousandsSeparator(f.value) else f.value

    private fun editText(hintText: String, initial: String, numeric: Boolean = false): EditText = EditText(this).apply {
        hint = hintText; setText(initial); textSize = 14f; setTextColor(INK); setHintTextColor(MUTED); isSingleLine = !numeric
        if (numeric) inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
        setPadding(dp(8), dp(4), dp(8), dp(4))
    }
    private fun label(text: String) = TextView(this).apply { this.text = text; setTextColor(MUTED); textSize = 12f; setPadding(0, dp(4), 0, 0) }
    private fun button(text: String, bg: Int, fg: Int, action: () -> Unit): Button = Button(this).apply {
        this.text = text; textSize = 11f; isAllCaps = false; setTextColor(fg); background = rounded(bg, 10, if (bg == WHITE) 0xFFD6E2F0.toInt() else bg)
        minHeight = 0; minimumHeight = 0; minWidth = 0; minimumWidth = 0; setPadding(dp(3), 0, dp(3), 0)
        setOnClickListener { action() }
    }
    private fun rounded(color: Int, radius: Int, stroke: Int = color): android.graphics.drawable.GradientDrawable = android.graphics.drawable.GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat(); setStroke(dp(1), stroke)
    }
    private fun weighted() = LinearLayout.LayoutParams(0, -1, 1f).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) }
    private fun smallWeighted() = LinearLayout.LayoutParams(0, -1, 1f).apply { setMargins(dp(1), dp(1), dp(1), dp(1)) }
    private fun dp(v: Int) = (v * resources.displayMetrics.density + 0.5f).toInt()
    private fun setStatus(s: String) { statusTextOrToast(s) }
    private fun statusTextOrToast(s: String) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show() }
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private inner class InvoiceCanvas : View(this@MainActivity) {
        private val paper = Paint(Paint.ANTI_ALIAS_FLAG)
        private var pageRect = RectF()
        private var longPressRunnable: Runnable? = null
        init { setBackgroundColor(0xFFE0EAF5.toInt()); isClickable = true }
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val doc = currentDoc()
            val ratio = if (doc.pageSize == "A4") (if (doc.landscape) 297f / 210f else 210f / 297f) else (if (doc.landscape) 210f / 148f else 148f / 210f)
            val availableW = width - dp(18); val availableH = height - dp(12)
            var pw = availableW.toFloat(); var ph = pw / ratio
            if (ph > availableH) { ph = availableH.toFloat(); pw = ph * ratio }
            val left = (width - pw) / 2f; val top = (height - ph) / 2f
            pageRect = RectF(left, top, left + pw, top + ph)
            paper.color = WHITE; paper.style = Paint.Style.FILL; canvas.drawRoundRect(pageRect, dp(3).toFloat(), dp(3).toFloat(), paper)
            loadedBackground?.let { canvas.drawBitmap(it, null, pageRect, paper) }
            if (loadedBackground == null) {
                paper.color = BLUE; paper.textSize = min(pw * .045f, dp(20).toFloat()); paper.typeface = Typeface.DEFAULT_BOLD; paper.textAlign = Paint.Align.CENTER
                canvas.drawText(if (doc.type == DocType.PREINVOICE) "پیش‌فاکتور" else "فاکتور فروش", pageRect.centerX(), pageRect.top + ph * .08f, paper)
                paper.color = 0xFFD0DBE8.toInt(); paper.style = Paint.Style.STROKE; paper.strokeWidth = dp(1).toFloat(); canvas.drawRect(pageRect, paper); paper.style = Paint.Style.FILL
            }
            doc.fields.forEach { f ->
                val r = RectF(pageRect.left + pw * f.x / 100f, pageRect.top + ph * f.y / 100f, pageRect.left + pw * (f.x + f.w) / 100f, pageRect.top + ph * (f.y + f.h) / 100f)
                paper.color = if (f.id == selectedFieldId) 0x553A8BE8 else 0x22FFFFFF; paper.style = Paint.Style.FILL; canvas.drawRect(r, paper)
                paper.color = if (f.id == selectedFieldId) BLUE else 0xFFB6C5D8.toInt(); paper.style = Paint.Style.STROKE; paper.strokeWidth = if (f.id == selectedFieldId) dp(2).toFloat() else dp(1).toFloat(); canvas.drawRect(r, paper); paper.style = Paint.Style.FILL
                paper.color = INK; paper.textSize = max(dp(9).toFloat(), min(r.height() * .65f, f.fontSize * resources.displayMetrics.scaledDensity)); paper.typeface = if (f.bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                paper.textAlign = Paint.Align.RIGHT
                val text = shownValue(f).ifBlank { f.internalName }
                canvas.save(); canvas.clipRect(r); canvas.drawText(text, r.right - dp(3), r.centerY() + paper.textSize * .35f, paper); canvas.restore()
            }
        }
        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    touchStartX = event.x; touchStartY = event.y; dragArmed = false
                    val doc = currentDoc(); val f = doc.fields.asReversed().firstOrNull { hit(it, event.x, event.y) }
                    dragFieldId = f?.id
                    if (f != null) { selectedFieldId = f.id; refreshFieldPanel(); invalidate() }
                    longPressRunnable = Runnable { dragArmed = true; if (dragFieldId != null) toast("حالت جابه‌جایی فعال شد") }
                    handler.postDelayed(longPressRunnable!!, 1000)
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (dragArmed && !lockedAll) {
                        val f = currentDoc().fields.firstOrNull { it.id == dragFieldId }
                        if (f != null && !f.locked && pageRect.width() > 0 && pageRect.height() > 0) {
                            f.x = (f.x + (event.x - touchStartX) / pageRect.width() * 100f).coerceIn(0f, 100f - f.w)
                            f.y = (f.y + (event.y - touchStartY) / pageRect.height() * 100f).coerceIn(0f, 100f - f.h)
                            touchStartX = event.x; touchStartY = event.y; invalidate()
                        }
                    }
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    longPressRunnable?.let { handler.removeCallbacks(it) }
                    if (dragArmed) saveState()
                    dragArmed = false; dragFieldId = null
                    return true
                }
            }
            return true
        }
        private fun hit(f: InvoiceField, x: Float, y: Float): Boolean {
            val pw = pageRect.width(); val ph = pageRect.height()
            val r = RectF(pageRect.left + pw * f.x / 100f, pageRect.top + ph * f.y / 100f, pageRect.left + pw * (f.x + f.w) / 100f, pageRect.top + ph * (f.y + f.h) / 100f)
            return r.contains(x, y)
        }
    }
}
