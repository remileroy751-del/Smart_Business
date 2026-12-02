package com.smartbusiness.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import java.text.SimpleDateFormat
import java.util.*

val Blue = Color(0xFF1565C0)
val Gold = Color(0xFFFFB300)
val Green = Color(0xFF2E7D32)
val Red = Color(0xFFC62828)

fun toast(c: Context, m: String) = Toast.makeText(c, m, Toast.LENGTH_LONG).show()

// ---------- Composants ----------
@Composable fun Header(title: String, btn: String, onAdd: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(title, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Button(onClick = onAdd) { Text(btn) }
    }
}

@Composable fun Stat(label: String, value: String, col: Color) {
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(14.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label); Text(value, fontWeight = FontWeight.Bold, color = col)
        }
    }
}

@Composable fun F(label: String, v: String, on: (String) -> Unit, numeric: Boolean = false, mod: Modifier = Modifier.fillMaxWidth(), kb: KeyboardType? = null) {
    OutlinedTextField(
        value = v, onValueChange = on, label = { Text(label) }, singleLine = true, modifier = mod,
        keyboardOptions = KeyboardOptions(keyboardType = kb ?: if (numeric) KeyboardType.Decimal else KeyboardType.Text)
    )
}

@Composable fun Dlg(title: String, onOk: () -> Unit, onClose: () -> Unit, okText: String = t("Valider", "OK"), content: @Composable ColumnScope.() -> Unit) {
    AlertDialog(
        onDismissRequest = onClose, title = { Text(title) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() } },
        confirmButton = { Button(onClick = onOk) { Text(okText) } },
        dismissButton = { TextButton(onClick = onClose) { Text(t("Annuler", "Cancel")) } }
    )
}

@Composable fun Confirm(msg: String, onYes: () -> Unit, onNo: () -> Unit) {
    AlertDialog(onDismissRequest = onNo, text = { Text(msg) },
        confirmButton = { Button(onClick = onYes) { Text(t("Oui", "Yes")) } },
        dismissButton = { TextButton(onClick = onNo) { Text(t("Non", "No")) } })
}

fun sendSale(ctx: Context, s: Sale, invoice: Boolean, whatsapp: Boolean) {
    runCatching {
        val f = Pdf.make(ctx, s, invoice)
        val subj = (if (invoice) t("Facture ", "Invoice ") else t("Reçu ", "Receipt ")) + s.number + " - " + Cfg.shop.value
        if (whatsapp) sendWhatsApp(ctx, f, s.phone, subj) else shareFile(ctx, f, "application/pdf", subj)
    }.onFailure { toast(ctx, "PDF : ${it.message}") }
}

// ---------- Ventes (facture multi-produits) ----------
@Composable fun SalesScreen() {
    val ctx = LocalContext.current
    var dlg by remember { mutableStateOf(false) }
    var del by remember { mutableStateOf<Sale?>(null) }
    var created by remember { mutableStateOf<Sale?>(null) }
    Column(Modifier.fillMaxSize()) {
        Header(t("Ventes", "Sales"), t("+ Facture", "+ Invoice")) {
            if (Store.products.isEmpty()) toast(ctx, t("Ajoutez d'abord des produits dans Stock", "Add products in Stock first")) else dlg = true
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(Store.sales, key = { it.id }) { s ->
                Card { Column(Modifier.padding(12.dp)) {
                    Text(s.number, fontWeight = FontWeight.Bold)
                    Text(s.items.joinToString(", ") { "${it.name}×${it.qty}" }, fontSize = 13.sp)
                    Text(t("Total ", "Total ") + money(s.total) + " · " + t("Bénéfice ", "Profit ") + money(s.profit))
                    Text(dt(s.date) + if (s.customer.isNotBlank()) " · ${s.customer}" else "", color = Color.Gray, fontSize = 12.sp)
                    if (s.rest > 0.001) Text(t("Payé ", "Paid ") + money(s.paid) + t(" — reste ", " — balance ") + money(s.rest), color = Red)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { sendSale(ctx, s, true, false) }) { Text(t("Facture", "Invoice")) }
                        TextButton(onClick = { sendSale(ctx, s, false, false) }) { Text(t("Reçu", "Receipt")) }
                        if (s.phone.isNotBlank()) TextButton(onClick = { sendSale(ctx, s, true, true) }) { Text("WhatsApp") }
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = { del = s }) { Icon(Icons.Filled.Delete, t("Supprimer", "Delete")) }
                    }
                } }
            }
        }
    }
    if (dlg) SaleDialog({ dlg = false }, { created = it })
    del?.let { s -> Confirm(t("Annuler cette facture ? Le stock sera remis.", "Cancel this invoice? Stock will be restored."), { Store.deleteSale(s); del = null }, { del = null }) }
    created?.let { s -> InvoiceCreatedDialog(s) { created = null } }
}

