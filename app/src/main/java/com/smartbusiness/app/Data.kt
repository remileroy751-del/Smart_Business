package com.smartbusiness.app

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.*

const val DAY = 86_400_000L

/** Traduction FR / EN */
fun t(fr: String, en: String): String = if (Cfg.lang.value == "en") en else fr

interface Rec { val id: Long; val upd: Long; val del: Boolean }
data class Lot(val qty: Int, val cost: Double, val date: Long)
data class Product(override val id: Long, val name: String, val buy: Double, val sell: Double, val stock0: Int, val min: Int, override val upd: Long = 0, override val del: Boolean = false, val lots: List<Lot> = emptyList()) : Rec
data class Item(val pid: Long, val name: String, val qty: Int, val price: Double, val cost: Double) {
    val total get() = qty * price
    val profit get() = qty * (price - cost)
}
data class Sale(override val id: Long, val date: Long, val number: String, val customer: String, val phone: String, val items: List<Item>, val paid: Double, val by: String, override val upd: Long = 0, override val del: Boolean = false) : Rec {
    val total get() = items.sumOf { it.total }
    val profit get() = items.sumOf { it.profit }
    val rest get() = total - paid
}
data class Expense(override val id: Long, val date: Long, val label: String, val amount: Double, override val upd: Long = 0, override val del: Boolean = false) : Rec
data class Debt(override val id: Long, val date: Long, val customer: String, val phone: String, val amount: Double, val paid: Double, val note: String, val saleId: Long = 0, override val upd: Long = 0, override val del: Boolean = false) : Rec { val rest get() = amount - paid }

data class Customer(override val id: Long, val name: String, val phone: String, override val upd: Long = 0, override val del: Boolean = false) : Rec

fun pkey(p: String): String { val d = p.filter { it.isDigit() }; return if (d.length >= 6) d.takeLast(8) else d }
fun custKey(name: String, phone: String): String = if (pkey(phone).isNotEmpty()) "p" + pkey(phone) else "n" + name.trim().lowercase()

fun fnum(d: Double): String = if (d == Math.floor(d)) d.toLong().toString() else String.format(Locale.US, "%.2f", d)

/** Coût moyen de `qty` unités prises à partir de la position `from` dans la file des lots (FIFO). */
fun costOver(lots: List<Lot>, from: Int, qty: Int, fallback: Double): Double {
    val q = if (qty <= 0) 1 else qty
    var pos = 0; var need = q; var start = from; var sum = 0.0
    for (l in lots) {
        val end = pos + l.qty
        if (end > start && need > 0) { val take = minOf(end - start, need); sum += take * l.cost; need -= take; start += take }
        pos = end
    }
    if (need > 0) sum += need * (lots.lastOrNull()?.cost ?: fallback)
    return sum / q
}

/** Ajuste les lots pour que leur total corresponde au stock (correction manuelle). */
fun fixLots(l: List<Lot>, total: Int): List<Lot> {
    var diff = total - l.sumOf { it.qty }
    if (diff == 0) return l
    if (l.isEmpty()) return listOf(Lot(total, 0.0, 0))
    val m = l.toMutableList()
    if (diff > 0) { m[m.lastIndex] = m.last().copy(qty = m.last().qty + diff); return m }
    var i = m.lastIndex
    while (diff < 0 && i >= 0) { val take = minOf(m[i].qty, -diff); m[i] = m[i].copy(qty = m[i].qty - take); diff += take; i-- }
    return m.filter { it.qty > 0 }.ifEmpty { listOf(Lot(total.coerceAtLeast(0), l.last().cost, l.last().date)) }
}

fun Product.lotList(): List<Lot> = if (lots.isEmpty()) listOf(Lot(stock0, buy, 0)) else lots

