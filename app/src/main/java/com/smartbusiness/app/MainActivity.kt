package com.smartbusiness.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

val Blue = Color(0xFF1565C0)
val Gold = Color(0xFFFFB300)
val Green = Color(0xFF2E7D32)
val Red = Color(0xFFC62828)

fun toast(c: Context, m: String) = Toast.makeText(c, m, Toast.LENGTH_LONG).show()

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        Reminders.schedule(this)
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Blue, secondary = Gold, tertiary = Green)) {
                Surface(Modifier.fillMaxSize()) { App() }
            }
        }
    }
}

@Composable fun App() {
    var tab by remember { mutableIntStateOf(0) }
    var sub by remember { mutableStateOf<String?>(null) }
    BackHandler(tab == 4 && sub != null) { sub = null }
    val items = listOf("Accueil" to Icons.Filled.Home, "Ventes" to Icons.Filled.ShoppingCart, "Stock" to Icons.Filled.List, "Dettes" to Icons.Filled.Person, "Plus" to Icons.Filled.Menu)
    Scaffold(bottomBar = {
        NavigationBar {
            items.forEachIndexed { i, (n, ic) ->
                NavigationBarItem(selected = tab == i, onClick = { tab = i; sub = null }, icon = { Icon(ic, n) }, label = { Text(n, fontSize = 11.sp) })
            }
        }
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (tab == 4 && sub != null) TextButton(onClick = { sub = null }) { Text("← Retour") }
            when (tab) {
                0 -> Home { tab = it }
                1 -> SalesScreen()
                2 -> StockScreen()
                3 -> DebtsScreen()
                else -> when (sub) {
                    null -> More { sub = it }
                    "exp" -> ExpensesScreen()
                    "stats" -> StatsScreen()
                    "ai" -> AiScreen()
                    else -> BackupScreen()
                }
            }
        }
    }
}

// ---------- Composants utilitaires ----------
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

@Composable fun F(label: String, v: String, on: (String) -> Unit, numeric: Boolean = false) {
    OutlinedTextField(
        value = v, onValueChange = on, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = if (numeric) KeyboardType.Decimal else KeyboardType.Text)
    )
}

@Composable fun Dlg(title: String, onOk: () -> Unit, onClose: () -> Unit, okText: String = "Valider", content: @Composable ColumnScope.() -> Unit) {
    AlertDialog(
        onDismissRequest = onClose, title = { Text(title) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() } },
        confirmButton = { Button(onClick = onOk) { Text(okText) } },
        dismissButton = { TextButton(onClick = onClose) { Text("Annuler") } }
    )
}

@Composable fun Confirm(msg: String, onYes: () -> Unit, onNo: () -> Unit) {
    AlertDialog(onDismissRequest = onNo, text = { Text(msg) },
        confirmButton = { Button(onClick = onYes) { Text("Oui") } },
        dismissButton = { TextButton(onClick = onNo) { Text("Non") } })
}

// ---------- Accueil ----------
@Composable fun Home(go: (Int) -> Unit) {
    val t0 = dayStart(System.currentTimeMillis())
    val s = Store.sales.filter { it.date >= t0 }
    val e = Store.expenses.filter { it.date >= t0 }.sumOf { it.amount }
    val sum = s.sumOf { it.total }; val pr = s.sumOf { it.profit }
    val low = Store.products.filter { it.stock <= it.min }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(R.drawable.logo), null, Modifier.size(64.dp))
            Spacer(Modifier.width(12.dp))
            Column { Text(Store.shop.value, fontSize = 22.sp, fontWeight = FontWeight.Bold); Text("Résumé du jour", color = Color.Gray) }
        }
        Stat("Ventes du jour", money(sum), Blue)
        Stat("Bénéfice brut", money(pr), Green)
        Stat("Dépenses du jour", money(e), Red)
        Stat("Bénéfice net", money(pr - e), if (pr - e >= 0) Green else Red)
        Stat("Dettes clients à recouvrer", money(Store.debts.sumOf { it.rest }), Color(0xFFEF6C00))
        if (low.isNotEmpty()) Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFFFEBEE))) {
            Column(Modifier.padding(12.dp)) {
                Text("⚠ Alertes de stock", fontWeight = FontWeight.Bold, color = Red)
                low.forEach { Text("• ${it.name} : " + if (it.stock <= 0) "RUPTURE" else "${it.stock} restant(s)") }
            }
        }
        Button(onClick = { go(1) }, Modifier.fillMaxWidth()) { Text("+ Nouvelle vente") }
    }
}

