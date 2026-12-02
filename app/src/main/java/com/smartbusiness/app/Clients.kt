package com.smartbusiness.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class Contact(val name: String, val phone: String)

/** Lecture des contacts du téléphone ayant un compte WhatsApp. */
object Contacts {
    fun has(c: Context) = c.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    /** Retourne (contacts triés A-Z, true si filtrés WhatsApp / false = tous les contacts). */
    fun load(c: Context): Pair<List<Contact>, Boolean> {
        val cr = c.contentResolver
        val wa = HashSet<Long>()
        runCatching {
            cr.query(ContactsContract.RawContacts.CONTENT_URI, arrayOf(ContactsContract.RawContacts.CONTACT_ID),
                "${ContactsContract.RawContacts.ACCOUNT_TYPE} IN (?,?) AND ${ContactsContract.RawContacts.DELETED}=0",
                arrayOf("com.whatsapp", "com.whatsapp.w4b"), null)?.use { cu -> while (cu.moveToNext()) wa.add(cu.getLong(0)) }
        }
        val all = ArrayList<Triple<Long, String, String>>()
        runCatching {
            cr.query(Phone.CONTENT_URI, arrayOf(Phone.CONTACT_ID, Phone.DISPLAY_NAME, Phone.NUMBER), null, null, null)?.use { cu ->
                while (cu.moveToNext()) {
                    val num = cu.getString(2) ?: continue
                    all.add(Triple(cu.getLong(0), cu.getString(1) ?: num, num.filter { it.isDigit() || it == '+' }))
                }
            }
        }
        val onlyWa = wa.isNotEmpty() && all.any { it.first in wa }
        val src = if (onlyWa) all.filter { it.first in wa } else all
        val seen = HashSet<String>()
        val list = src.filter { it.third.length >= 6 && seen.add(pkey(it.third)) }.map { Contact(it.second, it.third) }.sortedBy { it.name.lowercase() }
        return list to onlyWa
    }
}