fun money(v: Double): String = String.format(Locale.US, "%,.0f", v).replace(',', ' ') + " FCFA"
fun dt(t: Long): String = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.US).format(Date(t))
fun String.num(): Double? = replace(',', '.').trim().toDoubleOrNull()
fun dayStart(t: Long): Long = Calendar.getInstance().apply {
    timeInMillis = t; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
}.timeInMillis
fun monthStart(t: Long): Long = Calendar.getInstance().apply { timeInMillis = dayStart(t); set(Calendar.DAY_OF_MONTH, 1) }.timeInMillis
fun JSONArray.objs(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }

// ---------- JSON ----------
fun Product.j() = JSONObject().put("id", id).put("name", name).put("buy", buy).put("sell", sell).put("stock0", stock0).put("min", min).put("upd", upd).put("del", del)
    .put("lots", JSONArray().also { a -> lots.forEach { a.put(JSONObject().put("q", it.qty).put("c", it.cost).put("d", it.date)) } })
fun pj(j: JSONObject) = Product(j.getLong("id"), j.getString("name"), j.getDouble("buy"), j.getDouble("sell"), if (j.has("stock0")) j.getInt("stock0") else j.getInt("stock"), j.getInt("min"), j.optLong("upd"), j.optBoolean("del"),
    (j.optJSONArray("lots")?.objs() ?: emptyList()).map { Lot(it.getInt("q"), it.getDouble("c"), it.optLong("d")) })
fun Expense.j() = JSONObject().put("id", id).put("date", date).put("label", label).put("amount", amount).put("upd", upd).put("del", del)
fun ej(j: JSONObject) = Expense(j.getLong("id"), j.getLong("date"), j.getString("label"), j.getDouble("amount"), j.optLong("upd"), j.optBoolean("del"))
fun Debt.j() = JSONObject().put("id", id).put("date", date).put("customer", customer).put("phone", phone).put("amount", amount).put("paid", paid).put("note", note).put("saleId", saleId).put("upd", upd).put("del", del)
fun dj(j: JSONObject) = Debt(j.getLong("id"), j.getLong("date"), j.getString("customer"), j.optString("phone"), j.getDouble("amount"), j.getDouble("paid"), j.optString("note"), j.optLong("saleId"), j.optLong("upd"), j.optBoolean("del"))
fun Sale.j() = JSONObject().put("id", id).put("date", date).put("number", number).put("customer", customer).put("phone", phone)
    .put("items", JSONArray().also { a -> items.forEach { a.put(JSONObject().put("pid", it.pid).put("name", it.name).put("qty", it.qty).put("price", it.price).put("cost", it.cost)) } })
    .put("paid", paid).put("by", by).put("upd", upd).put("del", del)
fun sj(j: JSONObject): Sale {
    val items = if (j.has("items")) j.getJSONArray("items").objs().map { Item(it.getLong("pid"), it.getString("name"), it.getInt("qty"), it.getDouble("price"), it.getDouble("cost")) }
    else listOf(Item(j.getLong("pid"), j.getString("product"), j.getInt("qty"), j.getDouble("price"), j.getDouble("cost")))
    return Sale(j.getLong("id"), j.getLong("date"), j.optString("number", "OLD-" + (j.getLong("id") % 100000)), j.optString("customer"), j.optString("phone"), items, j.getDouble("paid"), j.optString("by"), j.optLong("upd"), j.optBoolean("del"))
}

fun Customer.j() = JSONObject().put("id", id).put("name", name).put("phone", phone).put("upd", upd).put("del", del)
fun cj(j: JSONObject) = Customer(j.getLong("id"), j.getString("name"), j.optString("phone"), j.optLong("upd"), j.optBoolean("del"))

// ---------- Configuration, langue, licence ----------
object Cfg {
    private var sp: SharedPreferences? = null
    val lang = mutableStateOf("fr")
    val shop = mutableStateOf("")
    val phone = mutableStateOf("")
    val setup = mutableStateOf(false)
    val cShop = mutableStateOf("")
    val cPin = mutableStateOf("")
    val auto = mutableStateOf(true)
    val lastSync = mutableLongStateOf(0L)
    val trialEnd = mutableLongStateOf(0L)
    val licEnd = mutableLongStateOf(0L)
    val logoVer = mutableIntStateOf(0)
    var devId = ""
    var fg = true
    var lastSeq = 0L
    var skew = 0L
    var maxSeen = 0L
    var statusAt = 0L

