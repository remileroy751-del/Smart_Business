package com.smartbusiness.app

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

fun errMsg(e: String): String = when (e) {
    "net" -> t("Pas de connexion internet", "No internet connection")
    "bad_pin" -> t("Code à 4 chiffres incorrect", "Wrong 4-digit code")
    "bad_shop" -> t("Identifiant de boutique introuvable", "Shop ID not found")
    "locked" -> t("Trop d'essais. Réessayez plus tard.", "Too many attempts. Try again later.")
    "devices_full" -> t("3 téléphones sont déjà liés à cette boutique. Retirez-en un depuis l'un d'eux (Plus > Sauvegarde).", "3 phones are already linked to this shop. Remove one from another phone (More > Backup).")
    "invalid" -> t("Code d'activation invalide", "Invalid activation code")
    "used" -> t("Ce code a déjà été utilisé", "This code has already been used")
    "already_linked" -> t("Ce téléphone est déjà lié à une boutique", "This phone is already linked to a shop")
    "not_linked" -> t("Ce téléphone n'est plus lié à la boutique", "This phone is no longer linked to the shop")
    else -> e
}

/** Accès à Supabase via des fonctions RPC (aucune table n'est lisible directement). */
object Cloud {
    private const val BASE = "https://whccyyrapcynudaobomh.supabase.co"
    private const val KEY = "sb_publishable_wr9W5Hc88PIivExikcS9mg_nwFab924"

    fun rpc(fn: String, body: JSONObject): JSONObject {
        val c = URL("$BASE/rest/v1/rpc/$fn").openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"; c.connectTimeout = 15000; c.readTimeout = 30000; c.doOutput = true
            c.setRequestProperty("apikey", KEY); c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = c.responseCode
            val st = if (code in 200..299) c.inputStream else c.errorStream
            val txt = st?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) throw java.io.IOException("HTTP $code $txt")
            return JSONObject(txt)
        } finally { c.disconnect() }
    }

    private fun safe(b: () -> JSONObject): JSONObject = try { b() } catch (e: Exception) { JSONObject().put("ok", false).put("error", "net") }

    fun applyStatus(st: JSONObject) {
        Cfg.trialEnd.longValue = st.getLong("trial_end")
        Cfg.licEnd.longValue = if (st.isNull("license_until")) 0L else st.getLong("license_until")
        val sn = st.getLong("server_now")
        Cfg.skew = sn - System.currentTimeMillis(); Cfg.maxSeen = maxOf(Cfg.maxSeen, sn); Cfg.statusAt = System.currentTimeMillis()
        Cfg.save()
    }

    fun status(): JSONObject = safe {
        val r = rpc("sb_register_device", JSONObject().put("p_device", Cfg.devId))
        if (r.optBoolean("ok")) applyStatus(r); r
    }

    fun createShop(): JSONObject = safe {
        val r = rpc("sb_create_shop", JSONObject().put("p_device", Cfg.devId).put("p_name", Cfg.shop.value).put("p_label", Cfg.who()))
        if (r.optBoolean("ok")) {
            Cfg.cShop.value = r.getString("shop_id"); Cfg.cPin.value = r.getString("pin"); Cfg.lastSeq = 0
            Store.markAll(); applyStatus(r.getJSONObject("status")); Cfg.save()
        }
        r
    }

    fun joinShop(shop: String, pin: String): JSONObject = safe {
        val r = rpc("sb_join_shop", JSONObject().put("p_device", Cfg.devId).put("p_shop", shop.trim().uppercase()).put("p_pin", pin.trim()).put("p_label", Cfg.who()))
        if (r.optBoolean("ok")) {
            Cfg.cShop.value = shop.trim().uppercase(); Cfg.cPin.value = pin.trim(); Cfg.lastSeq = 0
            r.optString("name").takeIf { it.isNotBlank() }?.let { Cfg.shop.value = it }
            Store.markAll(); applyStatus(r.getJSONObject("status")); Cfg.save()
        }
        r
    }

    fun activate(key: String): JSONObject = safe {
        val r = rpc("sb_activate_key", JSONObject().put("p_device", Cfg.devId).put("p_key", key.trim()))
        if (r.has("status")) applyStatus(r.getJSONObject("status")); r
    }

    fun devices(): JSONObject = safe {
        rpc("sb_shop_devices", JSONObject().put("p_device", Cfg.devId).put("p_shop", Cfg.cShop.value).put("p_pin", Cfg.cPin.value))
    }

    fun removeDevice(target: String): JSONObject = safe {
        rpc("sb_remove_device", JSONObject().put("p_shop", Cfg.cShop.value).put("p_pin", Cfg.cPin.value).put("p_target", target))
    }
}

/** Synchronisation automatique : envoie les changements locaux, récupère ceux des autres téléphones. */
object Sync {
    private val busy = AtomicBoolean(false)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    /** À appeler après chaque modification : synchronise 1,5 s plus tard (si connecté à internet). */
    fun kick(ctx: Context) {
        if (Cfg.cShop.value.isBlank() || !Cfg.auto.value) return
        job?.cancel()
        job = scope.launch { delay(1500); run(ctx) }
    }

    fun kickNow(ctx: Context) { scope.launch { run(ctx) } }

    /** Retourne null si OK, sinon un code d'erreur. */
    fun run(ctx: Context): String? {
        if (Cfg.cShop.value.isBlank() || !Cfg.auto.value) {
            if (System.currentTimeMillis() - Cfg.statusAt > 600_000) Cloud.status()
            return null
        }
        return syncNow(ctx)
    }

    fun syncNow(ctx: Context): String? {
        if (Cfg.cShop.value.isBlank()) return null
        if (!busy.compareAndSet(false, true)) return null
        try {
            var more = true; var guard = 0
            while (more && guard++ < 30) {
                val pend = Store.pending()
                val body = JSONObject().put("p_device", Cfg.devId).put("p_shop", Cfg.cShop.value).put("p_pin", Cfg.cPin.value)
                    .put("p_since", Cfg.lastSeq).put("p_records", JSONArray(pend)).put("p_label", Cfg.who())
                val r = Cloud.rpc("sb_sync", body)
                if (!r.optBoolean("ok")) return r.optString("error", "error")
                Store.ack(pend)
                val (n, tot) = Store.applyRemote(r.getJSONArray("records"))
                Cfg.lastSeq = r.getLong("last_seq"); Cfg.lastSync.longValue = System.currentTimeMillis()
                Cloud.applyStatus(r.getJSONObject("status"))
                more = r.optBoolean("more")
                if (n > 0) Notifier.show(ctx, 3, t("Nouvelle vente", "New sale"),
                    t("$n vente(s) enregistrée(s) sur un autre téléphone : ${money(tot)}", "$n sale(s) recorded on another phone: ${money(tot)}"))
            }
            return null
        } catch (e: Exception) {
            return "net"
        } finally { busy.set(false) }
    }
}
