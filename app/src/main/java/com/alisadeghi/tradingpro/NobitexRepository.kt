package com.alisadeghi.tradingpro

import android.content.Context
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/** اتصال عمومی بازار و اتصال امضاشده حساب معاملاتی نوبیتکس. */
object NobitexRepository {
    private const val BASE = "https://apiv2.nobitex.ir"

    data class Market(
        val symbol: SymbolInfo,
        val volumeBase24h: Double,
        val turnover24h: Double,
        val lastPrice: Double,
        val dayChangePercent: Double,
        val isClosed: Boolean
    )

    data class Quote(val bid: Double, val ask: Double, val last: Double, val timestamp: Long)

    @Volatile private var marketsCache: List<Market> = emptyList()
    @Volatile private var marketsCacheAt: Long = 0L

    private fun publicGet(path: String): JSONObject {
        val conn = (URL(BASE + path).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 12000
            readTimeout = 18000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "AliSadeghiTradingPro/2.3")
        }
        try {
            val code = conn.responseCode
            val response = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) error("خطای دریافت اطلاعات نوبیتکس ($code): $response")
            val json = JSONObject(response)
            if (json.optString("status") == "failed") error(json.optString("message", "درخواست بازار ناموفق بود."))
            return json
        } finally {
            conn.disconnect()
        }
    }

    private fun decodePrivateKey(value: String): ByteArray {
        val raw = value.trim()
        val decoded = if (raw.matches(Regex("(?i)^[0-9a-f]{64,128}$"))) {
            raw.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        } else runCatching { Base64.decode(raw, Base64.URL_SAFE or Base64.NO_WRAP) }.getOrElse {
            Base64.decode(raw, Base64.DEFAULT)
        }
        require(decoded.size == 32 || decoded.size == 64) {
            "فرمت کلید خصوصی باید Base64/Hex با طول ۳۲ یا ۶۴ بایت باشد."
        }
        return decoded.copyOfRange(0, 32)
    }

    private fun signedRequest(context: Context, method: String, path: String, body: String = ""): JSONObject {
        val creds = SecureSecrets.load(context) ?: error("ابتدا API Key و کلید خصوصی را در بخش نوبیتکس ذخیره کنید.")
        val timestamp = (System.currentTimeMillis() / 1000L).toString()
        val message = timestamp + method.uppercase(Locale.US) + path + body
        val privateParams = Ed25519PrivateKeyParameters(decodePrivateKey(creds.second), 0)
        val signer = Ed25519Signer()
        signer.init(true, privateParams)
        val bytes = message.toByteArray(Charsets.UTF_8)
        signer.update(bytes, 0, bytes.size)
        val signature = signer.generateSignature()
        val signatureB64 = Base64.encodeToString(signature, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)

        val conn = (URL(BASE + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method.uppercase(Locale.US)
            connectTimeout = 15000
            readTimeout = 20000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "AliSadeghiTradingPro-2.3")
            setRequestProperty("Nobitex-Key", creds.first)
            setRequestProperty("Nobitex-Timestamp", timestamp)
            setRequestProperty("Nobitex-Signature", signatureB64)
            if (body.isNotEmpty()) {
                setRequestProperty("Content-Type", "application/json")
                doOutput = true
                outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
        }
        try {
            val code = conn.responseCode
            val response = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() } ?: ""
            val json = runCatching { JSONObject(response) }.getOrElse { JSONObject().put("message", response) }
            if (code !in 200..299 || json.optString("status") == "failed") {
                error("خطای نوبیتکس ($code): " + json.optString("message", json.optString("code", response)))
            }
            return json
        } finally {
            conn.disconnect()
        }
    }

    /** فهرست بازارهای فعال از آمار رسمی ۲۴ ساعته؛ حجم ریالی و تتری با هم رتبه‌بندی نمی‌شوند. */
    suspend fun markets(forceRefresh: Boolean = false): List<Market> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (!forceRefresh && marketsCache.isNotEmpty() && now - marketsCacheAt < 30_000L) {
            return@withContext marketsCache
        }
        val root = publicGet("/market/stats")
        val stats = root.optJSONObject("stats") ?: error("پاسخ آمار بازار نوبیتکس نامعتبر است.")
        val out = mutableListOf<Market>()
        val keys = stats.keys()
        while (keys.hasNext()) {
            val pairKey = keys.next()
            val parts = pairKey.split('-')
            if (parts.size != 2) continue // از جمله کلید global که بازار قابل معامله نیست.
            val base = parts[0].lowercase(Locale.US)
            val quote = parts[1].lowercase(Locale.US)
            val item = stats.optJSONObject(pairKey) ?: continue
            val latest = item.optString("latest", item.optString("mark", "0")).toDoubleOrNull() ?: 0.0
            val volumeSrc = item.optString("volumeSrc", "0").toDoubleOrNull() ?: 0.0
            val volumeDst = item.optString("volumeDst", "0").toDoubleOrNull() ?: 0.0
            if (latest <= 0.0 || volumeSrc <= 0.0 || volumeDst <= 0.0) continue
            val isClosed = item.optBoolean("isClosed", false)
            val marketTicker = base.uppercase(Locale.US) + if (quote == "rls") "IRT" else quote.uppercase(Locale.US)
            val digits = when {
                quote == "rls" -> 0
                latest >= 1000.0 -> 2
                latest >= 1.0 -> 3
                latest >= 0.01 -> 5
                else -> 8
            }
            val symbol = SymbolInfo(
                name = marketTicker,
                description = "${base.uppercase(Locale.US)}/${if (quote == "rls") "IRT" else quote.uppercase(Locale.US)} · نوبیتکس",
                type = "Crypto",
                exchange = "NOBITEX",
                digits = digits,
                active = !isClosed,
                baseCurrency = base,
                quoteCurrency = quote,
                marketSymbol = marketTicker
            )
            out += Market(
                symbol = symbol,
                volumeBase24h = volumeSrc,
                turnover24h = volumeDst,
                lastPrice = latest,
                dayChangePercent = item.optString("dayChange", "0").toDoubleOrNull() ?: 0.0,
                isClosed = isClosed
            )
        }
        marketsCache = out.sortedBy { it.symbol.name }
        marketsCacheAt = now
        marketsCache
    }

    suspend fun scanByVolume(quoteCurrency: String = "usdt", limit: Int = 100, forceRefresh: Boolean = true): List<Market> {
        val quote = quoteCurrency.lowercase(Locale.US)
        require(quote == "usdt" || quote == "rls") { "ارز مظنه فقط می‌تواند USDT یا RLS باشد." }
        return markets(forceRefresh)
            .filter { !it.isClosed && it.symbol.quoteCurrency == quote }
            .sortedByDescending { it.turnover24h }
            .take(limit.coerceIn(1, 100))
    }

    suspend fun quote(symbol: SymbolInfo): Quote = withContext(Dispatchers.IO) {
        val ticker = symbol.marketSymbol.ifBlank { error("نماد متعلق به بازار نوبیتکس نیست.") }
        val j = publicGet("/v3/orderbook/$ticker")
        fun firstPrice(arrayName: String): Double {
            val arr = j.optJSONArray(arrayName) ?: JSONArray()
            if (arr.length() == 0) return Double.NaN
            return arr.optJSONArray(0)?.optString(0)?.toDoubleOrNull() ?: Double.NaN
        }
        Quote(
            bid = firstPrice("bids"),
            ask = firstPrice("asks"),
            last = j.optString("lastTradePrice", "0").toDoubleOrNull() ?: 0.0,
            timestamp = j.optLong("lastUpdate", System.currentTimeMillis())
        )
    }

    suspend fun ohlc(symbol: SymbolInfo, interval: String, limit: Int = 400): List<MarketCandle> = withContext(Dispatchers.IO) {
        val ticker = symbol.marketSymbol.ifBlank { error("نماد متعلق به بازار نوبیتکس نیست.") }
        val resolution = when (interval) {
            "1m" -> "1"
            "5m" -> "5"
            "15m" -> "15"
            "30m" -> "30"
            "1h" -> "60"
            "4h" -> "240"
            "1d" -> "D"
            else -> error("تایم‌فریم پشتیبانی نمی‌شود: $interval")
        }
        val to = System.currentTimeMillis() / 1000L
        val path = "/market/udf/history?symbol=$ticker&resolution=$resolution&to=$to&countback=${limit.coerceIn(50, 1000)}"
        val j = publicGet(path)
        if (j.optString("s") != "ok") error(j.optString("errmsg", "برای این نماد در این تایم‌فریم داده‌ای موجود نیست."))
        val t = j.optJSONArray("t") ?: JSONArray()
        val o = j.optJSONArray("o") ?: JSONArray()
        val h = j.optJSONArray("h") ?: JSONArray()
        val l = j.optJSONArray("l") ?: JSONArray()
        val c = j.optJSONArray("c") ?: JSONArray()
        val v = j.optJSONArray("v") ?: JSONArray()
        val n = listOf(t.length(), o.length(), h.length(), l.length(), c.length()).minOrNull() ?: 0
        if (n == 0) error("کندلی برای این بازه دریافت نشد.")
        (0 until n).map { i ->
            MarketCandle(
                time = t.getLong(i) * 1000L,
                open = o.getDouble(i), high = h.getDouble(i), low = l.getDouble(i), close = c.getDouble(i),
                volume = v.optDouble(i, 0.0),
                // آخرین کندل ممکن است هنوز در حال شکل‌گیری باشد؛ در محاسبه سیگنال لحاظ نمی‌شود.
                isOpen = i == n - 1
            )
        }
    }

    suspend fun testConnection(context: Context): String = withContext(Dispatchers.IO) {
        val j = signedRequest(context, "POST", "/users/profile")
        "اتصال موفق به نوبیتکس" + if (j.has("user")) " · حساب شناسایی شد" else ""
    }

    suspend fun wallets(context: Context): JSONObject = withContext(Dispatchers.IO) {
        signedRequest(context, "GET", "/users/wallets/list")
    }

    suspend fun spotOrder(
        context: Context, side: String, base: String, quote: String, amount: String, price: String
    ): JSONObject = withContext(Dispatchers.IO) {
        require(side == "buy" || side == "sell")
        require(amount.toBigDecimalOrNull()?.signum() == 1) { "مقدار سفارش نامعتبر است." }
        require(price.toBigDecimalOrNull()?.signum() == 1) { "قیمت سفارش نامعتبر است." }
        val body = JSONObject().put("type", side).put("srcCurrency", base.lowercase())
            .put("dstCurrency", quote.lowercase()).put("amount", amount).put("price", price)
            .put("execution", "limit").toString()
        signedRequest(context, "POST", "/market/orders/add", body)
    }

    /**
     * معامله سیگنال: ورود Market یا Limit و سپس OCO برای مقدار واقعاً پرشده.
     * اگر سفارش ورود پر نشود، سفارش حفاظتی ساخته نمی‌شود و نتیجه صریحاً گزارش می‌شود.
     */
    suspend fun executeSignalTrade(
        context: Context,
        side: String,
        base: String,
        quote: String,
        amount: String,
        entryReference: String,
        takeProfit: String,
        stopLoss: String,
        execution: String = "market"
    ): String = withContext(Dispatchers.IO) {
        require(side == "buy" || side == "sell") { "جهت معامله نامعتبر است." }
        require(execution == "market" || execution == "limit") { "نوع سفارش ورود نامعتبر است." }
        val qty = amount.toBigDecimalOrNull()?.takeIf { it.signum() > 0 } ?: error("مقدار معامله معتبر نیست.")
        val entry = entryReference.toBigDecimalOrNull()?.takeIf { it.signum() > 0 } ?: error("قیمت ورود معتبر نیست.")
        val tp = takeProfit.toBigDecimalOrNull()?.takeIf { it.signum() > 0 } ?: error("حدسود معتبر نیست.")
        val sl = stopLoss.toBigDecimalOrNull()?.takeIf { it.signum() > 0 } ?: error("حدضرر معتبر نیست.")
        if (side == "buy") require(tp > entry && sl < entry) { "برای BUY باید حدسود بالاتر و حدضرر پایین‌تر از ورود باشد." }
        else require(tp < entry && sl > entry) { "برای SELL باید حدسود پایین‌تر و حدضرر بالاتر از ورود باشد." }

        val entryBody = JSONObject()
            .put("type", side)
            .put("srcCurrency", base.lowercase(Locale.US))
            .put("dstCurrency", quote.lowercase(Locale.US))
            .put("amount", qty.stripTrailingZeros().toPlainString())
            .put("price", entry.stripTrailingZeros().toPlainString())
            .put("execution", execution)
            .toString()
        val entryResult = signedRequest(context, "POST", "/market/orders/add", entryBody)
        val order = entryResult.optJSONObject("order") ?: error("سفارش ورود پاسخ قابل‌خواندن نداشت: ${entryResult}")
        val matchedText = order.optString("matchedAmount", "0")
        val matched = matchedText.toBigDecimalOrNull() ?: BigDecimal.ZERO
        val unmatched = order.optString("unmatchedAmount", "0").toBigDecimalOrNull() ?: BigDecimal.ZERO
        val entryId = order.optString("id", "—")
        if (matched.signum() <= 0) {
            val orderKind = if (execution == "limit") "سفارش Limit" else "سفارش Market"
            return@withContext "$orderKind با شناسه $entryId به نوبیتکس ارسال شد، اما هنوز مقداری پر نشده است. حدسود و حدضرر تا زمان پرشدن ورود ثبت نشدند."
        }

        val exitSide = if (side == "buy") "sell" else "buy"
        // برای جلوگیری از برگشت‌نخوردن سفارش stop-limit، قیمت limit اندکی آن‌سوی stop تنظیم می‌شود.
        val stopLimit = if (exitSide == "sell") sl.multiply(BigDecimal("0.999")) else sl.multiply(BigDecimal("1.001"))
        val ocoBody = JSONObject()
            .put("type", exitSide)
            .put("srcCurrency", base.lowercase(Locale.US))
            .put("dstCurrency", quote.lowercase(Locale.US))
            .put("amount", matched.stripTrailingZeros().toPlainString())
            .put("mode", "oco")
            .put("price", tp.stripTrailingZeros().toPlainString())
            .put("stopPrice", sl.stripTrailingZeros().toPlainString())
            .put("stopLimitPrice", stopLimit.stripTrailingZeros().toPlainString())
            .toString()
        val ocoResult = runCatching { signedRequest(context, "POST", "/market/orders/add", ocoBody) }
        if (ocoResult.isFailure) {
            return@withContext "ورود ثبت شد (شناسه $entryId، مقدار پرشده $matched)، اما ثبت OCO حدسود/حدضرر ناموفق بود: ${ocoResult.exceptionOrNull()?.message}. لطفاً سفارش حفاظتی را در نوبیتکس بررسی کنید."
        }
        val partialNote = if (unmatched.signum() > 0) " مقدار پرنشده ورود: $unmatched و خارج از پوشش OCO است." else ""
        "ورود با شناسه $entryId انجام شد؛ OCO حدسود و حدضرر برای مقدار پرشده $matched ثبت شد.${partialNote}\nپاسخ سفارش حفاظتی: ${ocoResult.getOrThrow().optString("status", "ok")}" 
    }

    suspend fun marginOrder(
        context: Context, side: String, base: String, quote: String,
        amount: String, price: String, leverage: String
    ): JSONObject = withContext(Dispatchers.IO) {
        require(side == "buy" || side == "sell")
        require(amount.toBigDecimalOrNull()?.signum() == 1)
        require(price.toBigDecimalOrNull()?.signum() == 1)
        require(leverage.toBigDecimalOrNull()?.signum() == 1)
        val body = JSONObject().put("type", side).put("srcCurrency", base.lowercase())
            .put("dstCurrency", quote.lowercase()).put("amount", amount)
            .put("price", price).put("leverage", leverage).put("execution", "limit").toString()
        signedRequest(context, "POST", "/margin/orders/add", body)
    }
}