    fun init(c: Context) {
        if (sp != null) return
        val p = c.applicationContext.getSharedPreferences("sb", Context.MODE_PRIVATE); sp = p
        lang.value = p.getString("lang", "fr") ?: "fr"
        shop.value = p.getString("shop", "") ?: ""
        phone.value = p.getString("phone", "") ?: ""
        setup.value = p.getBoolean("setup", false)
        cShop.value = p.getString("cShop", "") ?: ""
        cPin.value = p.getString("cPin", "") ?: ""
        auto.value = p.getBoolean("auto", true)
        lastSync.longValue = p.getLong("lastSync", 0)
        lastSeq = p.getLong("lastSeq", 0); skew = p.getLong("skew", 0); maxSeen = p.getLong("maxSeen", 0); statusAt = p.getLong("statusAt", 0)
        var first = p.getLong("first", 0)
        if (first == 0L) { first = System.currentTimeMillis(); p.edit().putLong("first", first).apply() }
        trialEnd.longValue = p.getLong("trialEnd", first + 7 * DAY)
        licEnd.longValue = p.getLong("licEnd", 0)
        var id = p.getString("devId", "") ?: ""
        if (id.isBlank()) {
            id = Settings.Secure.getString(c.contentResolver, Settings.Secure.ANDROID_ID) ?: ""
            if (id.length < 8) id = UUID.randomUUID().toString()
            p.edit().putString("devId", id).apply()
        }
        devId = id
    }

    fun save() {
        val e = sp?.edit() ?: return
        e.putString("lang", lang.value).putString("shop", shop.value).putString("phone", phone.value).putBoolean("setup", setup.value)
            .putString("cShop", cShop.value).putString("cPin", cPin.value).putBoolean("auto", auto.value).putLong("lastSync", lastSync.longValue)
            .putLong("lastSeq", lastSeq).putLong("skew", skew).putLong("maxSeen", maxSeen).putLong("statusAt", statusAt)
            .putLong("trialEnd", trialEnd.longValue).putLong("licEnd", licEnd.longValue)
        e.apply()
    }

    fun tag(): String = Integer.toString(((devId.hashCode().toLong() and 0x7fffffffL) % 1296).toInt(), 36).uppercase().padStart(2, '0')
    fun who(): String = Build.MANUFACTURER.replaceFirstChar { it.uppercase() } + " " + Build.MODEL + " #" + tag()

    /** Heure fiable : horloge du téléphone corrigée par le serveur, jamais en arrière. */
    fun now(): Long {
        val n = maxOf(System.currentTimeMillis() + skew, maxSeen)
        if (n > maxSeen) { val big = n - maxSeen > 60_000; maxSeen = n; if (big) save() }
        return n
    }
    fun active(): Boolean = now() < maxOf(trialEnd.longValue, licEnd.longValue)
    fun licensed(): Boolean = licEnd.longValue > now()
    fun daysLeft(end: Long): Int = ((end - now() + DAY - 1) / DAY).toInt().coerceAtLeast(0)
}

// ---------- Logo de la boutique ----------
object Logo {
    fun file(c: Context) = File(c.filesDir, "shop_logo.png")
    fun save(c: Context, u: Uri): Boolean = runCatching {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        c.contentResolver.openInputStream(u)!!.use { BitmapFactory.decodeStream(it, null, o) }
        var ss = 1
        while (maxOf(o.outWidth, o.outHeight) / ss > 1024) ss *= 2
        val o2 = BitmapFactory.Options().apply { inSampleSize = ss }
        val b = c.contentResolver.openInputStream(u)!!.use { BitmapFactory.decodeStream(it, null, o2) }!!
        val k = 512f / maxOf(b.width, b.height)
        val sb = if (k < 1f) Bitmap.createScaledBitmap(b, (b.width * k).toInt(), (b.height * k).toInt(), true) else b
        FileOutputStream(file(c)).use { sb.compress(Bitmap.CompressFormat.PNG, 100, it) }
        true
    }.getOrDefault(false)
    fun remove(c: Context) { file(c).delete() }
    fun has(c: Context) = file(c).exists()
    fun bitmap(c: Context): Bitmap =
        (if (file(c).exists()) BitmapFactory.decodeFile(file(c).path) else null) ?: BitmapFactory.decodeResource(c.resources, R.drawable.logo)
}

