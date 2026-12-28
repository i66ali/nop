package com.alisadeghi.tradingpro

import android.content.Context
import android.content.SharedPreferences

object Prefs {
    private lateinit var sp: SharedPreferences

    fun init(c: Context) {
        if (!::sp.isInitialized) sp = c.getSharedPreferences("tradingpro", Context.MODE_PRIVATE)
    }

    private fun check() {
        if (!::sp.isInitialized) throw IllegalStateException("Prefs.init not called")
    }

    var alertsEnabled: Boolean
        get() = sp.getBoolean("alerts", false)
        set(v) = sp.edit().putBoolean("alerts", v).apply()

    var serviceEnabled: Boolean
        get() = sp.getBoolean("service", false)
        set(v) = sp.edit().putBoolean("service", v).apply()

    var pollSeconds: Int
        get() = sp.getInt("poll", 60)
        set(v) = sp.edit().putInt("poll", v.coerceIn(20, 600)).apply()

    var telegramToken: String
        get() = sp.getString("tg_token", "") ?: ""
        set(v) = sp.edit().putString("tg_token", v.trim()).apply()

    var telegramChat: String
        get() = sp.getString("tg_chat", "") ?: ""
        set(v) = sp.edit().putString("tg_chat", v.trim()).apply()

    var watchlist: Set<String>
        get() = sp.getStringSet("watch", null)?.toSet()
            ?: setOf("EURUSD", "GBPUSD", "XAUUSD", "BTCUSD", "ETHUSD")
        set(v) = sp.edit().putStringSet("watch", v).apply()

    fun addWatch(name: String) { watchlist = watchlist + name }
    fun removeWatch(name: String) { watchlist = watchlist - name }
    fun isWatched(name: String): Boolean = watchlist.contains(name)



    /** منبع داده‌ی بازار؛ BIQUOTE منبع قبلی و NOBITEX صرافی نوبیتکس است. */
    var marketDataSource: String
        get() = sp.getString("market_data_source", "BIQUOTE") ?: "BIQUOTE"
        set(v) = sp.edit().putString("market_data_source", if (v == "NOBITEX") "NOBITEX" else "BIQUOTE").apply()


    /** بازار مظنه‌ای که اسکنر ۱۰۰ نماد برتر و موتور سیگنال از آن استفاده می‌کنند. */
    var scannerQuoteCurrency: String
        get() = sp.getString("scanner_quote_currency", "usdt") ?: "usdt"
        set(v) = sp.edit().putString("scanner_quote_currency", if (v == "rls") "rls" else "usdt").apply()

    fun saveSignal(signal: SignalRecord) {
        val current = signals().filterNot { it.id == signal.id }
        val all = (current + signal).sortedBy { it.createdAt }.takeLast(300)
        val array = org.json.JSONArray()
        all.forEach { item ->
            val o = org.json.JSONObject()
                .put("id", item.id).put("name", item.symbol.name)
                .put("description", item.symbol.description).put("type", item.symbol.type)
                .put("exchange", item.symbol.exchange).put("digits", item.symbol.digits)
                .put("active", item.symbol.active).put("base", item.symbol.baseCurrency)
                .put("quote", item.symbol.quoteCurrency).put("marketSymbol", item.symbol.marketSymbol)
                .put("tf", item.timeframe).put("side", item.side).put("entry", item.entry)
                .put("sl", item.stopLoss).put("tp", item.takeProfit).put("confidence", item.confidence)
                .put("candleTime", item.candleTime).put("createdAt", item.createdAt)
            array.put(o)
        }
        sp.edit().putString("signal_records", array.toString()).apply()
    }

    fun signals(): List<SignalRecord> = runCatching {
        val raw = sp.getString("signal_records", "[]") ?: "[]"
        val arr = org.json.JSONArray(raw)
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val symbol = SymbolInfo(
                name = o.optString("name"), description = o.optString("description"),
                type = o.optString("type"), exchange = o.optString("exchange"),
                digits = o.optInt("digits", 4), active = o.optBoolean("active", true),
                baseCurrency = o.optString("base"), quoteCurrency = o.optString("quote"),
                marketSymbol = o.optString("marketSymbol")
            )
            SignalRecord(
                id = o.optString("id"), symbol = symbol, timeframe = o.optString("tf"),
                side = o.optString("side"), entry = o.optDouble("entry"),
                stopLoss = o.optDouble("sl"), takeProfit = o.optDouble("tp"),
                confidence = o.optInt("confidence"), candleTime = o.optLong("candleTime"),
                createdAt = o.optLong("createdAt", System.currentTimeMillis())
            )
        }.sortedByDescending { it.createdAt }
    }.getOrDefault(emptyList())

    fun signalById(id: String): SignalRecord? = signals().firstOrNull { it.id == id }

    fun clearSignals() = sp.edit().putString("signal_records", "[]").apply()

    var minSignalConfidence: Int
        get() = sp.getInt("min_signal_confidence", 60).coerceIn(0, 100)
        set(v) = sp.edit().putInt("min_signal_confidence", v.coerceIn(0, 100)).apply()

    var indicator: IndicatorSettings
        get() = IndicatorSettings.fromJson(sp.getString("ind_settings", null) ?: "")
        set(v) = sp.edit().putString("ind_settings", v.toJson()).apply()

    fun history(context: Context): List<String> =
        (sp.getString("alert_history", "") ?: "").split("\n").filter { it.isNotBlank() }.reversed()

    fun addHistory(context: Context, line: String) {
        val h = ((sp.getString("alert_history", "") ?: "").split("\n").filter { it.isNotBlank() } + line).takeLast(100)
        sp.edit().putString("alert_history", h.joinToString("\n")).apply()
    }

    fun clearHistory() = sp.edit().putString("alert_history", "").apply()

    private fun seenKeys(): MutableSet<String> =
        (sp.getStringSet("seen", null) ?: emptySet()).toMutableSet()

    /** هر سیگنال فقط یک‌بار برای هر کندل بسته‌شده ارسال می‌شود. */
    fun claim(key: String): Boolean {
        val s = seenKeys()
        if (!s.add(key)) return false
        sp.edit().putStringSet("seen", s).apply()
        return true
    }
}
