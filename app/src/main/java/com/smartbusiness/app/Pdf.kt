package com.smartbusiness.app

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream

fun shareFile(ctx: Context, f: File, mime: String, subject: String, email: String? = null, text: String = "") {
    val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", f)
    val i = Intent(Intent.ACTION_SEND).apply {
        type = mime
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, subject)
        putExtra(Intent.EXTRA_TEXT, text)
        if (!email.isNullOrBlank()) putExtra(Intent.EXTRA_EMAIL, arrayOf(email))
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    ctx.startActivity(Intent.createChooser(i, subject))
}

object Pdf {
    fun make(ctx: Context, s: Sale, invoice: Boolean): File {
        val doc = PdfDocument()
        val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, 1).create())
        val c = page.canvas
        val p = Paint().apply { isAntiAlias = true }
        fun t(x: Float, y: Float, txt: String, size: Float = 12f, bold: Boolean = false, col: Int = Color.BLACK, right: Boolean = false) {
            p.textSize = size; p.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            p.color = col; p.textAlign = if (right) Paint.Align.RIGHT else Paint.Align.LEFT
            c.drawText(txt, x, y, p)
        }
        val num = (s.id % 100000).toString().padStart(5, '0')
        p.color = Color.parseColor("#1565C0"); c.drawRect(0f, 0f, 595f, 100f, p)
        t(40f, 50f, Store.shop.value, 26f, true, Color.WHITE)
        if (Store.shopPhone.value.isNotBlank()) t(40f, 75f, "Tél : ${Store.shopPhone.value}", 13f, false, Color.WHITE)
        t(555f, 55f, if (invoice) "FACTURE" else "REÇU", 24f, true, Color.parseColor("#FFB300"), true)
        t(40f, 140f, (if (invoice) "Facture" else "Reçu") + " N° $num", 14f, true)
        t(40f, 160f, "Date : ${dt(s.date)}")
        t(40f, 180f, "Client : ${s.customer.ifBlank { "Client comptoir" }}" + if (s.phone.isNotBlank()) "  (${s.phone})" else "")
        p.color = Color.parseColor("#E3F2FD"); c.drawRect(40f, 215f, 555f, 245f, p)
        t(48f, 235f, "Désignation", 13f, true); t(330f, 235f, "Qté", 13f, true, right = true)
        t(440f, 235f, "Prix unit.", 13f, true, right = true); t(547f, 235f, "Total", 13f, true, right = true)
        t(48f, 270f, s.product); t(330f, 270f, s.qty.toString(), right = true)
        t(440f, 270f, money(s.price), right = true); t(547f, 270f, money(s.total), right = true)
        p.color = Color.LTGRAY; c.drawLine(40f, 290f, 555f, 290f, p)
        t(440f, 325f, "TOTAL :", 15f, true, right = true); t(547f, 325f, money(s.total), 15f, true, right = true)
        t(440f, 350f, "Payé :", 13f, right = true); t(547f, 350f, money(s.paid), 13f, right = true)
        val rest = s.total - s.paid
        if (rest > 0.001) { t(440f, 375f, "Reste à payer :", 13f, true, Color.RED, true); t(547f, 375f, money(rest), 13f, true, Color.RED, true) }
        else t(547f, 375f, "SOLDÉ", 14f, true, Color.parseColor("#2E7D32"), true)
        t(297f, 800f, "Merci de votre confiance !  —  Smart Business", 12f, false, Color.GRAY).also { }
        doc.finishPage(page)
        val dir = File(ctx.cacheDir, "pdf").apply { mkdirs() }
        val f = File(dir, (if (invoice) "Facture_" else "Recu_") + num + ".pdf")
        FileOutputStream(f).use { doc.writeTo(it) }
        doc.close()
        return f
    }
}
