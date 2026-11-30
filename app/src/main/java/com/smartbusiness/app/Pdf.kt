package com.smartbusiness.app

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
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

/** Envoie le PDF directement dans la discussion WhatsApp du client (si le numéro est connu). */
fun sendWhatsApp(ctx: Context, f: File, phone: String, subject: String) {
    val digits = phone.filter { it.isDigit() }
    val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", f)
    for (pkg in listOf("com.whatsapp", "com.whatsapp.w4b")) {
        val ok = runCatching {
            val i = Intent(Intent.ACTION_SEND).apply {
                type = "application/pdf"; setPackage(pkg)
                putExtra(Intent.EXTRA_STREAM, uri); putExtra(Intent.EXTRA_TEXT, subject)
                if (digits.isNotEmpty()) putExtra("jid", "$digits@s.whatsapp.net")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            ctx.startActivity(i)
        }.isSuccess
        if (ok) return
    }
    shareFile(ctx, f, "application/pdf", subject)
}

object Pdf {
    /** Facture ou reçu A4 vertical (portrait), plusieurs produits, plusieurs pages si besoin. */
    fun make(ctx: Context, s: Sale, invoice: Boolean): File {
        val doc = PdfDocument()
        val w = 595; val h = 842
        var pageNo = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(w, h, pageNo).create())
        var c = page.canvas
        val p = Paint().apply { isAntiAlias = true }
        val blue = Color.parseColor("#1565C0"); val gold = Color.parseColor("#FFB300")
        fun tx(x: Float, y: Float, txt: String, size: Float = 11f, bold: Boolean = false, col: Int = Color.BLACK, right: Boolean = false) {
            p.textSize = size; p.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            p.color = col; p.textAlign = if (right) Paint.Align.RIGHT else Paint.Align.LEFT
            c.drawText(txt, x, y, p)
        }
        val title = if (invoice) t("FACTURE", "INVOICE") else t("REÇU", "RECEIPT")
        fun header() {
            p.color = blue; c.drawRect(0f, 0f, w.toFloat(), 115f, p)
            c.drawBitmap(Bitmap.createScaledBitmap(Logo.bitmap(ctx), 72, 72, true), 30f, 22f, null)
            tx(118f, 52f, Cfg.shop.value.take(28), 22f, true, Color.WHITE)
            if (Cfg.phone.value.isNotBlank()) tx(118f, 74f, "Tél : ${Cfg.phone.value}", 12f, false, Color.WHITE)
            tx(118f, 96f, "SmartBusiness", 10f, false, Color.parseColor("#BBDEFB"))
            tx(565f, 52f, title, 26f, true, gold, true)
            tx(565f, 74f, "N° ${s.number}", 12f, true, Color.WHITE, true)
            tx(565f, 94f, dt(s.date), 10f, false, Color.WHITE, true)
        }
        fun tableHead(y: Float) {
            p.color = Color.parseColor("#E3F2FD"); c.drawRect(30f, y, 565f, y + 28f, p)
            tx(38f, y + 19f, t("Désignation", "Description"), 11f, true)
            tx(350f, y + 19f, t("Qté", "Qty"), 11f, true, right = true)
            tx(455f, y + 19f, t("Prix unit.", "Unit price"), 11f, true, right = true)
            tx(557f, y + 19f, "Total", 11f, true, right = true)
        }
        header()
        tx(30f, 150f, t("FACTURÉ À", "BILLED TO"), 10f, true, Color.GRAY)
        tx(30f, 170f, s.customer.ifBlank { t("Client comptoir", "Walk-in customer") }, 15f, true)
        if (s.phone.isNotBlank()) tx(30f, 188f, "Tél : ${s.phone}", 11f)
        var y = 215f
        tableHead(y); y += 28f
        s.items.forEachIndexed { idx, it ->
            if (y > 740f) {
                doc.finishPage(page); pageNo++
                page = doc.startPage(PdfDocument.PageInfo.Builder(w, h, pageNo).create()); c = page.canvas
                header(); y = 135f; tableHead(y); y += 28f
            }
            if (idx % 2 == 1) { p.color = Color.parseColor("#FAFAFA"); c.drawRect(30f, y, 565f, y + 26f, p) }
            tx(38f, y + 18f, it.name.take(40)); tx(350f, y + 18f, it.qty.toString(), right = true)
            tx(455f, y + 18f, money(it.price), right = true); tx(557f, y + 18f, money(it.total), right = true)
            y += 26f
        }
        p.color = Color.LTGRAY; c.drawLine(30f, y + 4f, 565f, y + 4f, p)
        if (y > 700f) {
            doc.finishPage(page); pageNo++
            page = doc.startPage(PdfDocument.PageInfo.Builder(w, h, pageNo).create()); c = page.canvas
            header(); y = 135f
        }
        y += 32f
        tx(455f, y, "TOTAL", 15f, true, right = true); tx(557f, y, money(s.total), 15f, true, blue, true)
        y += 24f
        tx(455f, y, t("Payé", "Paid"), 12f, right = true); tx(557f, y, money(s.paid), 12f, right = true)
        y += 22f
        if (s.rest > 0.001) { tx(455f, y, t("Reste à payer", "Balance due"), 13f, true, Color.RED, true); tx(557f, y, money(s.rest), 13f, true, Color.RED, true) }
        else tx(557f, y, t("SOLDÉ", "PAID IN FULL"), 14f, true, Color.parseColor("#2E7D32"), true)
        tx(297f, 815f, t("Merci de votre confiance !", "Thank you for your business!"), 11f, false, Color.GRAY).also { }
        p.textAlign = Paint.Align.LEFT
        doc.finishPage(page)
        val dir = File(ctx.cacheDir, "pdf").apply { mkdirs() }
        val f = File(dir, (if (invoice) "Facture_" else "Recu_") + s.number + ".pdf")
        FileOutputStream(f).use { doc.writeTo(it) }
        doc.close()
        return f
    }
}