// ---------- Ventes ----------
@Composable fun SalesScreen() {
    val ctx = LocalContext.current
    var dlg by remember { mutableStateOf(false) }
    var del by remember { mutableStateOf<Sale?>(null) }
    Column(Modifier.fillMaxSize()) {
        Header("Ventes", "+ Vente") { if (Store.products.isEmpty()) toast(ctx, "Ajoutez d'abord des produits dans Stock") else dlg = true }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(Store.sales, key = { it.id }) { s ->
                Card { Column(Modifier.padding(12.dp)) {
                    Text("${s.product} × ${s.qty}", fontWeight = FontWeight.Bold)
                    Text("Total ${money(s.total)} · Bénéfice ${money(s.profit)}")
                    Text(dt(s.date) + if (s.customer.isNotBlank()) " · ${s.customer}" else "", color = Color.Gray, fontSize = 12.sp)
                    if (s.paid < s.total - 0.001) Text("Payé ${money(s.paid)} — reste ${money(s.total - s.paid)}", color = Red)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { shareFile(ctx, Pdf.make(ctx, s, false), "application/pdf", "Reçu ${Store.shop.value}") }) { Text("Reçu PDF") }
                        TextButton(onClick = { shareFile(ctx, Pdf.make(ctx, s, true), "application/pdf", "Facture ${Store.shop.value}") }) { Text("Facture PDF") }
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = { del = s }) { Icon(Icons.Filled.Delete, "Supprimer") }
                    }
                } }
            }
        }
    }
    if (dlg) SaleDialog { dlg = false }
    del?.let { s -> Confirm("Annuler cette vente ? Le stock sera remis.", { Store.deleteSale(s); del = null }, { del = null }) }
}

@Composable fun SaleDialog(close: () -> Unit) {
    val ctx = LocalContext.current
    var p by remember { mutableStateOf(Store.products.first()) }
    var menu by remember { mutableStateOf(false) }
    var qty by remember { mutableStateOf("1") }
    var price by remember { mutableStateOf(p.sell.toLong().toString()) }
    var cust by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var paid by remember { mutableStateOf("") }
    fun ok() {
        val q = qty.toIntOrNull() ?: 0; val pr = price.num() ?: -1.0
        if (q <= 0 || pr < 0) { toast(ctx, "Quantité ou prix invalide"); return }
        if (q > p.stock) { toast(ctx, "Stock insuffisant (${p.stock})"); return }
        val tot = q * pr
        val pd = if (paid.isBlank()) tot else (paid.num() ?: tot).coerceIn(0.0, tot)
        if (pd < tot && cust.isBlank()) { toast(ctx, "Nom du client requis pour une vente à crédit"); return }
        Store.addSale(p, q, pr, cust.trim(), phone.trim(), pd)
        close()
    }
    Dlg("Nouvelle vente", { ok() }, close) {
        Box {
            OutlinedButton(onClick = { menu = true }, Modifier.fillMaxWidth()) { Text("${p.name} (stock ${p.stock})") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                Store.products.forEach { x ->
                    DropdownMenuItem(text = { Text("${x.name} (${x.stock})") }, onClick = { p = x; price = x.sell.toLong().toString(); menu = false })
                }
            }
        }
        F("Quantité", qty, { qty = it }, true)
        F("Prix unitaire", price, { price = it }, true)
        Text("Total : ${money((qty.toIntOrNull() ?: 0) * (price.num() ?: 0.0))}", fontWeight = FontWeight.Bold)
        F("Client (facultatif)", cust, { cust = it })
        F("Téléphone client", phone, { phone = it })
        F("Montant payé (vide = tout payé)", paid, { paid = it }, true)
    }
}