@Composable fun SaleDialog(close: () -> Unit, created: (Sale) -> Unit, preName: String = "", prePhone: String = "") {
    val ctx = LocalContext.current
    val cart = remember { mutableStateListOf<Item>() }
    var p by remember { mutableStateOf(Store.products.first()) }
    var menu by remember { mutableStateOf(false) }
    var cmenu by remember { mutableStateOf(false) }
    var picker by remember { mutableStateOf(false) }
    var qty by remember { mutableStateOf("1") }
    var price by remember { mutableStateOf(p.sell.toLong().toString()) }
    var cust by remember { mutableStateOf(preName) }
    var phone by remember { mutableStateOf(prePhone) }
    var paid by remember { mutableStateOf("") }
    fun add() {
        val q = qty.toIntOrNull() ?: 0; val pr = price.num() ?: -1.0
        if (q <= 0 || pr < 0) { toast(ctx, t("Quantité ou prix invalide", "Invalid quantity or price")); return }
        val st = Store.stockOf(p)
        if (cart.filter { it.pid == p.id }.sumOf { it.qty } + q > st) { toast(ctx, t("Stock insuffisant ($st)", "Insufficient stock ($st)")); return }
        cart.add(Item(p.id, p.name, q, pr, Store.costFor(p, cart.filter { it.pid == p.id }.sumOf { it.qty }, q))); qty = "1"
    }
    fun ok() {
        if (cart.isEmpty()) { toast(ctx, t("Ajoutez au moins un produit", "Add at least one product")); return }
        val tot = cart.sumOf { it.total }
        val pd = if (paid.isBlank()) tot else (paid.num() ?: tot).coerceIn(0.0, tot)
        if (pd < tot - 0.001 && cust.isBlank() && phone.isBlank()) { toast(ctx, t("Nom ou numéro du client requis pour une vente à crédit", "Customer name or number required for credit sales")); return }
        val s = Store.addSale(cart.toList(), cust.trim(), phone.trim(), pd)
        close(); created(s)
    }
    Dlg(t("Nouvelle facture", "New invoice"), { ok() }, close, t("Valider la facture", "Create invoice")) {
        Box {
            OutlinedButton(onClick = { menu = true }, Modifier.fillMaxWidth()) { Text("${p.name} (${t("stock", "stock")} ${Store.stockOf(p)})") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                Store.products.forEach { x ->
                    DropdownMenuItem(text = { Text("${x.name} (${Store.stockOf(x)})") }, onClick = { p = x; price = x.sell.toLong().toString(); menu = false })
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            F(t("Qté", "Qty"), qty, { qty = it }, true, Modifier.weight(0.4f))
            F(t("Prix unitaire", "Unit price"), price, { price = it }, true, Modifier.weight(0.6f))
        }
        OutlinedButton(onClick = { add() }, Modifier.fillMaxWidth()) { Text(t("+ Ajouter à la facture", "+ Add to invoice")) }
        cart.forEachIndexed { i, x ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${x.name} × ${x.qty} = ${money(x.total)}", Modifier.weight(1f), fontSize = 13.sp)
                IconButton(onClick = { cart.removeAt(i) }) { Icon(Icons.Filled.Close, t("Retirer", "Remove")) }
            }
        }
        Text("Total : ${money(cart.sumOf { it.total })}", fontWeight = FontWeight.Bold, color = Blue)
        if (Store.customers.isNotEmpty()) Box {
            OutlinedButton(onClick = { cmenu = true }, Modifier.fillMaxWidth()) { Text("👤 " + t("Choisir un client enregistré", "Pick a saved customer")) }
            DropdownMenu(expanded = cmenu, onDismissRequest = { cmenu = false }) {
                Store.customers.forEach { c ->
                    DropdownMenuItem(text = { Text(c.name + if (c.phone.isNotBlank()) " · ${c.phone}" else "") }, onClick = { cust = c.name; phone = c.phone; cmenu = false })
                }
            }
        }
        F(t("Nom du client", "Customer name"), cust, { cust = it })
        OutlinedButton(onClick = { picker = true }, Modifier.fillMaxWidth()) {
            Text(if (phone.isBlank()) "📞 " + t("Numéro du client (toucher pour choisir)", "Customer number (tap to choose)") else "📞 $phone")
        }
        F(t("Montant payé (vide = tout payé)", "Amount paid (empty = fully paid)"), paid, { paid = it }, true)
    }
    if (picker) ContactPickerDialog({ n, ph -> if (n.isNotBlank()) cust = n; phone = ph; picker = false }, { picker = false })
}

// ---------- Stock ----------
private data class PendingAdd(val p: Product, val qty: Int, val cost: Double, val sell: Double)

@Composable fun StockScreen() {
    var edit by remember { mutableStateOf<Product?>(null) }
    var add by remember { mutableStateOf(false) }
    var lock by remember { mutableStateOf(false) }
    var view by remember { mutableIntStateOf(0) }
    val all = Store.products
    val have = all.filter { Store.stockOf(it) > 0 }
    val list = when (view) {
        1 -> have.sortedByDescending { Store.stockValue(it) }
        2 -> have.sortedByDescending { Store.stockOf(it) * it.sell }
        else -> all
    }
    val qtyTot = have.sumOf { Store.stockOf(it) }
    val costTot = have.sumOf { Store.stockValue(it) }
    val saleTot = have.sumOf { Store.stockOf(it) * it.sell }
    Column(Modifier.fillMaxSize()) {
        Header("Stock", t("+ Produit", "+ Product")) { if (Cfg.active()) add = true else lock = true }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = view == 0, onClick = { view = 0 }, label = { Text(t("Tous", "All")) })
            FilterChip(selected = view == 1, onClick = { view = if (view == 1) 0 else 1 }, label = { Text(t("📦 Stock physique & valeur d'achat", "📦 Physical stock & cost value")) })
            FilterChip(selected = view == 2, onClick = { view = if (view == 2) 0 else 2 }, label = { Text(t("💰 Valeur de vente", "💰 Sale value")) })
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (view == 1) item {
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFE3F2FD))) { Column(Modifier.padding(12.dp)) {
                    Text(t("Stock physique total : $qtyTot unité(s) · ${have.size} produit(s)", "Total physical stock: $qtyTot unit(s) · ${have.size} product(s)"), fontWeight = FontWeight.Bold)
                    Text(t("Valeur totale à l'achat : ", "Total cost value: ") + money(costTot), fontWeight = FontWeight.Bold, color = Blue)
                } }
            }
            if (view == 2) item {
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFE8F5E9))) { Column(Modifier.padding(12.dp)) {
                    Text(t("Valeur totale à la vente : ", "Total sale value: ") + money(saleTot), fontWeight = FontWeight.Bold, color = Green)
                    Text(t("Bénéfice potentiel : ", "Potential profit: ") + money(saleTot - costTot), color = Green)
                } }
            }
            items(list, key = { it.id }) { p ->
                val st = Store.stockOf(p); val low = st <= p.min
                if (view == 0) {
                    Card(onClick = { edit = p }, modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = if (low) Color(0xFFFFEBEE) else MaterialTheme.colorScheme.surfaceVariant)) {
                        Column(Modifier.padding(12.dp)) {
                            Text(p.name, fontWeight = FontWeight.Bold)
                            val uc = Store.unitCost(p)
                            Text(t("Achat ", "Cost ") + money(uc) + " · " + t("Vente ", "Price ") + money(p.sell) + " · " + t("Marge ", "Margin ") + money(p.sell - uc))
                            Text(if (st <= 0) t("⚠ RUPTURE DE STOCK", "⚠ OUT OF STOCK") else "Stock : $st" + if (low) t("  ⚠ stock bas (seuil ${p.min})", "  ⚠ low stock (alert ${p.min})") else "",
                                color = if (low) Red else Green, fontWeight = FontWeight.Bold)
                        }
                    }
                } else {
                    Card(onClick = { edit = p }, modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(p.name, fontWeight = FontWeight.Bold)
                                if (view == 1) Text("$st × " + money(Store.stockValue(p) / st), fontSize = 12.sp, color = Color.Gray)
                                else Text("$st × " + money(p.sell), fontSize = 12.sp, color = Color.Gray)
                            }
                            Text(if (view == 1) money(Store.stockValue(p)) else money(st * p.sell), fontWeight = FontWeight.Bold, color = if (view == 1) Blue else Green)
                        }
                    }
                }
            }
        }
    }
    if (lock) LockDialog { lock = false }
    if (add) AddStockDialog(null) { add = false }
    edit?.let { ProductDialog(it) { edit = null } }
}

