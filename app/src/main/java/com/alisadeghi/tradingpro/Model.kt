package com.alisadeghi.tradingpro

import java.util.Locale

data class MarketCandle(
    val time: Long,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val volume: Double,
    val isOpen: Boolean
)

data class SymbolInfo(
    val name: String,
    val description: String,
    val type: String,
    val exchange: String,
    val digits: Int,
    val active: Boolean,
    /** Fields used only for exchange-native markets such as Nobitex. */
    val baseCurrency: String = "",
    val quoteCurrency: String = "",
    val marketSymbol: String = ""
)

enum class AssetGroup(val fa: String) {
    ALL("همه"),
    FOREX("فارکس"),
    CRYPTO("کریپتو"),
    METALS("طلا و فلز"),
    INDEX("شاخص"),
    COMMODITY("کالا"),
    STOCK("سهام"),
    OTHER("سایر")
}

object Formats {
    fun price(v: Double, digits: Int): String =
        if (!v.isFinite()) "—" else String.format(Locale.US, "%." + digits + "f", v)

    fun num(v: Double, decimals: Int = 2): String =
        if (!v.isFinite()) "—" else String.format(Locale.US, "%." + decimals + "f", v)
}


/** سیگنال کامل ذخیره‌شده برای نمایش روی چارت و بازکردن از اعلان گوشی. */
data class SignalRecord(
    val id: String,
    val symbol: SymbolInfo,
    val timeframe: String,
    val side: String,
    val entry: Double,
    val stopLoss: Double,
    val takeProfit: Double,
    val confidence: Int,
    val candleTime: Long,
    val createdAt: Long = System.currentTimeMillis()
)

data class ChartDrawing(
    val id: String,
    val vertical: Boolean,
    val value: Double,
    val label: String
)
