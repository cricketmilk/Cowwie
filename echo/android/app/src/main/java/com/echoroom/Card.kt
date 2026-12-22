package com.echoroom

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.content.FileProvider
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.io.File

/** The share card: the title art, the room's QR code and its address, ready for Quick Share. */
object Card {
    private const val W = 1080
    private const val H = 1350

    fun draw(context: Context, address: String, tag: String): Bitmap {
        val cream = Color.rgb(234, 217, 184)
        val red = Color.rgb(229, 40, 58)
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.BLACK)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        // The title art across the top: 600 x 320, drawn 1000 wide.
        val hero = BitmapFactory.decodeResource(context.resources, R.drawable.hero)
        c.drawBitmap(hero, null, RectF(40f, 30f, 1040f, 30f + 1000f * hero.height / hero.width), p)

        // Dark squares on a cream field with a four-square margin: the form every scanner reads.
        val hints = mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 4)
        val m = QRCodeWriter().encode("https://$address", BarcodeFormat.QR_CODE, 0, 0, hints)
        val cell = 520 / m.width
        val side = cell * m.width
        val ox = (W - side) / 2f
        val oy = 590f + (520 - side) / 2f
        p.color = cream; c.drawRoundRect(RectF(ox - 10, oy - 10, ox + side + 10, oy + side + 10), 28f, 28f, p)
        p.color = Color.BLACK; p.isAntiAlias = false
        for (y in 0 until m.height) for (x in 0 until m.width) {
            if (m[x, y]) c.drawRect(ox + x * cell, oy + y * cell, ox + (x + 1) * cell, oy + (y + 1) * cell, p)
        }
        p.isAntiAlias = true

        val bold = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        centred(c, p, address, 70f, 1215f, cream, bold)
        centred(c, p, "no app  \u2726  no account  \u2726  it all fades", 30f, 1285f, red, bold)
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
        file.outputStream().use { draw(context, address, tag).compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri = FileProvider.getUriForFile(context, "com.echoroom.files", file)
        val send = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, "Share the card").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