/** « + Produit » : nouveau produit OU augmentation du stock d'un produit existant (FIFO / moyenne pondérée). */
@Composable fun AddStockDialog(pre: Product?, close: () -> Unit) {
    val ctx = LocalContext.current
    var existing by remember { mutableStateOf(pre != null) }
    var sel by remember { mutableStateOf(pre ?: Store.products.firstOrNull()) }
    var menu by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var buy by remember { mutableStateOf("") }
    var sell by remember { mutableStateOf("") }
    var qty by remember { mutableStateOf("") }
    var min by remember { mutableStateOf("5") }
    var cost by remember { mutableStateOf(sel?.let { fnum(Store.lastEntryCost(it)) } ?: "") }
    var sellEx by remember { mutableStateOf(sel?.let { fnum(it.sell) } ?: "") }
    var choose by remember { mutableStateOf<PendingAdd?>(null) }
    fun finish(pa: PendingAdd, method: String) {
        if (abs(pa.sell - pa.p.sell) > 0.001) Store.products.firstOrNull { it.id == pa.p.id }?.let { Store.saveProduct(it.copy(sell = pa.sell)) }
        Store.addStock(pa.p, pa.qty, pa.cost, method)
        toast(ctx, t("Stock mis à jour ✅", "Stock updated ✅"))
        close()
    }
    fun ok() {
        val q = qty.toIntOrNull() ?: 0
        if (!existing) {
            val b = buy.num(); val sv = sell.num()
            if (name.isBlank() || b == null || sv == null || q < 0) { toast(ctx, t("Nom, prix d'entrée, prix de vente et quantité requis", "Name, entry price, selling price and quantity required")); return }
            Store.saveProduct(Product(Store.id(), name.trim(), b, sv, q, min.toIntOrNull() ?: 0, lots = if (q > 0) listOf(Lot(q, b, System.currentTimeMillis())) else emptyList()))
            close()
        } else {
            val p = sel; val c = cost.num(); val sv = sellEx.num()
            if (p == null || q <= 0 || c == null || c < 0 || sv == null) { toast(ctx, t("Produit, quantité et prix d'entrée requis", "Product, quantity and entry price required")); return }
            val pa = PendingAdd(p, q, c, sv)
            if (abs(c - Store.lastEntryCost(p)) > 0.005) choose = pa else finish(pa, "same")
        }
    }
    Dlg(t("Ajouter au stock", "Add to stock"), { ok() }, close) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = !existing, onClick = { existing = false }, label = { Text(t("🆕 Nouveau produit", "🆕 New product")) })
            FilterChip(selected = existing, onClick = { if (Store.products.isEmpty()) toast(ctx, t("Aucun produit existant", "No existing product")) else existing = true }, label = { Text(t("➕ Produit existant", "➕ Existing product")) })
        }
        if (!existing) {
            F(t("Nom du produit", "Product name"), name, { name = it })
            F(t("Prix d'entrée en stock (unitaire)", "Entry price (per unit)"), buy, { buy = it }, true)
            F(t("Prix de vente", "Selling price"), sell, { sell = it }, true)
            F(t("Quantité reçue", "Quantity received"), qty, { qty = it }, true)
            F(t("Seuil d'alerte (rupture)", "Alert threshold"), min, { min = it }, true)
        } else {
            Box {
                OutlinedButton(onClick = { menu = true }, Modifier.fillMaxWidth()) { Text(sel?.let { "${it.name} (stock ${Store.stockOf(it)})" } ?: "—") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    Store.products.forEach { x ->
                        DropdownMenuItem(text = { Text("${x.name} (${Store.stockOf(x)})") }, onClick = { sel = x; cost = fnum(Store.lastEntryCost(x)); sellEx = fnum(x.sell); menu = false })
                    }
                }
            }
            sel?.let { Text(t("Stock actuel : ${Store.stockOf(it)} · Dernier prix d'entrée : ${money(Store.lastEntryCost(it))}", "Current stock: ${Store.stockOf(it)} · Last entry price: ${money(Store.lastEntryCost(it))}"), fontSize = 12.sp, color = Color.Gray) }
            F(t("Quantité à ajouter", "Quantity to add"), qty, { qty = it }, true)
            F(t("Prix d'entrée en stock (unitaire)", "Entry price (per unit)"), cost, { cost = it }, true)
            F(t("Prix de vente", "Selling price"), sellEx, { sellEx = it }, true)
            val c = cost.num()
            if (c != null && sel != null && abs(c - Store.lastEntryCost(sel!!)) > 0.005)
                Text(t("⚠ Nouveau prix d'entrée : à la validation, choisissez FIFO ou moyenne pondérée.", "⚠ New entry price: on validation, choose FIFO or weighted average."), fontSize = 12.sp, color = Color(0xFFEF6C00))
        }
    }
    choose?.let { pa ->
        val st = Store.stockOf(pa.p)
        val avg = if (st > 0) (Store.stockValue(pa.p) + pa.qty * pa.cost) / (st + pa.qty) else pa.cost
        AlertDialog(onDismissRequest = { choose = null },
            title = { Text(t("Prix d'entrée modifié", "Entry price changed")) },
            text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(t("Ancien prix : ${money(Store.lastEntryCost(pa.p))} → nouveau prix : ${money(pa.cost)}.\nChoisissez le recalcul du prix unitaire :", "Old price: ${money(Store.lastEntryCost(pa.p))} → new price: ${money(pa.cost)}.\nChoose how the unit price is recalculated:"))
                Button(onClick = { finish(pa, "fifo") }, Modifier.fillMaxWidth()) { Text("FIFO – " + t("premier entré, premier sorti", "first in, first out")) }
                Text(t("Les unités les plus anciennes sont vendues d'abord, chacune à son propre prix d'entrée. Prix unitaire actuel : ${money(Store.unitCost(pa.p))}.", "The oldest units are sold first, each at its own entry price. Current unit price: ${money(Store.unitCost(pa.p))}."), fontSize = 12.sp, color = Color.Gray)
                Button(onClick = { finish(pa, "avg") }, Modifier.fillMaxWidth()) { Text(t("Moyenne pondérée", "Weighted average")) }
                Text(t("Un seul prix unitaire moyen pour tout le stock : ${money(avg)}.", "A single average unit price for the whole stock: ${money(avg)}."), fontSize = 12.sp, color = Color.Gray)
            } },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { choose = null }) { Text(t("Annuler", "Cancel")) } })
    }
}