/** Liste A-Z des contacts WhatsApp, avec le bouton « Saisir le numéro » en haut. */
@Composable fun ContactPickerDialog(onPick: (String, String) -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var granted by remember { mutableStateOf(Contacts.has(ctx)) }
    var manual by remember { mutableStateOf(false) }
    var num by remember { mutableStateOf("") }
    var q by remember { mutableStateOf("") }
    var data by remember { mutableStateOf<Pair<List<Contact>, Boolean>?>(null) }
    val req = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(granted) { if (granted) data = withContext(Dispatchers.IO) { Contacts.load(ctx) } }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(t("Numéro du client", "Customer number")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (manual) {
                    F(t("Numéro avec indicatif (ex: +22890000000)", "Number with country code (e.g. +22890000000)"), num, { num = it.filter { c -> c.isDigit() || c == '+' } }, kb = KeyboardType.Phone)
                } else {
                    Button(onClick = { manual = true }, Modifier.fillMaxWidth()) { Text("✏️ " + t("Saisir le numéro", "Enter the number")) }
                    if (!granted) {
                        Text(t("Autorisez l'accès à vos contacts pour afficher ceux qui sont sur WhatsApp.", "Allow access to your contacts to show those on WhatsApp."), fontSize = 13.sp)
                        OutlinedButton(onClick = { req.launch(Manifest.permission.READ_CONTACTS) }, Modifier.fillMaxWidth()) { Text(t("Autoriser l'accès aux contacts", "Allow contacts access")) }
                    } else {
                        val d = data
                        if (d == null) Text("…")
                        else {
                            Text(if (d.second) t("Contacts WhatsApp (A → Z)", "WhatsApp contacts (A → Z)") else t("Aucun contact WhatsApp détecté : tous les contacts (A → Z)", "No WhatsApp contact detected: all contacts (A → Z)"), fontSize = 12.sp, color = Color.Gray)
                            F(t("Rechercher", "Search"), q, { q = it })
                            val rows = ArrayList<Pair<String?, Contact?>>()
                            var last = ""
                            d.first.filter { q.isBlank() || it.name.contains(q, true) || it.phone.contains(q) }.forEach { c ->
                                val l = c.name.firstOrNull()?.uppercaseChar()?.let { ch -> if (ch.isLetter()) ch.toString() else "#" } ?: "#"
                                if (l != last) { rows.add(l to null); last = l }
                                rows.add(null to c)
                            }
                            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                                items(rows) { r ->
                                    if (r.first != null) Text(r.first!!, Modifier.fillMaxWidth().padding(top = 8.dp), fontWeight = FontWeight.Bold, color = Blue)
                                    else r.second?.let { c ->
                                        Column(Modifier.fillMaxWidth().clickable { onPick(c.name, c.phone) }.padding(vertical = 8.dp)) {
                                            Text(c.name, fontWeight = FontWeight.Medium); Text(c.phone, fontSize = 12.sp, color = Color.Gray)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { if (manual) Button(onClick = { onPick("", num) }) { Text(t("Valider", "OK")) } },
        dismissButton = { TextButton(onClick = { if (manual) manual = false else onClose() }) { Text(if (manual) t("Retour", "Back") else t("Fermer", "Close")) } }
    )
}

@Composable fun LockDialog(close: () -> Unit) {
    AlertDialog(onDismissRequest = close, title = { Text("🔒 " + t("Fonction verrouillée", "Locked feature")) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(t("Votre essai gratuit ou votre licence a expiré : l'ajout de stock, les dépenses et les statistiques demandent un code d'activation. Le reste de l'application continue de fonctionner.", "Your free trial or license has expired: adding stock, expenses and statistics require an activation code. The rest of the app keeps working."))
            ActivationBox()
        } },
        confirmButton = { TextButton(onClick = close) { Text(t("Fermer", "Close")) } })
}

/** Après création d'une facture : envoi immédiat du PDF (WhatsApp si le numéro est connu). */
@Composable fun InvoiceCreatedDialog(s: Sale, close: () -> Unit) {
    val ctx = LocalContext.current
    AlertDialog(onDismissRequest = close,
        title = { Text(t("Facture créée ✅", "Invoice created ✅")) },
        text = { Text("N° ${s.number}\n${s.customer}\n${money(s.total)}") },
        confirmButton = { Button(onClick = { sendSale(ctx, s, true, s.phone.isNotBlank()); close() }) { Text(if (s.phone.isNotBlank()) t("Envoyer (WhatsApp)", "Send (WhatsApp)") else t("Envoyer le PDF", "Send PDF")) } },
        dismissButton = { TextButton(onClick = close) { Text(t("Fermer", "Close")) } })
}

// ---------- Écran Clients ----------
@Composable fun ClientsScreen() {
    var q by remember { mutableStateOf("") }
    var add by remember { mutableStateOf(false) }
    var sel by remember { mutableStateOf<Customer?>(null) }
    val list = Store.customers.filter { q.isBlank() || it.name.contains(q, true) || it.phone.contains(q) }
    Column(Modifier.fillMaxSize()) {
        Header(t("Clients", "Customers"), t("+ Client", "+ Customer")) { add = true }
        Box(Modifier.padding(horizontal = 16.dp)) { F(t("Rechercher un client", "Search a customer"), q, { q = it }) }
        Text(t("${Store.customers.size} client(s) — enregistrés automatiquement à chaque facture", "${Store.customers.size} customer(s) — saved automatically with each invoice"), Modifier.padding(16.dp, 8.dp), fontSize = 12.sp, color = Color.Gray)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(list, key = { it.id }) { c ->
                val bought = Store.salesOf(c).sumOf { it.total }; val owed = Store.debtsOf(c).sumOf { it.rest }
                Card(onClick = { sel = c }, modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(c.name, fontWeight = FontWeight.Bold)
                            if (c.phone.isNotBlank()) Text(c.phone, fontSize = 12.sp, color = Color.Gray)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(money(bought), fontSize = 13.sp, color = Blue, fontWeight = FontWeight.Bold)
                            if (owed > 0.001) Text(t("Doit ", "Owes ") + money(owed), fontSize = 12.sp, color = Red)
                        }
                    }
                }
            }
        }
    }
    if (add) CustomerEditDialog(null) { add = false }
    sel?.let { c -> ClientDialog(c) { sel = null } }
}

@Composable fun ClientDialog(c0: Customer, close: () -> Unit) {
    val ctx = LocalContext.current
    val c = Store.customers.firstOrNull { it.id == c0.id }
    if (c == null) { LaunchedEffect(Unit) { close() }; return }
    var inv by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf(false) }
    var created by remember { mutableStateOf<Sale?>(null) }
    val sales = Store.salesOf(c)
    val owed = Store.debtsOf(c).sumOf { it.rest }
    AlertDialog(onDismissRequest = close, title = { Text(c.name) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (c.phone.isNotBlank()) Text("📞 ${c.phone}")
            Text(t("${sales.size} facture(s) — ${money(sales.sumOf { it.total })}", "${sales.size} invoice(s) — ${money(sales.sumOf { it.total })}"))
            if (owed > 0.001) Text(t("Dette en cours : ", "Outstanding debt: ") + money(owed), color = Red, fontWeight = FontWeight.Bold)
            if (sales.isNotEmpty()) {
                HorizontalDivider()
                Text(t("Dernières factures", "Latest invoices"), fontWeight = FontWeight.Bold)
                sales.take(5).forEach { s ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Text(s.number, fontSize = 13.sp); Text(money(s.total) + " · " + dt(s.date), fontSize = 11.sp, color = Color.Gray) }
                        TextButton(onClick = { sendSale(ctx, s, true, s.phone.isNotBlank()) }) { Text(t("Envoyer", "Send")) }
                    }
                }
            }
        } },
        confirmButton = { Button(onClick = { if (Store.products.isEmpty()) toast(ctx, t("Ajoutez d'abord des produits dans Stock", "Add products in Stock first")) else inv = true }) { Text("🧾 " + t("Nouvelle facture", "New invoice")) } },
        dismissButton = { Row { TextButton(onClick = { edit = true }) { Text(t("Modifier", "Edit")) }; TextButton(onClick = close) { Text(t("Fermer", "Close")) } } })
    if (inv) SaleDialog({ inv = false }, { created = it }, c.name, c.phone)
    created?.let { s -> InvoiceCreatedDialog(s) { created = null } }
    if (edit) CustomerEditDialog(c) { edit = false }
}

