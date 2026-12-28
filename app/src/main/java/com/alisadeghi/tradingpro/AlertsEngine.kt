package com.alisadeghi.tradingpro

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** موتور سیگنال؛ منحصراً ۱۰۰ بازار برتر انتخاب‌شده از نوبیتکس را بررسی می‌کند. */
object AlertsEngine {

    private suspend fun scanSymbol(context: Context, symbol: SymbolInfo, tf: String, settings: IndicatorSettings) {
        if (symbol.marketSymbol.isBlank()) return
        val candles = runCatching { NobitexRepository.ohlc(symbol, tf, 250) }.getOrNull() ?: return
        val closed = candles.filter { !it.isOpen }
        if (closed.size < 60) return
        val res = IndicatorEngine.compute(closed, settings)
        val last = closed.last()
        when {
            res.isBuyOnLastBar() -> {
                val confidence = IndicatorEngine.confidence(closed, settings, "BUY")
                if (confidence >= Prefs.minSignalConfidence) fire(context, symbol, tf, "BUY", closed, symbol.digits, confidence, res)
            }
            res.isSellOnLastBar() -> {
                val confidence = IndicatorEngine.confidence(closed, settings, "SELL")
                if (confidence >= Prefs.minSignalConfidence) fire(context, symbol, tf, "SELL", closed, symbol.digits, confidence, res)
            }
        }
    }

    /** فهرست ورودی این تابع از API آمار بازار گرفته می‌شود، نه از واچ‌لیست. */
    suspend fun scanTopMarkets(
        context: Context,
        quoteCurrency: String = Prefs.scannerQuoteCurrency,
        tfs: List<String> = listOf("5m", "15m", "1h"),
        settings: IndicatorSettings = Prefs.indicator
    ) {
        val top100 = NobitexRepository.scanByVolume(quoteCurrency, 100, true)
        val throttle = Semaphore(permits = 4)
        coroutineScope {
            top100.map { market ->
                async(Dispatchers.IO) {
                    throttle.withPermit {
                        tfs.forEach { tf ->
                            runCatching { scanSymbol(context, market.symbol, tf, settings) }
                        }
                    }
                }
            }.awaitAll()
        }
    }

    private fun fire(
        context: Context,
        symbol: SymbolInfo,
        tf: String,
        side: String,
        candles: List<MarketCandle>,
        digits: Int,
        confidence: Int,
        result: IndicatorResult
    ) {
        val signalCandle = candles.last()
        val key = "${symbol.name}|$tf|${signalCandle.time}|$side"
        if (!Prefs.claim(key)) return

        val entry = signalCandle.close
        val tick = 10.0.pow(-digits.coerceIn(0, 10))
        val previous = candles.getOrNull(candles.lastIndex - 1) ?: signalCandle
        val stop = if (side == "BUY") min(previous.low, entry - tick) - tick
                   else max(previous.high, entry + tick) + tick
        val risk = abs(entry - stop).coerceAtLeast(tick)
        val target = nearestStructureTarget(candles, result, side, entry)
            ?: if (side == "BUY") entry + 2.0 * risk else entry - 2.0 * risk
        val validTarget = if (side == "BUY") max(target, entry + tick) else min(target, entry - tick)

        val record = SignalRecord(
            id = key, symbol = symbol, timeframe = tf, side = side,
            entry = entry, stopLoss = stop, takeProfit = validTarget,
            confidence = confidence, candleTime = signalCandle.time
        )
        Prefs.saveSignal(record)
        if (Prefs.alertsEnabled) SignalNotifications.notifySignal(context, record)
        val d = if (digits > 0) digits else IndicatorEngine.guessDigits(entry)
        val telegram = "${if (side == "BUY") "▲" else "▼"} $side ${symbol.name} $tf" +
            " | Entry: ${Formats.price(entry, d)} | SL: ${Formats.price(stop, d)}" +
            " | TP: ${Formats.price(validTarget, d)} | امتیاز فنی: $confidence%"
        if (Prefs.telegramToken.isNotBlank() && Prefs.telegramChat.isNotBlank())
            SignalNotifications.sendTelegram(Prefs.telegramToken, Prefs.telegramChat, telegram)
        val stamp = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US)
            .format(java.util.Date(signalCandle.time))
        Prefs.addHistory(context, "$stamp | ${symbol.name} | $tf | $side | " +
            "Entry ${Formats.price(entry, d)} | SL ${Formats.price(stop, d)} | TP ${Formats.price(validTarget, d)} | $confidence%")
    }

    /** خرید: نزدیک‌ترین مقاومت بالای ورود؛ فروش: نزدیک‌ترین حمایت پایین ورود. */
    private fun nearestStructureTarget(
        candles: List<MarketCandle>, result: IndicatorResult, side: String, entry: Double
    ): Double? {
        val candidates = mutableListOf<Double>()
        result.srLevels.forEach { (label, price) ->
            if (side == "BUY" && label.startsWith("R") && price > entry) candidates += price
            if (side == "SELL" && label.startsWith("S") && price < entry) candidates += price
        }
        val from = (candles.size - 120).coerceAtLeast(2)
        for (i in from until candles.size - 2) {
            val c = candles[i]
            val isPivotHigh = c.high >= candles[i - 1].high && c.high >= candles[i - 2].high &&
                c.high >= candles[i + 1].high && c.high >= candles[i + 2].high
            val isPivotLow = c.low <= candles[i - 1].low && c.low <= candles[i - 2].low &&
                c.low <= candles[i + 1].low && c.low <= candles[i + 2].low
            if (side == "BUY" && isPivotHigh && c.high > entry) candidates += c.high
            if (side == "SELL" && isPivotLow && c.low < entry) candidates += c.low
        }
        return if (candidates.isEmpty()) null else if (side == "BUY") candidates.minOrNull() else candidates.maxOrNull()
    }
}