/** Modification d'un produit existant. */
@Composable fun ProductDialog(p: Product, close: () -> Unit) {
    val ctx = LocalContext.current
    var name by remember { mutableStateOf(p.name) }
    var buy by remember { mutableStateOf(fnum(Store.unitCost(p))) }
    var sell by remember { mutableStateOf(fnum(p.sell)) }
    var stock by remember { mutableStateOf(Store.stockOf(p).toString()) }
    var min by remember { mutableStateOf(p.min.toString()) }
    var del by remember { mutableStateOf(false) }
    var lock by remember { mutableStateOf(false) }
    var restock by remember { mutableStateOf(false) }
    fun ok() {
        val b = buy.num(); val s = sell.num()
        if (name.isBlank() || b == null || s == null) { toast(ctx, t("Nom, prix d'achat et prix de vente requis", "Name, cost and price required")); return }
        val st = stock.toIntOrNull() ?: 0
        // Après l'essai / la licence : impossible d'ajouter du stock
        if (!Cfg.active() && st > Store.stockOf(p)) { lock = true; return }
        val n0 = st + Store.sold(p)
        val lots = if (abs(b - Store.unitCost(p)) > 0.005) listOf(Lot(n0, b, System.currentTimeMillis())) else fixLots(p.lotList(), n0)
        Store.saveProduct(p.copy(name = name.trim(), buy = b, sell = s, stock0 = n0, min = min.toIntOrNull() ?: 0, lots = lots))
        close()
    }
    Dlg(t("Modifier le produit", "Edit product"), { ok() }, close) {
        F(t("Nom du produit", "Product name"), name, { name = it })
        F(t("Prix d'achat (unitaire actuel)", "Cost price (current unit)"), buy, { buy = it }, true)
        F(t("Prix de vente", "Selling price"), sell, { sell = it }, true)
        F(t("Quantité en stock", "Quantity in stock"), stock, { stock = it }, true)
        F(t("Seuil d'alerte (rupture)", "Alert threshold"), min, { min = it }, true)
        OutlinedButton(onClick = { if (Cfg.active()) restock = true else lock = true }, Modifier.fillMaxWidth()) { Text("➕ " + t("Réapprovisionner (nouveau prix d'entrée)", "Restock (new entry price)")) }
        TextButton(onClick = { del = true }) { Text(t("Supprimer ce produit", "Delete this product"), color = Red) }
    }
    if (restock) AddStockDialog(p) { restock = false; close() }
    if (lock) LockDialog { lock = false }
    if (del) Confirm(t("Supprimer « ${p.name} » ?", "Delete \"${p.name}\"?"), { Store.deleteProduct(p); close() }, { del = false })
}

