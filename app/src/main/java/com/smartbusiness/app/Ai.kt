package com.smartbusiness.app

import java.util.Calendar

/** Assistant d'analyse local (hors-ligne) : ventes, stocks, dettes, dépenses. */
object Ai {
    private val jours = arrayOf("dimanche", "lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi")
    private val days = arrayOf("Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday")

    private class Ln(val date: Long, val i: Item)

    fun advise(): List<String> {
        val r = mutableListOf<String>()
        val sales = Store.sales; val products = Store.products
        val d0 = dayStart(System.currentTimeMillis())
        if (sales.isEmpty()) return listOf(t("👋 Bienvenue ! Ajoutez vos produits dans « Stock », puis enregistrez chaque vente. Je vous donnerai alors des conseils personnalisés.", "👋 Welcome! Add your products in \"Stock\", then record each sale. I'll then give you personalised advice."))
        val lines = sales.flatMap { s -> s.items.map { Ln(s.date, it) } }

        val a = sales.filter { it.date >= d0 - 6 * DAY }.sumOf { it.total }
        val b = sales.filter { it.date >= d0 - 13 * DAY && it.date < d0 - 6 * DAY }.sumOf { it.total }
        if (b > 0) {
            val p = ((a - b) / b * 100).toInt()
            r += if (p >= 0) t("📈 Ventes des 7 derniers jours : ${money(a)}, +$p% vs la semaine précédente. Gardez vos meilleurs produits en stock.", "📈 Sales over the last 7 days: ${money(a)}, +$p% vs the previous week. Keep your best sellers in stock.")
            else t("📉 Ventes des 7 derniers jours : ${money(a)}, ${-p}% de moins que la semaine précédente. Essayez une promotion ou relancez vos clients fidèles.", "📉 Sales over the last 7 days: ${money(a)}, ${-p}% lower than the previous week. Try a promotion or follow up with loyal customers.")
        } else if (a > 0) r += t("📊 Ventes des 7 derniers jours : ${money(a)}.", "📊 Sales over the last 7 days: ${money(a)}.")

        val m = sales.filter { it.date >= d0 - 29 * DAY }
        val sales30 = m.sumOf { it.total }; val profit30 = m.sumOf { it.profit }
        if (sales30 > 0) r += t("💰 Sur 30 jours : ${money(sales30)} de ventes, ${money(profit30)} de bénéfice brut (marge ${(profit30 / sales30 * 100).toInt()}%).", "💰 Last 30 days: ${money(sales30)} in sales, ${money(profit30)} gross profit (${(profit30 / sales30 * 100).toInt()}% margin).")
        lines.filter { it.date >= d0 - 29 * DAY }.groupBy { it.i.name }.mapValues { e -> e.value.sumOf { it.i.profit } }.maxByOrNull { it.value }?.let {
            r += t("⭐ Produit le plus rentable (30 j) : « ${it.key} » (${money(it.value)}). Ne le laissez jamais en rupture.", "⭐ Most profitable product (30 d): \"${it.key}\" (${money(it.value)}). Never let it run out.")
        }
        val thin = products.filter { it.sell > 0 && (it.sell - Store.unitCost(it)) / it.sell < 0.10 }
        if (thin.isNotEmpty()) r += t("⚠️ Marge < 10% sur : ${thin.joinToString { it.name }}. Augmentez le prix ou négociez l'achat.", "⚠️ Margin < 10% on: ${thin.joinToString { it.name }}. Raise the price or negotiate the purchase cost.")
        val out = products.filter { Store.stockOf(it) <= 0 }
        if (out.isNotEmpty()) r += t("🚫 En rupture : ${out.joinToString { it.name }}. Chaque jour sans stock est une vente perdue.", "🚫 Out of stock: ${out.joinToString { it.name }}. Every day without stock is a lost sale.")
        val soon = products.filter { p ->
            val q = lines.filter { it.i.pid == p.id && it.date >= d0 - 13 * DAY }.sumOf { it.i.qty }
            val st = Store.stockOf(p)
            st > 0 && q > 0 && st / (q / 14.0) < 7
        }
        if (soon.isNotEmpty()) r += t("⏳ Épuisés dans moins de 7 jours au rythme actuel : ${soon.joinToString { it.name }}. Réapprovisionnez.", "⏳ Will run out within 7 days at the current pace: ${soon.joinToString { it.name }}. Restock.")
        val dormant = products.filter { p -> Store.stockOf(p) > 0 && lines.none { it.i.pid == p.id && it.date >= d0 - 29 * DAY } }
        if (dormant.isNotEmpty()) r += t("🧊 Aucun mouvement depuis 30 jours : ${dormant.joinToString { it.name }}. Ce stock immobilise votre argent : promotion ou lot.", "🧊 No movement for 30 days: ${dormant.joinToString { it.name }}. This stock ties up your cash: try a promotion or bundle.")

        val owed = Store.debts.sumOf { it.rest }
        if (owed > 0.001) {
            val old = Store.debts.filter { it.rest > 0.001 }.minByOrNull { it.date }
            val ago = old?.let { (System.currentTimeMillis() - it.date) / DAY } ?: 0
            r += t("🤝 Les clients vous doivent ${money(owed)}." + (old?.let { " Plus ancienne : ${it.customer} (${money(it.rest)}, $ago j). Envoyez un rappel depuis Dettes." } ?: ""), "🤝 Customers owe you ${money(owed)}." + (old?.let { " Oldest: ${it.customer} (${money(it.rest)}, $ago d). Send a reminder from Debts." } ?: "")) +
                (if (sales30 > 0 && owed / sales30 > 0.25) t(" Plus de 25% de vos ventes du mois : limitez le crédit.", " Over 25% of this month's sales: limit credit.") else "")
        }
        val exp30 = Store.expenses.filter { it.date >= d0 - 29 * DAY }.sumOf { it.amount }
        if (sales30 > 0 && exp30 > 0) {
            r += if (exp30 / sales30 > 0.30) t("🧾 Dépenses (${money(exp30)}) = ${(exp30 / sales30 * 100).toInt()}% des ventes : cherchez où réduire.", "🧾 Expenses (${money(exp30)}) = ${(exp30 / sales30 * 100).toInt()}% of sales: look for savings.")
            else t("🧾 Dépenses sur 30 jours : ${money(exp30)}. Bénéfice net estimé : ${money(profit30 - exp30)}.", "🧾 Expenses over 30 days: ${money(exp30)}. Estimated net profit: ${money(profit30 - exp30)}.")
        }
        m.groupBy { Calendar.getInstance().apply { timeInMillis = it.date }.get(Calendar.DAY_OF_WEEK) }
            .mapValues { e -> e.value.sumOf { it.total } }.maxByOrNull { it.value }?.let {
                r += t("📅 Votre meilleur jour : ${jours[it.key - 1]}. Prévoyez plus de stock ce jour-là.", "📅 Your best day: ${days[it.key - 1]}. Prepare more stock for that day.")
            }
        return r
    }
}
