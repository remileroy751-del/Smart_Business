package com.smartbusiness.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Cfg.init(this); Store.init(this)
        val app = applicationContext
        Store.onChange = { Sync.kick(app) }
        Reminders.schedule(this)
        if (Cfg.cShop.value.isNotBlank() && Cfg.auto.value) Reminders.scheduleSync(this)
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        // Synchronisation immédiate dès le retour de la connexion internet
        runCatching {
            val cm = getSystemService(ConnectivityManager::class.java)
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) { Sync.kickNow(app) }
            })
        }
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Blue, secondary = Gold, tertiary = Green)) {
                Surface(Modifier.fillMaxSize()) { if (!Cfg.setup.value) Onboarding() else App() }
            }
        }
    }
    override fun onStart() { super.onStart(); Cfg.fg = true }
    override fun onStop() { super.onStop(); Cfg.fg = false }
}

@Composable fun LogoImg(size: Dp) {
    val c = LocalContext.current
    val v = Cfg.logoVer.intValue
    val bmp = remember(v) { Logo.bitmap(c).asImageBitmap() }
    Image(bmp, null, Modifier.size(size).clip(RoundedCornerShape(size / 5)))
}

fun licText(): String {
    val n = Cfg.now()
    return when {
        Cfg.licEnd.longValue > n -> t("Licence active : ${Cfg.daysLeft(Cfg.licEnd.longValue)} jour(s) restant(s)", "License active: ${Cfg.daysLeft(Cfg.licEnd.longValue)} day(s) left")
        Cfg.trialEnd.longValue > n -> t("Essai gratuit : ${Cfg.daysLeft(Cfg.trialEnd.longValue)} jour(s) restant(s)", "Free trial: ${Cfg.daysLeft(Cfg.trialEnd.longValue)} day(s) left")
        else -> t("Essai terminé – activation requise", "Trial ended – activation required")
    }
}

// ---------- Première ouverture : langue -> nom -> logo ----------
@Composable fun Onboarding() {
    val ctx = LocalContext.current
    var step by remember { mutableIntStateOf(0) }
    var name by remember { mutableStateOf(Cfg.shop.value) }
    var restore by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u ->
        if (u != null && Logo.save(ctx, u)) Cfg.logoVer.intValue++
    }
    fun finish() { Cfg.setup.value = true; Cfg.save() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Spacer(Modifier.height(24.dp))
        LogoImg(120.dp)
        Text("SmartBusiness", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Blue)
        when (step) {
            0 -> {
                Text("Choisissez votre langue / Choose your language", fontSize = 17.sp, textAlign = TextAlign.Center)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    for ((code, label) in listOf("fr" to "Français", "en" to "English")) {
                        if (Cfg.lang.value == code) Button(onClick = { Cfg.lang.value = code; Cfg.save() }, Modifier.weight(1f)) { Text(label) }
                        else OutlinedButton(onClick = { Cfg.lang.value = code; Cfg.save() }, Modifier.weight(1f)) { Text(label) }
                    }
                }
                Button(onClick = { step = 1 }, Modifier.fillMaxWidth()) { Text(t("Suivant", "Next")) }
                TextButton(onClick = { restore = true }) { Text(t("♻️ Restaurer mes données (nouveau téléphone)", "♻️ Restore my data (new phone)")) }
            }
            1 -> {
                Text(t("Nom de votre boutique", "Your shop name"), fontSize = 17.sp)
                F(t("Nom de la boutique (obligatoire)", "Shop name (required)"), name, { name = it })
                Button(onClick = {
                    if (name.isBlank()) toast(ctx, t("Le nom de la boutique est obligatoire", "The shop name is required"))
                    else { Cfg.shop.value = name.trim(); Cfg.save(); step = 2 }
                }, Modifier.fillMaxWidth()) { Text(t("Suivant", "Next")) }
                TextButton(onClick = { step = 0 }) { Text(t("Retour", "Back")) }
            }
            else -> {
                Text(t("Logo de votre boutique (facultatif)", "Your shop logo (optional)"), fontSize = 17.sp)
                Text(t("Il remplacera le logo de l'application dans l'interface. Vous pourrez le changer plus tard dans les Paramètres.", "It will replace the app logo in the interface. You can change it later in Settings."), color = Color.Gray, textAlign = TextAlign.Center)
                OutlinedButton(onClick = { pick.launch("image/*") }, Modifier.fillMaxWidth()) { Text(t("🖼 Choisir depuis la galerie", "🖼 Choose from gallery")) }
                Button(onClick = { finish() }, Modifier.fillMaxWidth()) { Text(if (Cfg.logoVer.intValue >= 0 && Logo.has(ctx)) t("Terminer", "Finish") else t("Passer et terminer", "Skip and finish")) }
                TextButton(onClick = { step = 1 }) { Text(t("Retour", "Back")) }
            }
        }
    }
    if (restore) RestoreCloudDialog({ restore = false }) { restore = false; finish() }
}

