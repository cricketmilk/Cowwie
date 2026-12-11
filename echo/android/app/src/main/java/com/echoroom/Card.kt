package com.echoroom

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import androidx.core.content.FileProvider
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.io.File

/** The share card: the same stark picture lure/card.html makes, ready for Quick Share. */
object Card {
    private const val W = 1080
    private const val H = 1350

    fun draw(address: String, tag: String): Bitmap {
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.rgb(5, 6, 5))
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.MONOSPACE }

        p.color = Color.rgb(138, 147, 134); p.textSize = 34f
        p.textAlign = Paint.Align.LEFT; c.drawText("[$tag]", 70f, 110f, p)
        p.textAlign = Paint.Align.RIGHT; c.drawText("// LOCAL", 1010f, 110f, p)

        val bold = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        centred(c, p, "SIGNAL INTERCEPTED", 96f, 270f, Color.WHITE, bold)
        p.color = Color.rgb(42, 47, 41); c.drawRect(70f, 320f, 1010f, 322f, p)

        // Dark squares on a white field with a four-square margin: the form every scanner reads.
        val hints = mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 4)
        val m = QRCodeWriter().encode("https://$address", BarcodeFormat.QR_CODE, 0, 0, hints)
        val cell = 640 / m.width
        val side = cell * m.width
        val ox = (W - side) / 2f
        val oy = 380f + (640 - side) / 2f
        p.color = Color.WHITE; c.drawRect(ox, oy, ox + side, oy + side, p)
        p.color = Color.BLACK; p.isAntiAlias = false
        for (y in 0 until m.height) for (x in 0 until m.width) {
            if (m[x, y]) c.drawRect(ox + x * cell, oy + y * cell, ox + (x + 1) * cell, oy + (y + 1) * cell, p)
        }
        p.isAntiAlias = true

        centred(c, p, "JOIN LOCAL FREQUENCY", 44f, 1120f, Color.rgb(213, 221, 208), Typeface.MONOSPACE)
        centred(c, p, address, 72f, 1215f, Color.WHITE, bold)
        centred(c, p, "NO APP. NO ACCOUNT. MESSAGES DECAY.", 28f, 1290f, Color.rgb(138, 147, 134), Typeface.MONOSPACE)
        return bmp
    }

    /** Draws one line centred, shrinking it until it fits the card's width. */
    private fun centred(c: Canvas, p: Paint, text: String, size: Float, y: Float, color: Int, face: Typeface) {
        p.typeface = face; p.color = color; p.textAlign = Paint.Align.CENTER; p.textSize = size
        while (p.measureText(text) > 940f && p.textSize > 14f) p.textSize -= 2f
        c.drawText(text, W / 2f, y, p)
    }

    fun share(context: Context, address: String, tag: String) {
        val dir = File(context.cacheDir, "cards").apply { mkdirs() }
        val file = File(dir, "signal-card.png")
        file.outputStream().use { draw(address, tag).compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri = FileProvider.getUriForFile(context, "com.echoroom.files", file)
        val send = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, "Share the card").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