/** Données stockées localement (JSON) et synchronisables enregistrement par enregistrement. */
object Store {
    private val _p = mutableStateListOf<Product>()
    private val _s = mutableStateListOf<Sale>()
    private val _e = mutableStateListOf<Expense>()
    private val _d = mutableStateListOf<Debt>()
    private val _c = mutableStateListOf<Customer>()
    private val dirty = HashMap<String, Long>()
    val products: List<Product> get() = _p.filter { !it.del }
    val sales: List<Sale> get() = _s.filter { !it.del }.sortedByDescending { it.date }
    val expenses: List<Expense> get() = _e.filter { !it.del }.sortedByDescending { it.date }
    val debts: List<Debt> get() = _d.filter { !it.del }.sortedByDescending { it.date }
    val customers: List<Customer> get() = _c.filter { !it.del }.groupBy { custKey(it.name, it.phone) }.map { e -> e.value.minByOrNull { it.id }!! }.sortedBy { it.name.lowercase() }
    var onChange: (() -> Unit)? = null
    private var file: File? = null
    private var lastTick = 0L
    private var idc = 0
    private val idOff = Random().nextInt(1000)
    private val soldMap = derivedStateOf {
        val m = HashMap<Long, Int>()
        _s.forEach { s -> if (!s.del) s.items.forEach { m[it.pid] = (m[it.pid] ?: 0) + it.qty } }
        m
    }

    /** Le stock est calculé : stock initial - quantités vendues (donc sûr en multi-téléphones). */
    fun sold(p: Product): Int = soldMap.value[p.id] ?: 0
    fun stockOf(p: Product): Int = p.stock0 - sold(p)

    @Synchronized fun id(): Long { idc++; return System.currentTimeMillis() * 1000 + (idc + idOff) % 1000 }
    @Synchronized private fun tick(): Long { lastTick = maxOf(System.currentTimeMillis(), lastTick + 1); return lastTick }

    fun init(c: Context) {
        if (file != null) return
        file = File(c.filesDir, "smart_business.json")
        file?.takeIf { it.exists() }?.let { f -> runCatching { load(f.readText()) } }
        lastTick = maxOf(lastTick, _p.maxOfOrNull { it.upd } ?: 0L, _s.maxOfOrNull { it.upd } ?: 0L)
        backfillCustomers()
    }

    @Synchronized fun save() { runCatching { file?.writeText(toJson(true)) } }
    private fun done() { save(); onChange?.invoke() }

    fun toJson(all: Boolean = false): String {
        val o = JSONObject().put("app", "SmartBusiness").put("version", 2).put("exported", dt(System.currentTimeMillis()))
            .put("shop", Cfg.shop.value).put("phone", Cfg.phone.value)
        fun <T : Rec> arr(l: List<T>, f: (T) -> JSONObject) = JSONArray().also { a -> l.filter { all || !it.del }.forEach { a.put(f(it)) } }
        o.put("products", arr(_p.toList()) { it.j() }); o.put("sales", arr(_s.toList()) { it.j() })
        o.put("expenses", arr(_e.toList()) { it.j() }); o.put("debts", arr(_d.toList()) { it.j() }); o.put("customers", arr(_c.toList()) { it.j() })
        if (all) o.put("dirty", JSONObject().also { d -> dirty.forEach { (k, v) -> d.put(k, v) } })
        return o.toString(2)
    }