// ---------- Application ----------
@Composable fun App() {
    val ctx = LocalContext.current
    var tab by remember { mutableIntStateOf(0) }
    var sub by remember { mutableStateOf<String?>(null) }
    BackHandler(tab == 5 && sub != null) { sub = null }
    LaunchedEffect(Unit) {
        while (true) {
            if (Cfg.fg) withContext(Dispatchers.IO) { runCatching { Sync.run(ctx) } }
            delay(15000)
        }
    }
    val items = listOf(
        t("Accueil", "Home") to Icons.Filled.Home, t("Ventes", "Sales") to Icons.Filled.ShoppingCart,
        t("Clients", "Clients") to Icons.Filled.Person, "Stock" to Icons.Filled.List,
        t("Dettes", "Debts") to Icons.Filled.Warning, t("Plus", "More") to Icons.Filled.Menu
    )
    Scaffold(bottomBar = {
        NavigationBar {
            items.forEachIndexed { i, (n, ic) ->
                NavigationBarItem(selected = tab == i, onClick = { tab = i; sub = null }, icon = { Icon(ic, n) }, label = { Text(n, fontSize = 10.sp, maxLines = 1) })
            }
        }
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (tab == 5 && sub != null) TextButton(onClick = { sub = null }) { Text(t("← Retour", "← Back")) }
            when (tab) {
                0 -> Home { tab = it }
                1 -> SalesScreen()
                2 -> ClientsScreen()
                3 -> StockScreen()
                4 -> DebtsScreen()
                else -> when (sub) {
                    null -> More { sub = it }
                    "exp" -> Gate { ExpensesScreen() }
                    "stats" -> Gate { StatsScreen() }
                    "ai" -> AiScreen()
                    "settings" -> SettingsScreen()
                    else -> BackupScreen()
                }
            }
        }
    }
}

/** Fonctions verrouillées après l'essai gratuit : demande un code d'activation. */
@Composable fun Gate(content: @Composable () -> Unit) {
    if (Cfg.active()) content()
    else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("🔒 " + t("Fonction verrouillée", "Locked feature"), fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text(t("Votre essai gratuit ou votre licence a expiré. L'application continue de fonctionner (ventes, factures, clients, dettes...), mais l'ajout de stock, les dépenses et les statistiques demandent un code d'activation.", "Your free trial or license has expired. The app keeps working (sales, invoices, customers, debts...), but adding stock, expenses and statistics require an activation code."))
        ActivationBox()
    }
}

@Composable fun ActivationBox() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var key by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(licText(), fontWeight = FontWeight.Bold)
        F(t("Code d'activation (5 caractères)", "Activation code (5 characters)"), key, { key = it.take(5) })
        Button(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = {
            if (key.trim().length != 5) toast(ctx, t("Le code comporte 5 caractères", "The code has 5 characters"))
            else {
                busy = true
                scope.launch {
                    val r = withContext(Dispatchers.IO) { Cloud.activate(key) }
                    busy = false
                    if (r.optBoolean("ok")) { toast(ctx, t("Activation réussie ✅ (30 jours)", "Activated ✅ (30 days)")); key = "" }
                    else toast(ctx, errMsg(r.optString("error")))
                }
            }
        }) { Text(if (busy) "…" else t("Activer", "Activate")) }
    }
}