// ---------- Dettes ----------
fun remind(ctx: Context, d: Debt, whatsapp: Boolean) {
    val msg = t("Bonjour ${d.customer}, rappel de ${Cfg.shop.value} : vous nous devez ${money(d.rest)}. Merci de passer régler. Cordialement.",
        "Hello ${d.customer}, reminder from ${Cfg.shop.value}: you owe us ${money(d.rest)}. Please settle at your convenience. Kind regards.")
    if (d.phone.isBlank()) { toast(ctx, t("Aucun numéro enregistré pour ce client", "No phone number for this customer")); return }
    val i = if (whatsapp) Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/${d.phone.filter { it.isDigit() }}?text=${Uri.encode(msg)}"))
    else Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${d.phone}")).putExtra("sms_body", msg)
    runCatching { ctx.startActivity(i) }.onFailure { toast(ctx, t("Application indisponible", "App unavailable")) }
}

@Composable fun DebtsScreen() {
    val ctx = LocalContext.current
    var add by remember { mutableStateOf(false) }
    var pay by remember { mutableStateOf<Debt?>(null) }
    var del by remember { mutableStateOf<Debt?>(null) }
    val list = Store.debts.sortedByDescending { it.rest > 0.001 }
    Column(Modifier.fillMaxSize()) {
        Header(t("Dettes clients", "Customer debts"), t("+ Dette", "+ Debt")) { add = true }
        Text(t("Total à recouvrer : ", "Total to collect: ") + money(list.sumOf { it.rest }), Modifier.padding(horizontal = 16.dp), fontWeight = FontWeight.Bold, color = Red)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(list, key = { it.id }) { d ->
                val open = d.rest > 0.001
                Card { Column(Modifier.padding(12.dp)) {
                    Text(d.customer, fontWeight = FontWeight.Bold)
                    Text(if (open) t("Reste ${money(d.rest)} sur ${money(d.amount)}", "Balance ${money(d.rest)} of ${money(d.amount)}") else t("Soldée (${money(d.amount)})", "Settled (${money(d.amount)})"), color = if (open) Red else Green)
                    if (d.note.isNotBlank()) Text(d.note, fontSize = 12.sp, color = Color.Gray)
                    Text(dt(d.date) + if (d.phone.isNotBlank()) " · ${d.phone}" else "", fontSize = 12.sp, color = Color.Gray)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (open) {
                            TextButton(onClick = { pay = d }) { Text(t("Encaisser", "Collect")) }
                            TextButton(onClick = { remind(ctx, d, false) }) { Text("SMS") }
                            TextButton(onClick = { remind(ctx, d, true) }) { Text("WhatsApp") }
                        }
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = { del = d }) { Icon(Icons.Filled.Delete, t("Supprimer", "Delete")) }
                    }
                } }
            }
        }
    }
    if (add) DebtDialog { add = false }
    pay?.let { d -> PayDialog(d) { pay = null } }
    del?.let { d -> Confirm(t("Supprimer cette dette ?", "Delete this debt?"), { Store.deleteDebt(d); del = null }, { del = null }) }
}