// ---------- Stock ----------
@Composable fun StockScreen() {
    var edit by remember { mutableStateOf<Product?>(null) }
    var add by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        Header("Stock", "+ Produit") { add = true }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(Store.products, key = { it.id }) { p ->
                val low = p.stock <= p.min
                Card(onClick = { edit = p }, modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = if (low) Color(0xFFFFEBEE) else MaterialTheme.colorScheme.surfaceVariant)) {
                    Column(Modifier.padding(12.dp)) {
                        Text(p.name, fontWeight = FontWeight.Bold)
                        Text("Achat ${money(p.buy)} · Vente ${money(p.sell)} · Marge ${money(p.sell - p.buy)}")
                        Text(if (p.stock <= 0) "⚠ RUPTURE DE STOCK" else "Stock : ${p.stock}" + if (low) "  ⚠ stock bas (seuil ${p.min})" else "", color = if (low) Red else Green, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
    if (add) ProductDialog(null) { add = false }
    edit?.let { ProductDialog(it) { edit = null } }
}

@Composable fun ProductDialog(p: Product?, close: () -> Unit) {
    val ctx = LocalContext.current
    var name by remember { mutableStateOf(p?.name ?: "") }
    var buy by remember { mutableStateOf(p?.buy?.toLong()?.toString() ?: "") }
    var sell by remember { mutableStateOf(p?.sell?.toLong()?.toString() ?: "") }
    var stock by remember { mutableStateOf(p?.stock?.toString() ?: "") }
    var min by remember { mutableStateOf(p?.min?.toString() ?: "5") }
    var del by remember { mutableStateOf(false) }
    fun ok() {
        val b = buy.num(); val s = sell.num()
        if (name.isBlank() || b == null || s == null) { toast(ctx, "Nom, prix d'achat et prix de vente requis"); return }
        val n = Product(p?.id ?: Store.id(), name.trim(), b, s, stock.toIntOrNull() ?: 0, min.toIntOrNull() ?: 0)
        if (p == null) Store.products.add(0, n) else { val i = Store.products.indexOfFirst { it.id == p.id }; if (i >= 0) Store.products[i] = n }
        Store.save(); close()
    }
    Dlg(if (p == null) "Nouveau produit" else "Modifier le produit", { ok() }, close) {
        F("Nom du produit", name, { name = it })
        F("Prix d'achat", buy, { buy = it }, true)
        F("Prix de vente", sell, { sell = it }, true)
        F("Quantité en stock", stock, { stock = it }, true)
        F("Seuil d'alerte (rupture)", min, { min = it }, true)
        if (p != null) TextButton(onClick = { del = true }) { Text("Supprimer ce produit", color = Red) }
    }
    if (del && p != null) Confirm("Supprimer « ${p.name} » ?", { Store.products.removeAll { it.id == p.id }; Store.save(); close() }, { del = false })
}

// ---------- Dettes ----------
fun remind(ctx: Context, d: Debt, whatsapp: Boolean) {
    val msg = "Bonjour ${d.customer}, rappel de ${Store.shop.value} : vous nous devez ${money(d.rest)}. Merci de passer régler. Cordialement."
    val i = if (whatsapp) Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/${d.phone.filter { it.isDigit() }}?text=${Uri.encode(msg)}"))
    else Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${d.phone}")).putExtra("sms_body", msg)
    if (d.phone.isBlank()) { toast(ctx, "Aucun numéro enregistré pour ce client"); return }
    runCatching { ctx.startActivity(i) }.onFailure { toast(ctx, "Application indisponible") }
}

@Composable fun DebtsScreen() {
    val ctx = LocalContext.current
    var add by remember { mutableStateOf(false) }
    var pay by remember { mutableStateOf<Debt?>(null) }
    var del by remember { mutableStateOf<Debt?>(null) }
    val list = Store.debts.sortedByDescending { it.rest > 0.001 }
    Column(Modifier.fillMaxSize()) {
        Header("Dettes clients", "+ Dette") { add = true }
        Text("Total à recouvrer : ${money(Store.debts.sumOf { it.rest })}", Modifier.padding(horizontal = 16.dp), fontWeight = FontWeight.Bold, color = Red)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(list, key = { it.id }) { d ->
                val open = d.rest > 0.001
                Card { Column(Modifier.padding(12.dp)) {
                    Text(d.customer, fontWeight = FontWeight.Bold)
                    Text(if (open) "Reste ${money(d.rest)} sur ${money(d.amount)}" else "Soldée (${money(d.amount)})", color = if (open) Red else Green)
                    if (d.note.isNotBlank()) Text(d.note, fontSize = 12.sp, color = Color.Gray)
                    Text(dt(d.date) + if (d.phone.isNotBlank()) " · ${d.phone}" else "", fontSize = 12.sp, color = Color.Gray)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (open) {
                            TextButton(onClick = { pay = d }) { Text("Encaisser") }
                            TextButton(onClick = { remind(ctx, d, false) }) { Text("SMS") }
                            TextButton(onClick = { remind(ctx, d, true) }) { Text("WhatsApp") }
                        }
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = { del = d }) { Icon(Icons.Filled.Delete, "Supprimer") }
                    }
                } }
            }
        }
    }
    if (add) DebtDialog { add = false }
    pay?.let { d -> PayDialog(d) { pay = null } }
    del?.let { d -> Confirm("Supprimer cette dette ?", { Store.debts.remove(d); Store.save(); del = null }, { del = null }) }
}

