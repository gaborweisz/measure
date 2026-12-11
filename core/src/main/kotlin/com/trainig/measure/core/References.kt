package com.trainig.measure.core

import kotlinx.serialization.Serializable

@Serializable
enum class Currency { EUR, USD, HUF }

/**
 * A reference coin. [id] is stable (stored in settings and results); [label] is the
 * currency-native denomination shown to the user.
 */
data class Coin(
    val id: String,
    val currency: Currency,
    val label: String,
    val diameterMm: Double,
    val bimetallic: Boolean = false,
)

object References {
    /** ISO/IEC 7810 ID-1 card. */
    const val CARD_WIDTH_MM = 85.60
    const val CARD_HEIGHT_MM = 53.98
    const val CARD_CORNER_RADIUS_MM = 3.18
    const val CARD_THICKNESS_MM = 0.76
    const val CARD_ASPECT = CARD_WIDTH_MM / CARD_HEIGHT_MM

    /** Relative manufacturing tolerance assumed for the card (1σ). */
    const val CARD_REL_SIGMA = 0.0007

    /** Relative uncertainty of a coin diameter including wear (1σ, ≈0.05 mm on 23 mm). */
    const val COIN_REL_SIGMA = 0.002

    /** Diameters checked 30 Nov 2026 against ECB, US Mint and MNB specifications. */
    val coins: List<Coin> = listOf(
        Coin("eur_1c", Currency.EUR, "1 cent", 16.25),
        Coin("eur_2c", Currency.EUR, "2 cent", 18.75),
        Coin("eur_5c", Currency.EUR, "5 cent", 21.25),
        Coin("eur_10c", Currency.EUR, "10 cent", 19.75),
        Coin("eur_20c", Currency.EUR, "20 cent", 22.25),
        Coin("eur_50c", Currency.EUR, "50 cent", 24.25),
        Coin("eur_1", Currency.EUR, "€1", 23.25, bimetallic = true),
        Coin("eur_2", Currency.EUR, "€2", 25.75, bimetallic = true),
        Coin("usd_1c", Currency.USD, "1 cent (penny)", 19.05),
        Coin("usd_5c", Currency.USD, "5 cent (nickel)", 21.21),
        Coin("usd_10c", Currency.USD, "10 cent (dime)", 17.91),
        Coin("usd_25c", Currency.USD, "25 cent (quarter)", 24.26),
        Coin("usd_50c", Currency.USD, "50 cent (half dollar)", 30.61),
        Coin("usd_1", Currency.USD, "$1 (golden dollar)", 26.49),
        Coin("huf_5", Currency.HUF, "5 Ft", 21.2),
        Coin("huf_10", Currency.HUF, "10 Ft", 24.8),
        Coin("huf_20", Currency.HUF, "20 Ft", 26.3),
        Coin("huf_50", Currency.HUF, "50 Ft", 27.4),
        Coin("huf_100", Currency.HUF, "100 Ft", 23.8, bimetallic = true),
        Coin("huf_200", Currency.HUF, "200 Ft", 28.3, bimetallic = true),
    )

    fun coin(id: String?): Coin? = coins.firstOrNull { it.id == id }

    fun coinsFor(currency: Currency) = coins.filter { it.currency == currency }

    /**
     * Suggests the most likely coin of [currency] given an estimated diameter and whether
     * the coin looks bimetallic (different colour in the centre and the ring).
     */
    fun suggestCoin(currency: Currency, estimatedDiameterMm: Double?, looksBimetallic: Boolean): Coin {
        val all = coinsFor(currency)
        val pool = all.filter { it.bimetallic == looksBimetallic }.ifEmpty { all }
        if (estimatedDiameterMm == null) return pool.maxBy { it.diameterMm }
        return pool.minBy { kotlin.math.abs(it.diameterMm - estimatedDiameterMm) }
    }
}
