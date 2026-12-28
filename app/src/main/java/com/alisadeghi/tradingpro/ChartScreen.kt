package com.alisadeghi.tradingpro

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.util.Locale

/** صفحه چارت با پنجره اندیکاتور، UT Bot، ابزار رسم و اجرای اختیاری سیگنال. */
@Composable
fun ChartScreen(
    symbol: SymbolInfo,
    initialSignal: SignalRecord? = null,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var tf by remember(symbol.name, initialSignal?.id) { mutableStateOf(initialSignal?.timeframe ?: "15m") }
    var candles by remember { mutableStateOf<List<MarketCandle>>(emptyList()) }
    var error by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<IndicatorResult?>(null) }
    var tapIdx by remember { mutableStateOf<Int?>(null) }
    var alertsOn by remember { mutableStateOf(Prefs.alertsEnabled && (android.os.Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)) }
    var liveQuote by remember { mutableStateOf<MarketDataRepository.Quote?>(null) }
    var refreshKey by remember { mutableIntStateOf(0) }
    var tradeSide by remember { mutableStateOf<String?>(null) }
    var signalDismissed by remember(initialSignal?.id) { mutableStateOf(false) }

    var zoom by remember(symbol.name) { mutableFloatStateOf(1f) }
    var panBars by remember(symbol.name) { mutableFloatStateOf(0f) }
    var priceScale by remember(symbol.name) { mutableFloatStateOf(1f) }
    var pricePan by remember(symbol.name) { mutableFloatStateOf(0f) }
    var showMainChart by remember(symbol.name) { mutableStateOf(true) }
    var showIndicatorPane by remember(symbol.name) { mutableStateOf(true) }
    var showUtBot by remember(symbol.name) { mutableStateOf(true) }
    var showVolume by remember(symbol.name) { mutableStateOf(true) }
    var drawMode by remember(symbol.name) { mutableStateOf<String?>(null) }
    var drawings by remember(symbol.name) { mutableStateOf<List<ChartDrawing>>(emptyList()) }
    val s = Prefs.indicator

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        alertsOn = granted
        Prefs.alertsEnabled = granted
        if (granted) {
            SignalNotifications.ensureChannels(context)
            if (Prefs.serviceEnabled) AlertService.start(context)
        }
    }

    LaunchedEffect(symbol.name, symbol.marketSymbol, tf, refreshKey) {
        error = ""
        candles = emptyList()
        result = null
        while (true) {
            val loaded = runCatching { MarketDataRepository.ohlc(symbol, tf, 400) }
            loaded.onSuccess { data ->
                candles = data
                val closed = data.filter { candle -> !candle.isOpen }
                if (closed.size < 30) {
                    result = null
                    error = if (data.isEmpty()) "برای این نماد داده‌ای دریافت نشد." else "برای محاسبه اندیکاتور حداقل ۳۰ کندل بسته لازم است."
                } else {
                    val computed = runCatching { IndicatorEngine.compute(closed, s) }
                    result = computed.getOrNull()
                    if (computed.isFailure) error = "محاسبه اندیکاتور ناموفق بود: ${computed.exceptionOrNull()?.message ?: "خطای نامشخص"}"
                    else error = ""
                }
            }.onFailure { if (candles.isEmpty()) error = it.message ?: "خطا در دریافت اطلاعات بازار" }
            delay(15000)
        }
    }

    LaunchedEffect(symbol.name, symbol.marketSymbol) {
        while (true) {
            liveQuote = runCatching { MarketDataRepository.quote(symbol) }.getOrNull()
            delay(5000)
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 10.dp).verticalScroll(rememberScrollState())) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("‹ بازگشت", color = Blue, fontSize = 14.sp, modifier = Modifier.clickable { onBack() }.padding(4.dp))
            Spacer(Modifier.weight(1f))
            Text(symbol.name, color = White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
        val currentPrice = liveQuote?.last ?: candles.lastOrNull()?.close ?: 0.0
        val priorClose = candles.dropLast(1).lastOrNull()?.close ?: candles.lastOrNull()?.open ?: currentPrice
        val priceChange = if (priorClose > 0) (currentPrice - priorClose) / priorClose * 100.0 else 0.0
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("قیمت ${Formats.price(currentPrice, symbol.digits)}", color = White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(10.dp))
            Text((if (priceChange >= 0) "+" else "") + Formats.num(priceChange, 2) + "%", color = if (priceChange >= 0) Green else Red, fontSize = 12.sp)
            Spacer(Modifier.weight(1f))
            Text(if (symbol.marketSymbol.isNotBlank()) "NOBITEX" else "منبع فعلی", color = Muted, fontSize = 9.sp)
        }
        liveQuote?.let { live ->
            Text("Bid ${Formats.price(live.bid, symbol.digits)}  |  Ask ${Formats.price(live.ask, symbol.digits)}  |  Last ${Formats.price(live.last, symbol.digits)}", color = Muted, fontSize = 10.sp)
        }

        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf("1m", "5m", "15m", "30m", "1h", "4h", "1d").forEach { tfx ->
                Box(
                    Modifier.clickable { tf = tfx; tapIdx = null; panBars = 0f }
                        .background(if (tfx == tf) Green.copy(alpha = 0.2f) else Panel2, MaterialTheme.shapes.small)
                        .padding(horizontal = 8.dp, vertical = 5.dp)
                ) { Text(tfx, color = if (tfx == tf) Green else Muted, fontSize = 10.sp) }
            }
            Spacer(Modifier.weight(1f))
            Text("⟳", color = Muted, fontSize = 16.sp, modifier = Modifier.clickable { refreshKey++ }.padding(4.dp))
        }

        Row(Modifier.fillMaxWidth().padding(top = 7.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            FilterChip(selected = showMainChart, onClick = { showMainChart = !showMainChart }, label = { Text("چارت اصلی") })
            FilterChip(selected = showIndicatorPane, onClick = { showIndicatorPane = !showIndicatorPane }, label = { Text("پنجره اندیکاتورها") })
            FilterChip(selected = showUtBot, onClick = { showUtBot = !showUtBot }, label = { Text("UT Bot") })
            FilterChip(selected = showVolume, onClick = { showVolume = !showVolume }, label = { Text("حجم") })
        }

        if (showMainChart) {
            Box(Modifier.fillMaxWidth().height(410.dp).padding(top = 7.dp).background(Panel, MaterialTheme.shapes.small)) {
                if (candles.isEmpty()) {
                    Text(if (error.isNotEmpty()) "خطا: $error" else "در حال دریافت کندل‌ها…", color = Muted, modifier = Modifier.align(Alignment.Center))
                } else {
                    PriceChart(
                        candles = candles,
                        result = result,
                        settings = s,
                        digits = symbol.digits,
                        showLinReg = s.linReg,
                        showZones = s.showZones,
                        showSR = s.showSR,
                        showTrails = showUtBot,
                        showMarkers = true,
                        showVolume = showVolume,
                        livePrice = liveQuote?.last,
                        zoom = zoom,
                        panBars = panBars,
                        priceScale = priceScale,
                        pricePan = pricePan,
                        onViewportChange = { z, p, ps, pp -> zoom = z; panBars = p.coerceAtMost((candles.size - 20).coerceAtLeast(0).toFloat()); priceScale = ps; pricePan = pp },
                        drawings = drawings,
                        signal = if (signalDismissed) null else initialSignal,
                        drawMode = drawMode,
                        onTap = { tapIdx = it },
                        onDrawAt = { index, price ->
                            val candle = candles.getOrNull(index)
                            if (candle != null) {
                                drawings = drawings + if (drawMode == "horizontal") {
                                    ChartDrawing("h-${System.nanoTime()}", false, price, "H")
                                } else {
                                    ChartDrawing("v-${System.nanoTime()}", true, candle.time.toDouble(), "V")
                                }
                            }
                            drawMode = null
                        }
                    )
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("با دو انگشت زوم کنید؛ داخل نمودار برای جابه‌جایی و روی ستون قیمت برای اسکرول محور بکشید.", color = Muted, fontSize = 9.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = { zoom = 1f; panBars = 0f; priceScale = 1f; pricePan = 0f }) { Text("بازنشانی نما", color = Blue, fontSize = 10.sp) }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = drawMode == "horizontal", onClick = { drawMode = if (drawMode == "horizontal") null else "horizontal" }, label = { Text("رسم خط افقی") })
                FilterChip(selected = drawMode == "vertical", onClick = { drawMode = if (drawMode == "vertical") null else "vertical" }, label = { Text("رسم خط عمودی") })
                TextButton(onClick = { drawings = emptyList(); drawMode = null }) { Text("پاک‌کردن خطوط", color = Red, fontSize = 10.sp) }
            }
            if (drawMode != null) Text("حالا روی محل دلخواه نمودار لمس کنید تا ${if (drawMode == "horizontal") "خط افقی در قیمت لمس‌شده" else "خط عمودی در زمان کندل"} رسم شود.", color = Amber, fontSize = 10.sp)
        }

        if (showIndicatorPane) {
            Text("پنجره اندیکاتورها · RSI / MACD", color = White, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp, bottom = 3.dp))
            Box(Modifier.fillMaxWidth().height(130.dp).background(Panel, MaterialTheme.shapes.small)) {
                if (candles.isNotEmpty()) IndicatorPane(candles.filter { !it.isOpen }, s, zoom, panBars)
            }
        }

        if (candles.isNotEmpty() && error.isNotBlank()) Text(error, color = Red, fontSize = 10.sp, modifier = Modifier.padding(top = 5.dp))
        val shownIndex = tapIdx?.coerceIn(0, candles.lastIndex) ?: candles.lastIndex
        val shown = candles.getOrNull(shownIndex)
        if (shown != null) {
            val prev = candles.getOrNull(shownIndex - 1)
            val delta = if (prev != null && prev.close != 0.0) (shown.close - prev.close) / prev.close * 100.0 else 0.0
            Text(
                "O ${Formats.price(shown.open, symbol.digits)}  H ${Formats.price(shown.high, symbol.digits)}  L ${Formats.price(shown.low, symbol.digits)}  C ${Formats.price(shown.close, symbol.digits)}  " +
                    "${if (delta >= 0) "+" else ""}${Formats.num(delta, 2)}%",
                color = if (delta >= 0) Green else Red, fontSize = 10.sp, modifier = Modifier.padding(top = 7.dp)
            )
        }

        if (initialSignal != null && !signalDismissed) {
            Card(colors = CardDefaults.cardColors(containerColor = Panel), modifier = Modifier.fillMaxWidth().padding(top = 9.dp)) {
                Column(Modifier.padding(11.dp)) {
                    Text("سیگنال انتخاب‌شده: ${initialSignal.side} · ${initialSignal.symbol.name} · ${initialSignal.timeframe}", color = if (initialSignal.side == "BUY") Green else Red, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text("ورود: ${Formats.price(initialSignal.entry, symbol.digits)}   حدضرر: ${Formats.price(initialSignal.stopLoss, symbol.digits)}   حدسود: ${Formats.price(initialSignal.takeProfit, symbol.digits)}", color = White, fontSize = 11.sp, modifier = Modifier.padding(top = 5.dp))
                    Text("استاپ بر اساس سقف/کف کندل قبل از کندل سیگنال و هدف بر اساس نزدیک‌ترین حمایت یا مقاومت محاسبه شده است.", color = Muted, fontSize = 9.sp, modifier = Modifier.padding(top = 4.dp))
                    Row(Modifier.fillMaxWidth().padding(top = 7.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { tradeSide = initialSignal.side.lowercase(Locale.US) }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = Green)) {
                            Text("بررسی و اجرای معامله", color = androidx.compose.ui.graphics.Color.Black, fontSize = 11.sp)
                        }
                        OutlinedButton(onClick = { signalDismissed = true }, modifier = Modifier.weight(1f)) { Text("فعلاً معامله نمی‌کنم", fontSize = 11.sp) }
                    }
                }
            }
        } else {
            result?.let { res ->
                val isBuy = res.isBuyOnLastBar()
                val isSell = res.isSellOnLastBar()
                val suggestedSide = when { isBuy -> "buy"; isSell -> "sell"; else -> null }
                Card(colors = CardDefaults.cardColors(containerColor = Panel), modifier = Modifier.fillMaxWidth().padding(top = 9.dp)) {
                    Column(Modifier.padding(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(when { isBuy -> "▲ سیگنال BUY روی آخرین کندل بسته"; isSell -> "▼ سیگنال SELL روی آخرین کندل بسته"; res.position == 1 -> "وضعیت: LONG"; res.position == -1 -> "وضعیت: SHORT"; else -> "بدون سیگنال جدید" }, color = if (isBuy || res.position == 1) Green else if (isSell || res.position == -1) Red else Muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("هشدار موبایل", color = Muted, fontSize = 9.sp)
                                Switch(checked = alertsOn, onCheckedChange = { enabled ->
                                    if (enabled && android.os.Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    else {
                                        alertsOn = enabled
                                        Prefs.alertsEnabled = enabled
                                        if (enabled) {
                                            SignalNotifications.ensureChannels(context)
                                            if (Prefs.serviceEnabled) AlertService.start(context)
                                        }
                                    }
                                })
                            }
                        }
                        if (s.showDashboard && res.dashboard.isNotBlank()) res.dashboard.split("\n").forEach { Text(it, color = Muted, fontSize = 10.sp, lineHeight = 14.sp) }
                        if (suggestedSide != null) Button(onClick = { tradeSide = suggestedSide }, modifier = Modifier.fillMaxWidth().padding(top = 7.dp), colors = ButtonDefaults.buttonColors(containerColor = Green)) { Text("تنظیم معامله ${suggestedSide.uppercase(Locale.US)}", color = androidx.compose.ui.graphics.Color.Black) }
                    }
                }
            }
        }
        Spacer(Modifier.height(18.dp))
    }

    tradeSide?.let { side ->
        TradeSetupDialog(
            symbol = symbol,
            suggestedSide = side,
            referencePrice = initialSignal?.entry ?: liveQuote?.last ?: candles.lastOrNull()?.close ?: 0.0,
            initialTakeProfit = initialSignal?.takeProfit,
            initialStopLoss = initialSignal?.stopLoss,
            onDismiss = { tradeSide = null }
        )
    }
}