// ---------- Accueil ----------
@Composable fun Home(go: (Int) -> Unit) {
    val active = Cfg.active()
    val t0 = dayStart(System.currentTimeMillis())
    val s = Store.sales.filter { it.date >= t0 }
    val e = Store.expenses.filter { it.date >= t0 }.sumOf { it.amount }
    val pr = s.sumOf { it.profit }
    val low = Store.products.filter { Store.stockOf(it) <= it.min }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LogoImg(64.dp)
            Spacer(Modifier.width(12.dp))
            Column {
                Text(Cfg.shop.value, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Text("SmartBusiness", fontSize = 12.sp, color = Color.Gray)
            }
        }
        Card(colors = CardDefaults.cardColors(containerColor = if (active) Color(0xFFE3F2FD) else Color(0xFFFFEBEE)), modifier = Modifier.fillMaxWidth()) {
            Text(licText(), Modifier.padding(12.dp), fontWeight = FontWeight.Bold, color = if (active) Blue else Red)
        }
        Stat(t("Ventes du jour", "Today's sales"), money(s.sumOf { it.total }), Blue)
        if (active) {
            Stat(t("Bénéfice brut", "Gross profit"), money(pr), Green)
            Stat(t("Dépenses du jour", "Today's expenses"), money(e), Red)
            Stat(t("Bénéfice net", "Net profit"), money(pr - e), if (pr - e >= 0) Green else Red)
        }
        Stat(t("Dettes clients à recouvrer", "Customer debts to collect"), money(Store.debts.sumOf { it.rest }), Color(0xFFEF6C00))
        if (low.isNotEmpty()) Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFFFEBEE))) {
            Column(Modifier.padding(12.dp)) {
                Text("⚠ " + t("Alertes de stock", "Stock alerts"), fontWeight = FontWeight.Bold, color = Red)
                low.forEach { Text("• ${it.name} : " + if (Store.stockOf(it) <= 0) t("RUPTURE", "OUT OF STOCK") else t("${Store.stockOf(it)} restant(s)", "${Store.stockOf(it)} left")) }
            }
        }
        Button(onClick = { go(1) }, Modifier.fillMaxWidth()) { Text(t("+ Nouvelle facture", "+ New invoice")) }
    }
}

@Composable fun More(open: (String) -> Unit) {
    val lock = if (Cfg.active()) "" else " 🔒"
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(t("Plus", "More"), fontSize = 22.sp, fontWeight = FontWeight.Bold)
        listOf(
            "exp" to "💸 " + t("Dépenses", "Expenses") + lock, "stats" to "📊 " + t("Statistiques", "Statistics") + lock,
            "ai" to "🤖 " + t("Assistant IA", "AI assistant"), "settings" to "⚙️ " + t("Paramètres", "Settings"),
            "backup" to "💾 " + t("Sauvegarde, export & cloud", "Backup, export & cloud")
        ).forEach { (k, n) ->
            Card(onClick = { open(k) }, modifier = Modifier.fillMaxWidth()) { Text(n, Modifier.padding(18.dp), fontSize = 17.sp) }
        }
    }
}