@Composable fun DebtDialog(close: () -> Unit) {
    val ctx = LocalContext.current
    var name by remember { mutableStateOf("") }; var phone by remember { mutableStateOf("") }
    var amount by remember { mutableStateOf("") }; var note by remember { mutableStateOf("") }
    Dlg(t("Nouvelle dette", "New debt"), {
        val a = amount.num()
        if (name.isBlank() || a == null || a <= 0) toast(ctx, t("Nom et montant requis", "Name and amount required"))
        else { Store.saveDebt(Debt(Store.id(), System.currentTimeMillis(), name.trim(), phone.trim(), a, 0.0, note.trim())); Store.ensureCustomer(name.trim(), phone.trim()); close() }
    }, close) {
        F(t("Nom du client", "Customer name"), name, { name = it }); F(t("Téléphone (ex: 22890000000)", "Phone (e.g. 22890000000)"), phone, { phone = it })
        F(t("Montant dû", "Amount owed"), amount, { amount = it }, true); F("Note", note, { note = it })
    }
}

@Composable fun PayDialog(d: Debt, close: () -> Unit) {
    val ctx = LocalContext.current
    var a by remember { mutableStateOf(d.rest.toLong().toString()) }
    Dlg(t("Encaisser – ", "Collect – ") + d.customer, {
        val v = a.num()
        if (v == null || v <= 0) toast(ctx, t("Montant invalide", "Invalid amount")) else { Store.payDebt(d, v.coerceAtMost(d.rest)); close() }
    }, close) { Text(t("Reste dû : ", "Balance: ") + money(d.rest)); F(t("Montant reçu", "Amount received"), a, { a = it }, true) }
}

