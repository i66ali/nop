package com.alisadeghi.tradingpro

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** مسیر یکپارچه دریافت نماد، قیمت و کندل بر اساس منبع انتخاب‌شده در تنظیمات. */
object MarketDataRepository {
    data class Quote(val bid: Double, val ask: Double, val last: Double, val timestamp: Long)

    suspend fun symbols(context: Context): List<SymbolInfo> = withContext(Dispatchers.IO) {
        if (Prefs.marketDataSource == "NOBITEX") {
            NobitexRepository.markets()
                .filter { !it.isClosed && it.symbol.active }
                .map { it.symbol }
                .sortedBy { it.name }
        } else {
            SymbolRepository.all(context)
        }
    }

    suspend fun quote(symbol: SymbolInfo): Quote = withContext(Dispatchers.IO) {
        if (symbol.marketSymbol.isNotBlank()) {
            val q = NobitexRepository.quote(symbol)
            Quote(q.bid, q.ask, q.last, q.timestamp)
        } else {
            val q = BiquoteRepository.quote(symbol.name)
            val last = when {
                q.bid.isFinite() && q.ask.isFinite() -> (q.bid + q.ask) / 2.0
                q.bid.isFinite() -> q.bid
                else -> q.ask
            }
            Quote(q.bid, q.ask, last, q.ts)
        }
    }

    suspend fun ohlc(symbol: SymbolInfo, interval: String, limit: Int = 400): List<MarketCandle> =
        if (symbol.marketSymbol.isNotBlank()) NobitexRepository.ohlc(symbol, interval, limit)
        else BiquoteRepository.ohlc(symbol.name, interval, limit)
}