@Composable fun CustomerEditDialog(c: Customer?, close: () -> Unit) {
    val ctx = LocalContext.current
    var name by remember { mutableStateOf(c?.name ?: "") }
    var phone by remember { mutableStateOf(c?.phone ?: "") }
    var picker by remember { mutableStateOf(false) }
    var del by remember { mutableStateOf(false) }
    Dlg(if (c == null) t("Nouveau client", "New customer") else t("Modifier le client", "Edit customer"), {
        if (name.isBlank()) toast(ctx, t("Le nom est obligatoire", "Name is required"))
        else {
            val nc = Customer(c?.id ?: Store.id(), name.trim(), phone.trim())
            if (c == null) Store.saveCustomer(nc) else Store.updateCustomer(c, nc)
            close()
        }
    }, close) {
        F(t("Nom du client", "Customer name"), name, { name = it })
        F(t("Téléphone (avec indicatif, ex: +22890000000)", "Phone (with country code, e.g. +22890000000)"), phone, { phone = it.filter { ch -> ch.isDigit() || ch == '+' } }, kb = KeyboardType.Phone)
        OutlinedButton(onClick = { picker = true }, Modifier.fillMaxWidth()) { Text("📞 " + t("Choisir dans les contacts", "Pick from contacts")) }
        if (c != null) TextButton(onClick = { del = true }) { Text(t("Supprimer ce client", "Delete this customer"), color = Red) }
    }
    if (picker) ContactPickerDialog({ n, p -> if (n.isNotBlank() && name.isBlank()) name = n; phone = p; picker = false }, { picker = false })
    if (del && c != null) Confirm(t("Supprimer ce client ? (ses factures restent)", "Delete this customer? (invoices are kept)"), { Store.deleteCustomer(c); del = false; close() }, { del = false })
}