@Composable fun DebtDialog(close: () -> Unit) {
    val ctx = LocalContext.current
    var name by remember { mutableStateOf("") }; var phone by remember { mutableStateOf("") }
    var amount by remember { mutableStateOf("") }; var note by remember { mutableStateOf("") }
    Dlg("Nouvelle dette", {
        val a = amount.num()
        if (name.isBlank() || a == null || a <= 0) toast(ctx, "Nom et montant requis")
        else { Store.debts.add(0, Debt(Store.id(), System.currentTimeMillis(), name.trim(), phone.trim(), a, 0.0, note.trim())); Store.save(); close() }
    }, close) {
        F("Nom du client", name, { name = it }); F("Téléphone (ex: 22890000000)", phone, { phone = it })
        F("Montant dû", amount, { amount = it }, true); F("Note", note, { note = it })
    }
}

@Composable fun PayDialog(d: Debt, close: () -> Unit) {
    val ctx = LocalContext.current
    var a by remember { mutableStateOf(d.rest.toLong().toString()) }
    Dlg("Encaisser – ${d.customer}", {
        val v = a.num()
        if (v == null || v <= 0) toast(ctx, "Montant invalide") else { Store.payDebt(d, v.coerceAtMost(d.rest)); close() }
    }, close) { Text("Reste dû : ${money(d.rest)}"); F("Montant reçu", a, { a = it }, true) }
}

// ---------- Dépenses ----------
@Composable fun ExpensesScreen() {
    val ctx = LocalContext.current
    var add by remember { mutableStateOf(false) }
    var label by remember { mutableStateOf("") }; var amt by remember { mutableStateOf("") }
    val m0 = monthStart(System.currentTimeMillis())
    Column(Modifier.fillMaxSize()) {
        Header("Dépenses", "+ Dépense") { add = true }
        Text("Ce mois : ${money(Store.expenses.filter { it.date >= m0 }.sumOf { it.amount })}", Modifier.padding(horizontal = 16.dp), fontWeight = FontWeight.Bold, color = Red)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(Store.expenses, key = { it.id }) { e ->
                Card { Row(Modifier.padding(12.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text(e.label, fontWeight = FontWeight.Bold); Text(dt(e.date), fontSize = 12.sp, color = Color.Gray) }
                    Text(money(e.amount), color = Red, fontWeight = FontWeight.Bold)
                    IconButton(onClick = { Store.expenses.remove(e); Store.save() }) { Icon(Icons.Filled.Delete, "Supprimer") }
                } }
            }
        }
    }
    if (add) Dlg("Nouvelle dépense", {
        val a = amt.num()
        if (label.isBlank() || a == null || a <= 0) toast(ctx, "Libellé et montant requis")
        else { Store.expenses.add(0, Expense(Store.id(), System.currentTimeMillis(), label.trim(), a)); Store.save(); label = ""; amt = ""; add = false }
    }, { add = false }) { F("Libellé (loyer, transport...)", label, { label = it }); F("Montant", amt, { amt = it }, true) }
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
    val labels = days.map { SimpleDateFormat("dd/MM", Locale.FRANCE).format(Date(it)) }
    val top = s.groupBy { it.product }.map { (k, v) -> Triple(k, v.sumOf { it.qty }, v.sumOf { it.profit }) }.sortedByDescending { it.third }.take(5)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Statistiques", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Jour", "Semaine", "Mois").forEachIndexed { i, n -> FilterChip(selected = per == i, onClick = { per = i }, label = { Text(n) }) }
        }
        Stat("Nombre de ventes", s.size.toString(), Blue)
        Stat("Chiffre d'affaires", money(s.sumOf { it.total }), Blue)
        Stat("Bénéfice brut", money(pr), Green)
        Stat("Dépenses", money(ex), Red)
        Stat("Bénéfice net", money(pr - ex), if (pr - ex >= 0) Green else Red)
        Text("Ventes des 7 derniers jours", fontWeight = FontWeight.Bold)
        Bars(vals, labels)
        if (top.isNotEmpty()) {
            Text("Meilleurs produits (bénéfice)", fontWeight = FontWeight.Bold)
            top.forEach { Text("• ${it.first} : ${it.second} vendu(s) → ${money(it.third)}") }
        }
    }
}