    /** Charge un JSON. imported=true : sauvegarde fichier -> remplace tout et marque tout à synchroniser. */
    @Synchronized fun load(s: String, imported: Boolean = false) {
        val o = JSONObject(s)
        require(o.optString("app") == "SmartBusiness") { "invalid" }
        val v = o.optInt("version", 1)
        var np = (o.optJSONArray("products") ?: JSONArray()).objs().map { pj(it) }
        var ns = (o.optJSONArray("sales") ?: JSONArray()).objs().map { sj(it) }
        var ne = (o.optJSONArray("expenses") ?: JSONArray()).objs().map { ej(it) }
        var nd = (o.optJSONArray("debts") ?: JSONArray()).objs().map { dj(it) }
        var nc = (o.optJSONArray("customers") ?: JSONArray()).objs().map { cj(it) }
        if (v < 2) np = np.map { p -> p.copy(stock0 = p.stock0 + ns.sumOf { sl -> sl.items.filter { it.pid == p.id }.sumOf { it.qty } }) }
        if (imported) {
            val t0 = tick()
            val gp = _p.filter { x -> !x.del && np.none { it.id == x.id } }.map { it.copy(del = true, upd = t0) }
            val gs = _s.filter { x -> !x.del && ns.none { it.id == x.id } }.map { it.copy(del = true, upd = t0) }
            val ge = _e.filter { x -> !x.del && ne.none { it.id == x.id } }.map { it.copy(del = true, upd = t0) }
            val gc = _c.filter { x -> !x.del && nc.none { it.id == x.id } }.map { it.copy(del = true, upd = t0) }
            val gd = _d.filter { x -> !x.del && nd.none { it.id == x.id } }.map { it.copy(del = true, upd = t0) }
            np = np.map { it.copy(upd = t0, del = false) } + gp
            ns = ns.map { it.copy(upd = t0, del = false) } + gs
            ne = ne.map { it.copy(upd = t0, del = false) } + ge
            nd = nd.map { it.copy(upd = t0, del = false) } + gd
            nc = nc.map { it.copy(upd = t0, del = false) } + gc
            o.optString("shop").takeIf { it.isNotBlank() }?.let { Cfg.shop.value = it }
            Cfg.phone.value = o.optString("phone", Cfg.phone.value); Cfg.save()
        }
        _p.clear(); _p.addAll(np); _s.clear(); _s.addAll(ns); _e.clear(); _e.addAll(ne); _d.clear(); _d.addAll(nd); _c.clear(); _c.addAll(nc)
        dirty.clear()
        if (imported) markAll() else o.optJSONObject("dirty")?.let { d -> d.keys().forEach { k -> dirty[k] = d.getLong(k) } }
        lastTick = maxOf(lastTick, np.maxOfOrNull { it.upd } ?: 0L, ns.maxOfOrNull { it.upd } ?: 0L)
        if (imported) done() else save()
    }

    @Synchronized fun markAll() {
        _p.forEach { dirty["p:${it.id}"] = it.upd }; _s.forEach { dirty["s:${it.id}"] = it.upd }
        _e.forEach { dirty["e:${it.id}"] = it.upd }; _d.forEach { dirty["d:${it.id}"] = it.upd }; _c.forEach { dirty["c:${it.id}"] = it.upd }
    }

    private fun <T : Rec> put(l: MutableList<T>, n: T, k: String) {
        val i = l.indexOfFirst { it.id == n.id }
        if (i < 0) l.add(n) else l[i] = n
        dirty["$k:${n.id}"] = n.upd
    }

    @Synchronized fun saveProduct(p: Product) { put(_p, p.copy(upd = tick()), "p"); done() }
    @Synchronized fun deleteProduct(p: Product) { put(_p, p.copy(del = true, upd = tick()), "p"); done() }
    @Synchronized fun saveExpense(e: Expense) { put(_e, e.copy(upd = tick()), "e"); done() }
    @Synchronized fun deleteExpense(e: Expense) { put(_e, e.copy(del = true, upd = tick()), "e"); done() }
    @Synchronized fun saveDebt(d: Debt) { put(_d, d.copy(upd = tick()), "d"); done() }
    @Synchronized fun deleteDebt(d: Debt) { put(_d, d.copy(del = true, upd = tick()), "d"); done() }
    fun payDebt(d: Debt, a: Double) = saveDebt(d.copy(paid = d.paid + a))