// ---------- Paramètres ----------
@Composable fun SettingsScreen() {
    val ctx = LocalContext.current
    var name by remember { mutableStateOf(Cfg.shop.value) }
    var ph by remember { mutableStateOf(Cfg.phone.value) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u ->
        if (u != null) { if (Logo.save(ctx, u)) { Cfg.logoVer.intValue++; toast(ctx, t("Logo mis à jour", "Logo updated")) } else toast(ctx, t("Image illisible", "Unreadable image")) }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("⚙️ " + t("Paramètres", "Settings"), fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text(t("Langue", "Language"), fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((code, label) in listOf("fr" to "Français", "en" to "English"))
                FilterChip(selected = Cfg.lang.value == code, onClick = { Cfg.lang.value = code; Cfg.save() }, label = { Text(label) })
        }
        HorizontalDivider()
        Text(t("Ma boutique", "My shop"), fontWeight = FontWeight.Bold)
        F(t("Nom de la boutique", "Shop name"), name, { name = it })
        F(t("Téléphone", "Phone"), ph, { ph = it })
        Button(onClick = {
            if (name.isBlank()) toast(ctx, t("Le nom de la boutique est obligatoire", "The shop name is required"))
            else { Cfg.shop.value = name.trim(); Cfg.phone.value = ph.trim(); Cfg.save(); toast(ctx, t("Enregistré ✅", "Saved ✅")) }
        }, Modifier.fillMaxWidth()) { Text(t("Enregistrer", "Save")) }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            LogoImg(72.dp)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedButton(onClick = { pick.launch("image/*") }) { Text(t("Changer le logo", "Change logo")) }
                if (Logo.has(ctx)) TextButton(onClick = { Logo.remove(ctx); Cfg.logoVer.intValue++ }) { Text(t("Utiliser le logo par défaut", "Use default logo")) }
            }
        }
        HorizontalDivider()
        Text(t("Licence", "License"), fontWeight = FontWeight.Bold)
        ActivationBox()
        Text("ID : ${Cfg.devId.take(8)}…", fontSize = 11.sp, color = Color.Gray)
    }
}

// ---------- Restauration depuis le cloud (nouveau téléphone) ----------
@Composable fun RestoreCloudDialog(close: () -> Unit, done: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var id by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    Dlg(t("Restaurer mes données", "Restore my data"), {
        if (id.isBlank() || pin.length != 4) toast(ctx, t("Saisissez l'identifiant et le code à 4 chiffres", "Enter the shop ID and the 4-digit code"))
        else if (!busy) {
            busy = true
            scope.launch {
                val r = withContext(Dispatchers.IO) {
                    val j = Cloud.joinShop(id, pin)
                    if (j.optBoolean("ok")) { Sync.syncNow(ctx); Reminders.scheduleSync(ctx) }
                    j
                }
                busy = false
                if (r.optBoolean("ok")) { toast(ctx, t("Données restaurées ✅", "Data restored ✅")); done() }
                else toast(ctx, errMsg(r.optString("error")))
            }
        }
    }, close, if (busy) "…" else t("Restaurer", "Restore")) {
        Text(t("Saisissez l'identifiant de boutique et le code à 4 chiffres reçus lors de l'activation de la sauvegarde cloud.", "Enter the shop ID and the 4-digit code you received when you enabled cloud backup."), fontSize = 13.sp)
        F(t("Identifiant boutique (6 caractères)", "Shop ID (6 characters)"), id, { id = it.uppercase().take(6) })
        F(t("Code à 4 chiffres", "4-digit code"), pin, { pin = it.filter { c -> c.isDigit() }.take(4) }, true)
    }
}

// ---------- Sauvegarde / export / restauration / cloud ----------
fun backupFile(ctx: Context): File {
    val dir = File(ctx.cacheDir, "backups").apply { mkdirs() }
    val f = File(dir, "SmartBusiness_" + SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date()) + ".json")
    f.writeText(Store.toJson(false)); return f
}