// ---------- Dépenses ----------
@Composable fun ExpensesScreen() {
    val ctx = LocalContext.current
    var add by remember { mutableStateOf(false) }
    var label by remember { mutableStateOf("") }; var amt by remember { mutableStateOf("") }
    val m0 = monthStart(System.currentTimeMillis())
    Column(Modifier.fillMaxSize()) {
        Header(t("Dépenses", "Expenses"), t("+ Dépense", "+ Expense")) { add = true }
        Text(t("Ce mois : ", "This month: ") + money(Store.expenses.filter { it.date >= m0 }.sumOf { it.amount }), Modifier.padding(horizontal = 16.dp), fontWeight = FontWeight.Bold, color = Red)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(Store.expenses, key = { it.id }) { e ->
                Card { Row(Modifier.padding(12.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text(e.label, fontWeight = FontWeight.Bold); Text(dt(e.date), fontSize = 12.sp, color = Color.Gray) }
                    Text(money(e.amount), color = Red, fontWeight = FontWeight.Bold)
                    IconButton(onClick = { Store.deleteExpense(e) }) { Icon(Icons.Filled.Delete, t("Supprimer", "Delete")) }
                } }
            }
        }
    }
    if (add) Dlg(t("Nouvelle dépense", "New expense"), {
        val a = amt.num()
        if (label.isBlank() || a == null || a <= 0) toast(ctx, t("Libellé et montant requis", "Label and amount required"))
        else { Store.saveExpense(Expense(Store.id(), System.currentTimeMillis(), label.trim(), a)); label = ""; amt = ""; add = false }
    }, { add = false }) { F(t("Libellé (loyer, transport...)", "Label (rent, transport...)"), label, { label = it }); F(t("Montant", "Amount"), amt, { amt = it }, true) }
}