    @Synchronized fun nextNumber(now: Long): String {
        val prefix = SimpleDateFormat("yyMMdd", Locale.US).format(Date(now)) + "-" + Cfg.tag()
        val n = _s.count { it.number.startsWith("F$prefix-") } + 1
        return "F$prefix-" + n.toString().padStart(3, '0')
    }

    @Synchronized fun addSale(items: List<Item>, cust: String, phone: String, paid: Double): Sale {
        val now = System.currentTimeMillis()
        val s = Sale(id(), now, nextNumber(now), cust, phone, items, paid, Cfg.who(), tick())
        put(_s, s, "s")
        touchCustomer(cust, phone)
        if (s.rest > 0.001) put(_d, Debt(id(), now, cust, phone, s.total, paid, t("Facture ", "Invoice ") + s.number, s.id, tick()), "d")
        done(); return s
    }

    @Synchronized fun deleteSale(s: Sale) {
        put(_s, s.copy(del = true, upd = tick()), "s")
        _d.filter { it.saleId == s.id && !it.del }.forEach { put(_d, it.copy(del = true, upd = tick()), "d") }
        done()
    }

    // ----- valorisation du stock (FIFO / moyenne) -----
    fun unitCost(p: Product): Double = costOver(p.lotList(), sold(p), 1, p.buy)
    fun costFor(p: Product, extra: Int, qty: Int): Double = costOver(p.lotList(), sold(p) + extra, qty, p.buy)
    fun stockValue(p: Product): Double { val r = stockOf(p); return if (r <= 0) 0.0 else costOver(p.lotList(), sold(p), r, p.buy) * r }
    fun lastEntryCost(p: Product): Double = p.lotList().lastOrNull()?.cost ?: p.buy

    /** Entrée en stock. method : "same" (même prix), "fifo" (nouveau lot) ou "avg" (prix moyen pondéré). */
    @Synchronized fun addStock(p0: Product, qty: Int, cost: Double, method: String) {
        val p = _p.firstOrNull { it.id == p0.id } ?: p0
        val lots = p.lotList(); val now = System.currentTimeMillis()
        val ns0 = p.stock0 + qty
        val nl: List<Lot> = when {
            method == "avg" -> {
                val st = stockOf(p)
                val avg = if (st > 0) (stockValue(p) + qty * cost) / (st + qty) else cost
                listOf(Lot(ns0, avg, now))
            }
            lots.last().cost == cost -> lots.dropLast(1) + lots.last().copy(qty = lots.last().qty + qty)
            else -> lots + Lot(qty, cost, now)
        }
        saveProduct(p.copy(stock0 = ns0, lots = nl, buy = costOver(nl, sold(p), 1, cost)))
    }

    /** Modification d'un client : met aussi à jour ses factures et dettes (nouveau nom / numéro). */
    @Synchronized fun updateCustomer(old: Customer, nc: Customer) {
        val ok = custKey(old.name, old.phone)
        _s.filter { !it.del && custKey(it.customer.ifBlank { it.phone }, it.phone) == ok }.forEach { put(_s, it.copy(customer = nc.name, phone = nc.phone, upd = tick()), "s") }
        _d.filter { !it.del && custKey(it.customer.ifBlank { it.phone }, it.phone) == ok }.forEach { put(_d, it.copy(customer = nc.name, phone = nc.phone, upd = tick()), "d") }
        put(_c, nc.copy(upd = tick()), "c"); done()
    }

