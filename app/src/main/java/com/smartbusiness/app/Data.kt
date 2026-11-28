package com.smartbusiness.app

import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

const val DAY = 86_400_000L

data class Product(val id: Long, val name: String, val buy: Double, val sell: Double, val stock: Int, val min: Int)
data class Sale(
    val id: Long, val date: Long, val productId: Long, val product: String, val qty: Int,
    val price: Double, val cost: Double, val customer: String, val phone: String, val paid: Double
) {
    val total get() = qty * price
    val profit get() = qty * (price - cost)
}
data class Expense(val id: Long, val date: Long, val label: String, val amount: Double)
data class Debt(
    val id: Long, val date: Long, val customer: String, val phone: String,
    val amount: Double, val paid: Double, val note: String, val saleId: Long = 0
) { val rest get() = amount - paid }

fun money(v: Double): String = String.format(Locale.US, "%,.0f", v).replace(',', ' ') + " FCFA"
fun dt(t: Long): String = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.FRANCE).format(Date(t))
fun String.num(): Double? = replace(',', '.').trim().toDoubleOrNull()
fun dayStart(t: Long): Long = Calendar.getInstance().apply {
    timeInMillis = t; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
}.timeInMillis
fun monthStart(t: Long): Long = Calendar.getInstance().apply { timeInMillis = dayStart(t); set(Calendar.DAY_OF_MONTH, 1) }.timeInMillis

private fun JSONArray.objs(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }

/** Toutes les données sont stockées localement dans un fichier JSON (filesDir/smart_business.json). */
object Store {
    val products = mutableStateListOf<Product>()
    val sales = mutableStateListOf<Sale>()
    val expenses = mutableStateListOf<Expense>()
    val debts = mutableStateListOf<Debt>()
    val shop = mutableStateOf("Ma Boutique")
    val shopPhone = mutableStateOf("")
    private var file: File? = null
    private var counter = System.currentTimeMillis()

    fun init(c: Context) {
        if (file != null) return
        file = File(c.filesDir, "smart_business.json")
        file?.takeIf { it.exists() }?.let { f -> runCatching { restore(f.readText()) } }
    }

    @Synchronized fun id(): Long { counter += 1; return counter }
    fun save() { runCatching { file?.writeText(toJson()) } }

    fun toJson(): String {
        val o = JSONObject()
        o.put("app", "SmartBusiness").put("version", 1).put("exported", dt(System.currentTimeMillis()))
            .put("shop", shop.value).put("phone", shopPhone.value)
        o.put("products", JSONArray().also { a -> products.forEach { a.put(JSONObject().put("id", it.id).put("name", it.name).put("buy", it.buy).put("sell", it.sell).put("stock", it.stock).put("min", it.min)) } })
        o.put("sales", JSONArray().also { a -> sales.forEach { a.put(JSONObject().put("id", it.id).put("date", it.date).put("pid", it.productId).put("product", it.product).put("qty", it.qty).put("price", it.price).put("cost", it.cost).put("customer", it.customer).put("phone", it.phone).put("paid", it.paid)) } })
        o.put("expenses", JSONArray().also { a -> expenses.forEach { a.put(JSONObject().put("id", it.id).put("date", it.date).put("label", it.label).put("amount", it.amount)) } })
        o.put("debts", JSONArray().also { a -> debts.forEach { a.put(JSONObject().put("id", it.id).put("date", it.date).put("customer", it.customer).put("phone", it.phone).put("amount", it.amount).put("paid", it.paid).put("note", it.note).put("saleId", it.saleId)) } })
        return o.toString(2)
    }

    /** Remplace toutes les données par celles d'une sauvegarde. Lève une exception si le fichier est invalide. */
    fun restore(s: String) {
        val o = JSONObject(s)
        require(o.optString("app") == "SmartBusiness") { "Fichier invalide" }
        val np = (o.optJSONArray("products") ?: JSONArray()).objs().map { Product(it.getLong("id"), it.getString("name"), it.getDouble("buy"), it.getDouble("sell"), it.getInt("stock"), it.getInt("min")) }
        val ns = (o.optJSONArray("sales") ?: JSONArray()).objs().map { Sale(it.getLong("id"), it.getLong("date"), it.getLong("pid"), it.getString("product"), it.getInt("qty"), it.getDouble("price"), it.getDouble("cost"), it.optString("customer"), it.optString("phone"), it.getDouble("paid")) }
        val ne = (o.optJSONArray("expenses") ?: JSONArray()).objs().map { Expense(it.getLong("id"), it.getLong("date"), it.getString("label"), it.getDouble("amount")) }
        val nd = (o.optJSONArray("debts") ?: JSONArray()).objs().map { Debt(it.getLong("id"), it.getLong("date"), it.getString("customer"), it.optString("phone"), it.getDouble("amount"), it.getDouble("paid"), it.optString("note"), it.optLong("saleId")) }
        products.clear(); products.addAll(np)
        sales.clear(); sales.addAll(ns)
        expenses.clear(); expenses.addAll(ne)
        debts.clear(); debts.addAll(nd)
        shop.value = o.optString("shop", "Ma Boutique"); shopPhone.value = o.optString("phone", "")
        counter = maxOf(counter, System.currentTimeMillis())
        save()
    }

    fun addSale(p: Product, qty: Int, price: Double, cust: String, phone: String, paid: Double): Sale {
        val s = Sale(id(), System.currentTimeMillis(), p.id, p.name, qty, price, p.buy, cust, phone, paid)
        val i = products.indexOfFirst { it.id == p.id }
        if (i >= 0) products[i] = products[i].copy(stock = products[i].stock - qty)
        sales.add(0, s)
        if (paid < s.total - 0.001) debts.add(0, Debt(id(), s.date, cust, phone, s.total, paid, "Vente : ${p.name} x$qty", s.id))
        save(); return s
    }

    fun deleteSale(s: Sale) {
        val i = products.indexOfFirst { it.id == s.productId }
        if (i >= 0) products[i] = products[i].copy(stock = products[i].stock + s.qty)
        debts.removeAll { it.saleId == s.id }
        sales.remove(s); save()
    }

    fun payDebt(d: Debt, amount: Double) {
        val i = debts.indexOfFirst { it.id == d.id }
        if (i >= 0) debts[i] = debts[i].copy(paid = debts[i].paid + amount)
        save()
    }
}
