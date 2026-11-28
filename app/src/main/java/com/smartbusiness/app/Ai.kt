package com.smartbusiness.app

import java.util.Calendar

/** Assistant d'analyse local (fonctionne hors-ligne) : lit les ventes, stocks, dettes et dépenses. */
object Ai {
    private val jours = arrayOf("dimanche", "lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi")

    fun advise(): List<String> {
        val r = mutableListOf<String>()
        val sales = Store.sales.toList(); val products = Store.products.toList()
        val d0 = dayStart(System.currentTimeMillis())
        if (sales.isEmpty()) return listOf("👋 Bienvenue ! Ajoutez vos produits dans « Stock », puis enregistrez chaque vente. Je vous donnerai alors des conseils personnalisés sur vos bénéfices, vos stocks et vos dettes.")

        val a = sales.filter { it.date >= d0 - 6 * DAY }.sumOf { it.total }
        val b = sales.filter { it.date >= d0 - 13 * DAY && it.date < d0 - 6 * DAY }.sumOf { it.total }
        if (b > 0) {
            val p = ((a - b) / b * 100).toInt()
            r += if (p >= 0) "📈 Vos ventes des 7 derniers jours (${money(a)}) ont augmenté de $p% par rapport à la semaine précédente. Continuez et gardez vos meilleurs produits en stock."
            else "📉 Vos ventes des 7 derniers jours (${money(a)}) ont baissé de ${-p}%. Essayez une promotion, relancez vos clients fidèles ou mettez vos produits phares en vitrine."
        } else if (a > 0) r += "📊 Vos ventes des 7 derniers jours : ${money(a)}."

        val m = sales.filter { it.date >= d0 - 29 * DAY }
        val sales30 = m.sumOf { it.total }; val profit30 = m.sumOf { it.profit }
        if (sales30 > 0) r += "💰 Sur 30 jours : ${money(sales30)} de ventes pour ${money(profit30)} de bénéfice brut (marge ${(profit30 / sales30 * 100).toInt()}%)."
        m.groupBy { it.product }.mapValues { e -> e.value.sumOf { it.profit } }.maxByOrNull { it.value }?.let {
            r += "⭐ Produit le plus rentable (30 j) : « ${it.key} » avec ${money(it.value)} de bénéfice. Ne le laissez jamais tomber en rupture."
        }
        val thin = products.filter { it.sell > 0 && (it.sell - it.buy) / it.sell < 0.10 }
        if (thin.isNotEmpty()) r += "⚠️ Marge inférieure à 10% sur : ${thin.joinToString { it.name }}. Augmentez le prix de vente ou négociez le prix d'achat."

        val out = products.filter { it.stock <= 0 }
        if (out.isNotEmpty()) r += "🚫 En rupture : ${out.joinToString { it.name }}. Chaque jour sans stock est une vente perdue."
        val soon = products.filter { p ->
            val q = sales.filter { it.productId == p.id && it.date >= d0 - 13 * DAY }.sumOf { it.qty }
            p.stock > 0 && q > 0 && p.stock / (q / 14.0) < 7
        }
        if (soon.isNotEmpty()) r += "⏳ Selon votre rythme de vente, ces produits seront épuisés dans moins de 7 jours : ${soon.joinToString { it.name }}. Réapprovisionnez-vous."
        val dormant = products.filter { p -> p.stock > 0 && sales.none { it.productId == p.id && it.date >= d0 - 29 * DAY } }
        if (dormant.isNotEmpty()) r += "🧊 Aucun mouvement depuis 30 jours : ${dormant.joinToString { it.name }}. Ce stock immobilise votre argent : faites une promotion ou un lot."

        val owed = Store.debts.sumOf { it.rest }
        if (owed > 0.001) {
            val old = Store.debts.filter { it.rest > 0.001 }.minByOrNull { it.date }
            r += "🤝 Les clients vous doivent ${money(owed)}." + (old?.let { " La plus ancienne dette : ${it.customer} (${money(it.rest)}, depuis ${(System.currentTimeMillis() - it.date) / DAY} jours). Envoyez un rappel depuis l'onglet Dettes." } ?: "") +
                (if (sales30 > 0 && owed / sales30 > 0.25) " C'est plus de 25% de vos ventes du mois : limitez le crédit." else "")
        }
        val exp30 = Store.expenses.filter { it.date >= d0 - 29 * DAY }.sumOf { it.amount }
        if (sales30 > 0 && exp30 > 0) {
            r += if (exp30 / sales30 > 0.30) "🧾 Vos dépenses (${money(exp30)}) représentent ${(exp30 / sales30 * 100).toInt()}% de vos ventes : cherchez où réduire."
            else "🧾 Dépenses sur 30 jours : ${money(exp30)}. Bénéfice net estimé : ${money(profit30 - exp30)}."
        }
        m.groupBy { Calendar.getInstance().apply { timeInMillis = it.date }.get(Calendar.DAY_OF_WEEK) }
            .mapValues { e -> e.value.sumOf { it.total } }.maxByOrNull { it.value }?.let {
                r += "📅 Votre meilleur jour est le ${jours[it.key - 1]}. Prévoyez plus de stock et de personnel ce jour-là."
            }
        return r
    }
}