    // ----- clients (enregistrés automatiquement à chaque facture) -----
    private fun touchCustomer(name: String, phone: String) {
        if (name.isBlank() && phone.isBlank()) return
        val nm = name.ifBlank { phone }.trim()
        val key = custKey(nm, phone)
        val ex = _c.firstOrNull { !it.del && custKey(it.name, it.phone) == key }
            ?: if (pkey(phone).isNotEmpty()) _c.firstOrNull { !it.del && it.phone.isBlank() && it.name.equals(nm, true) } else null
        if (ex == null) put(_c, Customer(id(), nm, phone.trim(), tick()), "c")
        else if ((ex.phone.isBlank() && phone.isNotBlank()) || (ex.name == ex.phone && name.isNotBlank()))
            put(_c, ex.copy(name = if (name.isNotBlank()) name.trim() else ex.name, phone = if (ex.phone.isBlank()) phone.trim() else ex.phone, upd = tick()), "c")
    }
    @Synchronized fun ensureCustomer(name: String, phone: String) { touchCustomer(name, phone); done() }
    @Synchronized fun saveCustomer(c: Customer) { put(_c, c.copy(upd = tick()), "c"); done() }
    @Synchronized fun deleteCustomer(c: Customer) { put(_c, c.copy(del = true, upd = tick()), "c"); done() }
    @Synchronized private fun backfillCustomers() {
        if (_c.isNotEmpty()) return
        _s.filter { !it.del }.sortedBy { it.date }.forEach { touchCustomer(it.customer, it.phone) }
        _d.filter { !it.del }.forEach { touchCustomer(it.customer, it.phone) }
        if (_c.isNotEmpty()) save()
    }
    fun salesOf(c: Customer): List<Sale> = sales.filter { custKey(it.customer.ifBlank { it.phone }, it.phone) == custKey(c.name, c.phone) }
    fun debtsOf(c: Customer): List<Debt> = debts.filter { custKey(it.customer.ifBlank { it.phone }, it.phone) == custKey(c.name, c.phone) }

    // ----- synchronisation -----
    @Synchronized fun pending(): List<JSONObject> {
        fun rec(k: String, r: Rec, d: JSONObject) = JSONObject().put("key", "$k:${r.id}").put("kind", k).put("id", r.id).put("upd", r.upd).put("del", r.del).put("data", d)
        val out = ArrayList<JSONObject>()
        _p.filter { dirty.containsKey("p:${it.id}") }.forEach { out.add(rec("p", it, it.j())) }
        _s.filter { dirty.containsKey("s:${it.id}") }.forEach { out.add(rec("s", it, it.j())) }
        _e.filter { dirty.containsKey("e:${it.id}") }.forEach { out.add(rec("e", it, it.j())) }
        _d.filter { dirty.containsKey("d:${it.id}") }.forEach { out.add(rec("d", it, it.j())) }
        _c.filter { dirty.containsKey("c:${it.id}") }.forEach { out.add(rec("c", it, it.j())) }
        return out
    }

    @Synchronized fun ack(recs: List<JSONObject>) {
        recs.forEach { r -> val k = r.getString("key"); if (dirty[k] == r.getLong("upd")) dirty.remove(k) }
        save()
    }

    private fun <T : Rec> mergeIn(l: MutableList<T>, n: T, k: String): Int {
        val i = l.indexOfFirst { it.id == n.id }
        return if (i < 0) { l.add(n); 1 } else if (n.upd > l[i].upd) { l[i] = n; dirty.remove("$k:${n.id}"); 2 } else 0
    }

    /** Applique les enregistrements reçus du cloud. Retourne (nb de nouvelles ventes d'autres téléphones, montant). */
    @Synchronized fun applyRemote(arr: JSONArray): Pair<Int, Double> {
        var n = 0; var tot = 0.0
        for (r in arr.objs()) {
            val d = r.getJSONObject("data")
            when (r.getString("kind")) {
                "p" -> mergeIn(_p, pj(d), "p")
                "e" -> mergeIn(_e, ej(d), "e")
                "d" -> mergeIn(_d, dj(d), "d")
                "c" -> mergeIn(_c, cj(d), "c")
                "s" -> { val s = sj(d); if (mergeIn(_s, s, "s") == 1 && !s.del && s.by != Cfg.who()) { n++; tot += s.total } }
            }
            lastTick = maxOf(lastTick, d.optLong("upd"))
        }
        save()
        return n to tot
    }
}
