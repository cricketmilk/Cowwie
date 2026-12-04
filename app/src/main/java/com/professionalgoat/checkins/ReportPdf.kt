package com.professionalgoat.checkins

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.pdf.PdfDocument
import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONObject
import java.io.File
import kotlin.math.ceil

/**
 * Turns one of [CheckInReport]'s pages into a US Letter PDF, so what a manager
 * or a director receives is an attachment every mail system lets through and
 * every device opens the same way. The page is laid out in a WebView that is
 * never shown, at a fixed desk-sized width, and drawn onto PDF pages that
 * break between table rows and sections rather than through them.
 */
object ReportPdf {

    private const val PAGE_W = 612   // points: 8.5 x 11 in
    private const val PAGE_H = 792
    private const val MARGIN = 40
    private const val CSS_WIDTH = 900 // the width the report is laid out at, in CSS px
    private const val TIMEOUT_MS = 8000L

    /** Call once before any WebView exists in the process, or a tall page draws only its top. */
    fun prepare() {
        try { WebView.enableSlowWholeDocumentDraw() } catch (_: Exception) { }
    }

    /** Main thread. [onDone] gets the written file, or null when the page could not be rendered. */
    @SuppressLint("SetJavaScriptEnabled")
    fun render(context: Context, html: String, out: File, onDone: (File?) -> Unit) {
        val main = Handler(Looper.getMainLooper())
        var finished = false
        var web: WebView? = null
        fun finish(file: File?) {
            if (finished) return
            finished = true
            try { web?.destroy() } catch (_: Exception) { }
            onDone(file)
        }
        try {
            val density = context.resources.displayMetrics.density
            val widthPx = (CSS_WIDTH * density).toInt()
            val wv = WebView(context).also { web = it }
            wv.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
            // Our own page, already escaped; scripts are on only so the page can be measured.
            wv.settings.javaScriptEnabled = true
            wv.settings.blockNetworkLoads = true
            wv.settings.allowFileAccess = false
            wv.settings.allowContentAccess = false
            wv.settings.textZoom = 100
            fun layout(heightPx: Int) {
                wv.measure(
                    View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY),
                )
                wv.layout(0, 0, widthPx, heightPx)
            }
            layout((PAGE_H * 2 * density).toInt())

            wv.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String?) {
                    main.postDelayed({
                        if (finished) return@postDelayed
                        view.evaluateJavascript(MEASURE_JS) { result ->
                            try {
                                val o = JSONObject(result)
                                val heightCss = o.getDouble("h")
                                val breaksArr = o.getJSONArray("b")
                                val breaks = (0 until breaksArr.length()).map { breaksArr.getDouble(it) * density }
                                val heightPx = ceil(heightCss * density).toInt().coerceAtLeast(1)
                                layout(heightPx)
                                main.postDelayed({
                                    if (finished) return@postDelayed
                                    try {
                                        draw(view, widthPx, heightPx, breaks, out)
                                        finish(out)
                                    } catch (_: Exception) {
                                        finish(null)
                                    }
                                }, 200)
                            } catch (_: Exception) {
                                finish(null)
                            }
                        }
                    }, 250)
                }
            }
            // On paper the sheet has the page's margins, not its own.
            val forPaper = html.replace("</head>", "<style>.sheet{max-width:none;padding:0}.scroll{overflow:visible}</style></head>")
            wv.loadDataWithBaseURL(null, forPaper, "text/html", "utf-8", null)
            main.postDelayed({ finish(null) }, TIMEOUT_MS)
        } catch (_: Exception) {
            finish(null)
        }
    }

    private fun draw(view: WebView, widthPx: Int, heightPx: Int, breaks: List<Double>, out: File) {
        val scale = (PAGE_W - 2 * MARGIN).toFloat() / widthPx
        val pageContentPx = (PAGE_H - 2 * MARGIN) / scale
        val starts = pageStarts(heightPx.toDouble(), pageContentPx.toDouble(), breaks)
        val doc = PdfDocument()
        try {
            starts.forEachIndexed { i, start ->
                val end = starts.getOrNull(i + 1) ?: heightPx.toDouble()
                val page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, i + 1).create())
                val c = page.canvas
                c.translate(MARGIN.toFloat(), MARGIN.toFloat())
                c.scale(scale, scale)
                c.clipRect(0f, 0f, widthPx.toFloat(), (end - start).toFloat())
                c.translate(0f, -start.toFloat())
                view.draw(c)
                doc.finishPage(page)
            }
            out.parentFile?.mkdirs()
            out.outputStream().use { doc.writeTo(it) }
        } finally {
            doc.close()
        }
    }

    /**
     * Where each page starts. A page ends at the last safe break that fits; a
     * block taller than a whole page is the only thing ever cut through.
     */
    internal fun pageStarts(total: Double, page: Double, breaks: List<Double>): List<Double> {
        val starts = mutableListOf(0.0)
        val sorted = breaks.sorted()
        var pos = 0.0
        while (total - pos > page + 0.5) {
            val limit = pos + page
            val next = sorted.lastOrNull { it > pos + page * 0.25 && it <= limit } ?: limit
            starts += next
            pos = next
        }
        return starts
    }

    /** Document height and the tops of everything a page may start with, in CSS px. */
    private const val MEASURE_JS = """(function(){
  var y=window.scrollY||0,b=[];
  document.querySelectorAll('tbody tr + tr, section, .summary, .method, footer').forEach(function(e){b.push(e.getBoundingClientRect().top+y);});
  return {h:Math.max(document.documentElement.scrollHeight,document.body.scrollHeight),b:b};
})()"""
}