// ---------- Assistant IA ----------
@Composable fun AiScreen() {
    var k by remember { mutableIntStateOf(0) }
    val tips = remember(k) { Ai.advise() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("🤖 Assistant Smart Business", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text("Analyse de vos ventes, stocks, dettes et dépenses (calcul local, sans internet).", color = Color.Gray)
        tips.forEach { Card(Modifier.fillMaxWidth()) { Text(it, Modifier.padding(14.dp)) } }
        Button(onClick = { k++ }, Modifier.fillMaxWidth()) { Text("Actualiser l'analyse") }
    }
}

// ---------- Plus ----------
@Composable fun More(open: (String) -> Unit) {
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Plus", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        listOf("exp" to "💸 Dépenses", "stats" to "📊 Statistiques", "ai" to "🤖 Assistant IA", "backup" to "💾 Sauvegarde, export & restauration").forEach { (k, n) ->
            Card(onClick = { open(k) }, modifier = Modifier.fillMaxWidth()) { Text(n, Modifier.padding(18.dp), fontSize = 17.sp) }
        }
    }
}

// ---------- Sauvegarde / Export / Restauration ----------
fun backupFile(ctx: Context): File {
    val dir = File(ctx.cacheDir, "backups").apply { mkdirs() }
    val f = File(dir, "SmartBusiness_" + SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date()) + ".json")
    f.writeText(Store.toJson()); return f
}

@Composable fun BackupScreen() {
    val ctx = LocalContext.current
    var email by remember { mutableStateOf("") }
    var name by remember { mutableStateOf(Store.shop.value) }
    var ph by remember { mutableStateOf(Store.shopPhone.value) }
    var pending by remember { mutableStateOf<String?>(null) }
    val saveL = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { u ->
        if (u != null) runCatching { ctx.contentResolver.openOutputStream(u)!!.use { it.write(Store.toJson().toByteArray()) } }
            .onSuccess { toast(ctx, "Sauvegarde enregistrée") }.onFailure { toast(ctx, "Échec : ${it.message}") }
    }
    val openL = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) runCatching { ctx.contentResolver.openInputStream(u)!!.use { it.readBytes().toString(Charsets.UTF_8) } }
            .onSuccess { pending = it }.onFailure { toast(ctx, "Lecture impossible") }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Ma boutique", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        F("Nom de la boutique", name, { name = it }); F("Téléphone", ph, { ph = it })
        Button(onClick = { Store.shop.value = name.ifBlank { "Ma Boutique" }; Store.shopPhone.value = ph; Store.save(); toast(ctx, "Enregistré") }, Modifier.fillMaxWidth()) { Text("Enregistrer") }
        HorizontalDivider()
        Text("Sauvegarde & restauration", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text("Les données sont enregistrées automatiquement sur ce téléphone. ${Store.products.size} produit(s), ${Store.sales.size} vente(s), ${Store.debts.size} dette(s), ${Store.expenses.size} dépense(s).", color = Color.Gray)
        F("E-mail destinataire (facultatif)", email, { email = it })
        Button(onClick = { shareFile(ctx, backupFile(ctx), "application/json", "Sauvegarde Smart Business - ${Store.shop.value}", email, "Sauvegarde complète de ${Store.shop.value} du ${dt(System.currentTimeMillis())}") }, Modifier.fillMaxWidth()) { Text("📧 Exporter et envoyer par e-mail") }
        OutlinedButton(onClick = { shareFile(ctx, backupFile(ctx), "application/json", "Sauvegarde Smart Business") }, Modifier.fillMaxWidth()) { Text("📤 Partager (Drive, WhatsApp...)") }
        OutlinedButton(onClick = { saveL.launch("SmartBusiness_" + SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date()) + ".json") }, Modifier.fillMaxWidth()) { Text("💾 Enregistrer dans un fichier") }
        Button(onClick = { openL.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Green)) { Text("♻️ Charger / restaurer une sauvegarde") }
    }
    pending?.let { txt ->
        Confirm("Restaurer cette sauvegarde ? Toutes les données actuelles seront remplacées.", {
            runCatching { Store.restore(txt) }.onSuccess { name = Store.shop.value; ph = Store.shopPhone.value; toast(ctx, "Données restaurées ✅") }.onFailure { toast(ctx, "Fichier de sauvegarde invalide") }
            pending = null
        }, { pending = null })
    }
}