@Composable fun BackupScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var email by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var creds by remember { mutableStateOf<Pair<String, String>?>(null) }
    var showRestore by remember { mutableStateOf(false) }
    var showPin by remember { mutableStateOf(false) }
    var disconnect by remember { mutableStateOf(false) }
    var devs by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var refresh by remember { mutableIntStateOf(0) }
    val cloud = Cfg.cShop.value.isNotBlank()
    LaunchedEffect(cloud, refresh) {
        if (cloud) {
            val r = withContext(Dispatchers.IO) { Cloud.devices() }
            if (r.optBoolean("ok")) devs = r.getJSONArray("devices").objs()
        }
    }
    val saveL = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { u ->
        if (u != null) runCatching { ctx.contentResolver.openOutputStream(u)!!.use { it.write(Store.toJson(false).toByteArray()) } }
            .onSuccess { toast(ctx, t("Sauvegarde enregistrée ✅", "Backup saved ✅")) }.onFailure { toast(ctx, "Error : ${it.message}") }
    }
    val openL = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) runCatching { ctx.contentResolver.openInputStream(u)!!.use { it.readBytes().toString(Charsets.UTF_8) } }
            .onSuccess { pending = it }.onFailure { toast(ctx, t("Lecture impossible", "Cannot read file")) }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("💾 " + t("Sauvegarde locale & export", "Local backup & export"), fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(t("Les données sont enregistrées automatiquement sur ce téléphone : ${Store.products.size} produit(s), ${Store.sales.size} facture(s), ${Store.debts.size} dette(s), ${Store.expenses.size} dépense(s).", "Data is saved automatically on this phone: ${Store.products.size} product(s), ${Store.sales.size} invoice(s), ${Store.debts.size} debt(s), ${Store.expenses.size} expense(s)."), color = Color.Gray)
        F(t("E-mail destinataire (facultatif)", "Recipient e-mail (optional)"), email, { email = it })
        Button(onClick = { shareFile(ctx, backupFile(ctx), "application/json", "Smart Business - ${Cfg.shop.value}", email, t("Sauvegarde complète du ${dt(System.currentTimeMillis())}", "Full backup of ${dt(System.currentTimeMillis())}")) }, Modifier.fillMaxWidth()) { Text("📧 " + t("Envoyer par e-mail", "Send by e-mail")) }
        OutlinedButton(onClick = { saveL.launch("SmartBusiness_" + SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date()) + ".json") }, Modifier.fillMaxWidth()) { Text("📁 " + t("Exporter sur le stockage du téléphone", "Export to phone storage")) }
        OutlinedButton(onClick = { shareFile(ctx, backupFile(ctx), "application/json", "Smart Business") }, Modifier.fillMaxWidth()) { Text("📤 " + t("Partager (Drive, WhatsApp...)", "Share (Drive, WhatsApp...)")) }
        Button(onClick = { openL.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Green)) { Text("♻️ " + t("Charger / restaurer un fichier", "Load / restore a file")) }
        HorizontalDivider()
        Text("☁️ " + t("Sauvegarde cloud (Supabase)", "Cloud backup (Supabase)"), fontSize = 20.sp, fontWeight = FontWeight.Bold)
        if (!cloud) {
            Text(t("Activez la sauvegarde cloud pour sauvegarder vos données en ligne, les retrouver sur un autre téléphone et partager la boutique sur 3 téléphones maximum (synchronisation automatique dès qu'il y a internet).", "Enable cloud backup to save your data online, recover it on another phone and share the shop across up to 3 phones (automatic sync whenever you're online)."), color = Color.Gray)
            Button(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = {
                busy = true
                scope.launch {
                    val r = withContext(Dispatchers.IO) { Cloud.createShop() }
                    busy = false
                    if (r.optBoolean("ok")) {
                        Reminders.scheduleSync(ctx); creds = r.getString("shop_id") to r.getString("pin")
                        withContext(Dispatchers.IO) { Sync.syncNow(ctx) }
                    } else toast(ctx, errMsg(r.optString("error")))
                }
            }) { Text(if (busy) "…" else "☁️ " + t("Activer la sauvegarde cloud", "Enable cloud backup")) }
            OutlinedButton(onClick = { showRestore = true }, Modifier.fillMaxWidth()) { Text("♻️ " + t("Restaurer mes données (code à 4 chiffres)", "Restore my data (4-digit code)")) }
        } else {
            Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(t("Identifiant boutique : ", "Shop ID: ") + Cfg.cShop.value, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(t("Code : ", "Code: ") + if (showPin) Cfg.cPin.value else "••••", fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                    TextButton(onClick = { showPin = !showPin }) { Text(if (showPin) t("Masquer", "Hide") else t("Afficher", "Show")) }
                }
                Text(t("Dernière synchronisation : ", "Last sync: ") + if (Cfg.lastSync.longValue > 0) dt(Cfg.lastSync.longValue) else "—", fontSize = 12.sp, color = Color.Gray)
            } }
            Button(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = {
                busy = true
                scope.launch {
                    val e = withContext(Dispatchers.IO) { Sync.syncNow(ctx) }
                    busy = false; refresh++
                    toast(ctx, if (e == null) t("Synchronisation terminée ✅", "Sync complete ✅") else errMsg(e))
                }
            }) { Text(if (busy) "…" else "🔄 " + t("Synchroniser maintenant", "Sync now")) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(t("Synchronisation automatique (temps réel + chaque jour à 23h GMT)", "Automatic sync (real-time + every day at 23:00 GMT)"), Modifier.weight(1f), fontSize = 13.sp)
                Switch(checked = Cfg.auto.value, onCheckedChange = {
                    Cfg.auto.value = it; Cfg.save()
                    if (it) { Reminders.scheduleSync(ctx); Sync.kickNow(ctx) } else Reminders.cancelSync(ctx)
                })
            }
            Text(t("Téléphones liés (3 maximum)", "Linked phones (3 max)"), fontWeight = FontWeight.Bold)
            devs.forEach { d ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(d.optString("label", "?") + if (d.optBoolean("me")) t("  (ce téléphone)", "  (this phone)") else "", Modifier.weight(1f), fontSize = 13.sp)
                    if (!d.optBoolean("me")) TextButton(onClick = {
                        scope.launch { withContext(Dispatchers.IO) { Cloud.removeDevice(d.getString("device_id")) }; refresh++ }
                    }) { Text(t("Retirer", "Remove"), color = Red) }
                }
            }
            TextButton(onClick = { disconnect = true }) { Text(t("Déconnecter ce téléphone du cloud", "Disconnect this phone from the cloud"), color = Red) }
        }
    }
    creds?.let { (id, pin) ->
        AlertDialog(onDismissRequest = {}, title = { Text(t("⚠️ Gardez ces codes précieusement", "⚠️ Keep these codes safe")) },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(t("Identifiant boutique :", "Shop ID:")); Text(id, fontSize = 28.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, color = Blue)
                Text(t("Code à 4 chiffres :", "4-digit code:")); Text(pin, fontSize = 36.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, color = Red)
                Text(t("Ils sont indispensables pour restaurer vos données sur un autre téléphone ou lier un deuxième/troisième téléphone. Notez-les et ne les partagez qu'avec vos employés de confiance.", "You need them to restore your data on another phone or to link a second/third phone. Write them down and share them only with trusted staff."), fontSize = 13.sp)
            } },
            confirmButton = { Button(onClick = { creds = null }) { Text(t("J'ai noté mes codes", "I have noted my codes")) } })
    }
    if (showRestore) RestoreCloudDialog({ showRestore = false }) { showRestore = false }
    if (disconnect) Confirm(t("Déconnecter ce téléphone ? Vos données restent sur le téléphone mais ne seront plus synchronisées.", "Disconnect this phone? Your data stays on the phone but will no longer sync."), {
        scope.launch {
            withContext(Dispatchers.IO) { Cloud.removeDevice(Cfg.devId) }
            Cfg.cShop.value = ""; Cfg.cPin.value = ""; Cfg.lastSeq = 0; Cfg.save(); Reminders.cancelSync(ctx); disconnect = false
        }
    }, { disconnect = false })
    pending?.let { txt ->
        Confirm(t("Restaurer cette sauvegarde ? Toutes les données actuelles seront remplacées.", "Restore this backup? All current data will be replaced."), {
            runCatching { Store.load(txt, true) }.onSuccess { toast(ctx, t("Données restaurées ✅", "Data restored ✅")) }.onFailure { toast(ctx, t("Fichier de sauvegarde invalide", "Invalid backup file")) }
            pending = null
        }, { pending = null })
    }
}
