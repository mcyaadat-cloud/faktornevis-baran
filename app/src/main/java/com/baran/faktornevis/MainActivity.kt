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