// ---------- Statistiques ----------
@Composable fun Bars(vals: List<Double>, labels: List<String>) {
    val mx = (vals.maxOrNull() ?: 0.0).coerceAtLeast(1.0)
    Canvas(Modifier.fillMaxWidth().height(140.dp)) {
        val w = size.width / vals.size
        vals.forEachIndexed { i, v ->
            val h = (v / mx).toFloat() * size.height
            drawRect(Blue, Offset(i * w + w * 0.15f, size.height - h), Size(w * 0.7f, h))
        }
    }
    Row(Modifier.fillMaxWidth()) { labels.forEach { Text(it, Modifier.weight(1f), fontSize = 10.sp, textAlign = TextAlign.Center) } }
}

@Composable fun StatsScreen() {
    var per by remember { mutableIntStateOf(0) }
    val now = System.currentTimeMillis(); val d0 = dayStart(now)
    val from = when (per) { 0 -> d0; 1 -> d0 - 6 * DAY; else -> monthStart(now) }
    val s = Store.sales.filter { it.date >= from }
    val ex = Store.expenses.filter { it.date >= from }.sumOf { it.amount }
    val pr = s.sumOf { it.profit }
    val days = (6 downTo 0).map { d0 - it * DAY }
    val vals = days.map { d -> Store.sales.filter { it.date >= d && it.date < d + DAY }.sumOf { it.total } }
    val labels = days.map { SimpleDateFormat("dd/MM", Locale.US).format(Date(it)) }
    val top = s.flatMap { it.items }.groupBy { it.name }.map { (k, v) -> Triple(k, v.sumOf { it.qty }, v.sumOf { it.profit }) }.sortedByDescending { it.third }.take(5)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(t("Statistiques", "Statistics"), fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(t("Jour", "Day"), t("Semaine", "Week"), t("Mois", "Month")).forEachIndexed { i, n -> FilterChip(selected = per == i, onClick = { per = i }, label = { Text(n) }) }
        }
        Stat(t("Nombre de factures", "Number of invoices"), s.size.toString(), Blue)
        Stat(t("Chiffre d'affaires", "Revenue"), money(s.sumOf { it.total }), Blue)
        Stat(t("Bénéfice brut", "Gross profit"), money(pr), Green)
        Stat(t("Dépenses", "Expenses"), money(ex), Red)
        Stat(t("Bénéfice net", "Net profit"), money(pr - ex), if (pr - ex >= 0) Green else Red)
        Text(t("Ventes des 7 derniers jours", "Sales over the last 7 days"), fontWeight = FontWeight.Bold)
        Bars(vals, labels)
        if (top.isNotEmpty()) {
            Text(t("Meilleurs produits (bénéfice)", "Best products (profit)"), fontWeight = FontWeight.Bold)
            top.forEach { Text("• ${it.first} : ${it.second} → ${money(it.third)}") }
        }
    }
}

// ---------- Assistant IA ----------
@Composable fun AiScreen() {
    var k by remember { mutableIntStateOf(0) }
    val tips = remember(k) { Ai.advise() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("🤖 " + t("Assistant Smart Business", "Smart Business assistant"), fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text(t("Analyse de vos ventes, stocks, dettes et dépenses (calcul local, sans internet).", "Analysis of your sales, stock, debts and expenses (local, no internet needed)."), color = Color.Gray)
        tips.forEach { Card(Modifier.fillMaxWidth()) { Text(it, Modifier.padding(14.dp)) } }
        Button(onClick = { k++ }, Modifier.fillMaxWidth()) { Text(t("Actualiser l'analyse", "Refresh analysis")) }
    }
}
