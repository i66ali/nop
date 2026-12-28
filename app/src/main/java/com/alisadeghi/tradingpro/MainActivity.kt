package com.alisadeghi.tradingpro

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var pendingSignalId by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        pendingSignalId = intent?.getStringExtra(EXTRA_SIGNAL_ID)
        setContent { AppRoot(externalSignalId = pendingSignalId, onExternalSignalHandled = { pendingSignalId = null }) }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingSignalId = intent.getStringExtra(EXTRA_SIGNAL_ID)
    }

    companion object { const val EXTRA_SIGNAL_ID = "open_signal_id" }
}

@Composable
fun AppRoot(externalSignalId: String? = null, onExternalSignalHandled: () -> Unit = {}) {
    var tab by remember { mutableStateOf(0) } // 0 چارت، 1 نمادها، 2 سیگنال‌ها، 3 پایش، 4 تنظیمات، 5 نوبیتکس، 6 اسکن بازار
    var selected by remember { mutableStateOf<SymbolInfo?>(null) }
    var selectedSignal by remember { mutableStateOf<SignalRecord?>(null) }
    LaunchedEffect(externalSignalId) {
        val signal = externalSignalId?.let { Prefs.signalById(it) }
        if (signal != null) {
            selected = signal.symbol
            selectedSignal = signal
            tab = 0
        }
        if (externalSignalId != null) onExternalSignalHandled()
    }
    MaterialTheme(colorScheme = darkColorScheme(primary = Green, background = Bg)) {
        Surface(Modifier.fillMaxSize(), color = Bg) {
            Column {
                Text(
                    "Ali Sadeghi Trading Pro",
                    color = White, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(14.dp)
                )
                if (selected != null && tab == 0) {
                    ChartScreen(
                        symbol = selected!!,
                        initialSignal = selectedSignal,
                        onBack = { selected = null; selectedSignal = null }
                    )
                } else {
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 10.dp)) {
                        when (tab) {
                            0 -> ChartTab(onPick = { selected = it })
                            1 -> SymbolsTab()
                            2 -> SignalHistoryTab(onPickSignal = { signal -> selected = signal.symbol; selectedSignal = signal; tab = 0 })
                            3 -> AlertsTab()
                            4 -> SettingsTab()
                            5 -> NobitexTab()
                            6 -> NobitexScannerTab(onPick = { selected = it; tab = 0 })
                        }
                    }
                    BottomBar(tab) { tab = it }
                }
            }
        }
    }
}

@Composable
fun BottomBar(current: Int, onChange: (Int) -> Unit) {
    val items = listOf("چارت", "نمادها", "سیگنال‌ها", "پایش", "تنظیمات", "نوبیتکس", "اسکن بازار")
    Row(Modifier.fillMaxWidth().background(Panel).padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        items.forEachIndexed { i, t ->
            Text(t, color = if (i == current) Green else Muted, fontSize = 10.sp,
                modifier = Modifier.clickable { onChange(i) }.padding(horizontal = 4.dp, vertical = 8.dp))
        }
    }
}

@Composable
fun ChartTab(onPick: (SymbolInfo) -> Unit) {
    val context = LocalContext.current
    var symbols by remember { mutableStateOf<List<SymbolInfo>>(emptyList()) }
    var quotes by remember { mutableStateOf<Map<String, MarketDataRepository.Quote>>(emptyMap()) }
    var loadError by remember { mutableStateOf("") }
    LaunchedEffect(Prefs.marketDataSource) {
        loadError = ""
        symbols = runCatching { MarketDataRepository.symbols(context) }
            .onFailure { loadError = it.message ?: "خطا در دریافت نمادها" }
            .getOrDefault(emptyList())
        while (true) {
            val current = symbols.filter { Prefs.isWatched(it.name) }
            val latest = mutableMapOf<String, MarketDataRepository.Quote>()
            current.forEach { item ->
                runCatching { MarketDataRepository.quote(item) }.getOrNull()?.let { latest[item.name] = it }
            }
            quotes = latest
            kotlinx.coroutines.delay(5000)
        }
    }
    SectionCard("واچ‌لیست من · ${if (Prefs.marketDataSource == "NOBITEX") "نوبیتکس" else "منبع فعلی"}") {
        if (symbols.isEmpty()) Text(if (loadError.isNotBlank()) loadError else "در حال بارگذاری نمادها…", color = Muted, fontSize = 12.sp)
        val watched = symbols.filter { Prefs.isWatched(it.name) }
        if (watched.isEmpty() && symbols.isNotEmpty()) Text("واچ‌لیست خالی است؛ از بخش نمادها یا اسکن بازار نماد اضافه کنید.", color = Muted, fontSize = 11.sp)
        watched.forEach { item ->
            val quote = quotes[item.name]
            Row(Modifier.fillMaxWidth().clickable { onPick(item) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(item.name, color = White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Text(item.description, color = Muted, fontSize = 10.sp)
                }
                if (quote != null) Text(Formats.price(quote.last, item.digits), color = Green, fontSize = 13.sp)
                else Text("بازکردن چارت  ›", color = Muted, fontSize = 10.sp)
            }
            HorizontalDivider(color = Panel2)
        }
    }
}

@Composable
fun SymbolsTab() {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var group by remember { mutableStateOf(AssetGroup.ALL) }
    var symbols by remember { mutableStateOf<List<SymbolInfo>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(Prefs.marketDataSource) {
        loading = true
        symbols = runCatching { MarketDataRepository.symbols(context) }.getOrDefault(emptyList())
        loading = false
    }

    OutlinedTextField(
        value = query, onValueChange = { query = it },
        label = { Text("جستجوی نماد (مثلاً EURUSD یا BTC)") },
        modifier = Modifier.fillMaxWidth(),
        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Green, unfocusedBorderColor = Color(0xFF2A2F3A))
    )
    Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(AssetGroup.ALL, AssetGroup.FOREX, AssetGroup.CRYPTO, AssetGroup.METALS, AssetGroup.INDEX, AssetGroup.COMMODITY).forEach { g ->
            Box(Modifier.clickable { group = g }
                .background(if (g == group) Green.copy(alpha = 0.2f) else Panel2, MaterialTheme.shapes.small)
                .padding(horizontal = 8.dp, vertical = 4.dp)) {
                Text(g.fa, color = if (g == group) Green else Muted, fontSize = 11.sp)
            }
        }
    }
    if (loading) Text("در حال دریافت کاتالوگ ${if (Prefs.marketDataSource == "NOBITEX") "نوبیتکس" else "منبع فعلی بازار"}…", color = Muted, fontSize = 11.sp)
    val filtered = symbols.filter {
        (group == AssetGroup.ALL || BiquoteRepository.groupOf(it) == group) &&
            (query.isBlank() || it.name.contains(query, true) || it.description.contains(query, true))
    }.take(200)
    Text("${filtered.size} نماد (از ${symbols.size})", color = Muted, fontSize = 10.sp)
    filtered.forEach { s ->
        val watched = Prefs.isWatched(s.name)
        var w by remember(s.name) { mutableStateOf(watched) }
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(s.name, color = White, fontSize = 13.sp)
                Text(s.type + (if (s.exchange.isNotBlank()) " · " + s.exchange else ""), color = Muted, fontSize = 9.sp)
            }
            Text(if (w) "★" else "☆", color = Amber, fontSize = 18.sp, modifier = Modifier.clickable {
                w = !w
                if (w) Prefs.addWatch(s.name) else Prefs.removeWatch(s.name)
            })
        }
    }
}

@Composable
fun AlertsTab() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var history by remember { mutableStateOf(Prefs.history(context)) }
    var permissionGranted by remember {
        mutableStateOf(android.os.Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED)
    }
    var notificationsEnabled by remember { mutableStateOf(Prefs.alertsEnabled && permissionGranted) }
    val permissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { granted ->
        permissionGranted = granted
        Prefs.alertsEnabled = granted
        notificationsEnabled = granted
        if (granted) {
            SignalNotifications.ensureChannels(context)
            if (Prefs.serviceEnabled) AlertService.start(context)
        }
    }
    SectionCard("فعال‌سازی صدور سیگنال") {
        SwitchRow("صدور اعلان و ثبت سیگنال", notificationsEnabled) {
            if (it && android.os.Build.VERSION.SDK_INT >= 33 && !permissionGranted) {
                permissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            } else {
                notificationsEnabled = it
                Prefs.alertsEnabled = it
                if (it) {
                    SignalNotifications.ensureChannels(context)
                    if (Prefs.serviceEnabled) AlertService.start(context)
                }
            }
        }
        Text(if (permissionGranted) "مجوز اعلان گوشی فعال است. برای اسکن خودکار هنگام بسته بودن برنامه، پایش پس‌زمینه را هم روشن کنید." else "برای نمایش هشدار روی موبایل، مجوز اعلان را فعال کنید.", color = Muted, fontSize = 10.sp)
    }
    SectionCard("پایش پس‌زمینه") {
        var svc by remember { mutableStateOf(Prefs.serviceEnabled) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("پایش در پس‌زمینه (سرویس)", color = White, fontSize = 12.sp, modifier = Modifier.weight(1f))
            Switch(checked = svc, onCheckedChange = {
                svc = it; Prefs.serviceEnabled = it
                if (it) AlertService.start(context) else AlertService.stop(context)
            })
        }
        var poll by remember { mutableStateOf(Prefs.pollSeconds.toString()) }
        OutlinedTextField(value = poll, onValueChange = { poll = it.filter { c -> c.isDigit() } },
            label = { Text("فاصله اسکن (ثانیه)") }, modifier = Modifier.fillMaxWidth())
        TextButton(onClick = { Prefs.pollSeconds = (poll.toIntOrNull() ?: 60).coerceIn(20, 600); poll = Prefs.pollSeconds.toString() }) {
            Text("ذخیره فاصله اسکن", color = Green)
        }
        Button(onClick = {
            scope.launch {
                runCatching {
                    AlertsEngine.scanTopMarkets(context, Prefs.scannerQuoteCurrency, listOf("5m", "15m", "1h"), Prefs.indicator)
                }
                history = Prefs.history(context)
            }
        }, colors = ButtonDefaults.buttonColors(containerColor = Green)) { Text("اسکن دستی ۱۰۰ نماد برتر") }
    }
    SectionCard("تلگرام (اختیاری)") {
        var token by remember { mutableStateOf(Prefs.telegramToken) }
        var chat by remember { mutableStateOf(Prefs.telegramChat) }
        var status by remember { mutableStateOf("") }
        OutlinedTextField(value = token, onValueChange = { token = it }, label = { Text("Bot Token") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = chat, onValueChange = { chat = it }, label = { Text("Chat ID") }, modifier = Modifier.fillMaxWidth())
        Row {
            TextButton(onClick = {
                Prefs.telegramToken = token; Prefs.telegramChat = chat
                status = if (SignalNotifications.sendTelegram(token, chat, "✅ اتصال Trading Pro تست شد"))
                    "ارسال موفق" else "ارسال ناموفق"
            }) { Text("فعالسازی + تست", color = Green) }
            Text(status, color = Muted, fontSize = 11.sp, modifier = Modifier.align(Alignment.CenterVertically))
        }
    }
    SectionCard("تاریخچه سیگنال‌ها") {
        if (history.isEmpty()) Text("هنوز سیگنالی ثبت نشده", color = Muted, fontSize = 11.sp)
        history.forEach { Text(it, color = Muted, fontSize = 10.sp) }
        TextButton(onClick = { Prefs.clearHistory(); history = emptyList() }) { Text("پاک کردن تاریخچه", color = Red) }
    }
}


@Composable
fun SignalHistoryTab(onPickSignal: (SignalRecord) -> Unit = {}) {
    val context = LocalContext.current
    var signals by remember { mutableStateOf(Prefs.signals()) }
    var history by remember { mutableStateOf(Prefs.history(context)) }
    SectionCard("سیگنال‌های صادرشده · ${signals.size}") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("اسکن فقط روی ۱۰۰ نماد برتر نوبیتکس · ${if (Prefs.scannerQuoteCurrency == "rls") "بازار ریالی" else "بازار USDT"}", color = Muted, modifier = Modifier.weight(1f), fontSize = 10.sp)
            TextButton(onClick = { signals = Prefs.signals(); history = Prefs.history(context) }) { Text("بروزرسانی", color = Green) }
        }
        if (signals.isEmpty()) Text("هنوز سیگنال جدیدی ثبت نشده است. اعلان و پایش پس‌زمینه را فعال کنید.", color = Muted, fontSize = 12.sp)
        signals.forEach { signal ->
            Card(
                colors = CardDefaults.cardColors(containerColor = Panel2),
                modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp).clickable { onPickSignal(signal) }
            ) {
                Column(Modifier.padding(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (signal.side == "BUY") "▲ BUY" else "▼ SELL", color = if (signal.side == "BUY") Green else Red, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Spacer(Modifier.width(10.dp))
                        Text(signal.symbol.name, color = White, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text("${signal.timeframe} · ${signal.confidence}%", color = Muted, fontSize = 10.sp)
                    }
                    Spacer(Modifier.height(5.dp))
                    Text("ورود: ${Formats.price(signal.entry, signal.symbol.digits)}    حدضرر: ${Formats.price(signal.stopLoss, signal.symbol.digits)}    حدسود: ${Formats.price(signal.takeProfit, signal.symbol.digits)}", color = White, fontSize = 10.sp)
                    Text("برای مشاهده نمودار و انتخاب اجرای معامله لمس کنید  ›", color = Blue, fontSize = 10.sp, modifier = Modifier.padding(top = 5.dp))
                }
            }
        }
    }
    SectionCard("توضیح درصد اطمینان") {
        Text("این درصد، امتیاز تطابق فنی بر اساس روند EMA، وضعیت MACD، محدوده RSI و حجم است؛ احتمال آماری برد یا تضمین موفقیت معامله نیست.", color = Muted, fontSize = 11.sp)
        TextButton(onClick = { Prefs.clearSignals(); Prefs.clearHistory(); signals = emptyList(); history = emptyList() }) {
            Text("پاک کردن تاریخچه سیگنال‌ها", color = Red)
        }
    }
    if (signals.isEmpty() && history.isNotEmpty()) {
        SectionCard("سوابق قدیمی") { history.take(30).forEach { Text(it, color = Muted, fontSize = 10.sp) } }
    }
}

@Composable
fun NobitexScannerTab(onPick: (SymbolInfo) -> Unit) {
    val scope = rememberCoroutineScope()
    var quoteCurrency by remember { mutableStateOf(Prefs.scannerQuoteCurrency) }
    var markets by remember { mutableStateOf<List<NobitexRepository.Market>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var loadedAt by remember { mutableStateOf("") }

    fun scan() {
        loading = true
        error = ""
        scope.launch {
            val result = runCatching { NobitexRepository.scanByVolume(quoteCurrency, 100, true) }
            result.onSuccess {
                markets = it
                loadedAt = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())
            }.onFailure { error = it.message ?: "خطا در اسکن بازار نوبیتکس" }
            loading = false
        }
    }

    LaunchedEffect(quoteCurrency) { scan() }
    SectionCard("اسکن نمادهای نوبیتکس") {
        Text("۱۰۰ بازار فعال برتر نوبیتکس بر اساس ارزش معاملات ۲۴ ساعته. بازارهای USDT و ریالی جداگانه رتبه‌بندی می‌شوند و موتور سیگنال فقط همین فهرست ۱۰۰تایی را اسکن می‌کند.", color = Muted, fontSize = 10.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = quoteCurrency == "usdt", onClick = { quoteCurrency = "usdt"; Prefs.scannerQuoteCurrency = "usdt" }, label = { Text("بازار تتر (USDT)") })
            FilterChip(selected = quoteCurrency == "rls", onClick = { quoteCurrency = "rls"; Prefs.scannerQuoteCurrency = "rls" }, label = { Text("بازار ریالی (IRT)") })
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${markets.size} از ۱۰۰ بازار · آخرین بروزرسانی: ${loadedAt.ifBlank { "—" }}", color = Muted, fontSize = 10.sp, modifier = Modifier.weight(1f))
            Button(enabled = !loading, onClick = { scan() }) { Text(if (loading) "در حال اسکن…" else "اسکن مجدد") }
        }
        if (error.isNotBlank()) Text(error, color = Red, fontSize = 11.sp)
        if (markets.isEmpty() && !loading && error.isBlank()) Text("برای شروع، اسکن بازار را اجرا کنید.", color = Muted, fontSize = 11.sp)
        markets.forEachIndexed { index, market ->
            val symbol = market.symbol
            Column(Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
                Row(Modifier.fillMaxWidth().clickable { onPick(symbol) }, verticalAlignment = Alignment.CenterVertically) {
                    Text("${index + 1}.", color = Amber, fontSize = 11.sp, modifier = Modifier.width(26.dp))
                    Column(Modifier.weight(1f)) {
                        Text(symbol.name, color = White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text("حجم: ${Formats.num(market.volumeBase24h, 3)} ${symbol.baseCurrency.uppercase()}", color = Muted, fontSize = 9.sp)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("${Formats.num(market.turnover24h, if (quoteCurrency == "rls") 0 else 2)} ${if (quoteCurrency == "rls") "RLS" else "USDT"}", color = Green, fontSize = 11.sp)
                        val chg = market.dayChangePercent
                        Text("${if (chg > 0) "+" else ""}${Formats.num(chg, 2)}%", color = if (chg >= 0) Green else Red, fontSize = 10.sp)
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { Prefs.addWatch(symbol.name) }) { Text("افزودن به واچ‌لیست ★", color = Amber, fontSize = 10.sp) }
                    TextButton(onClick = { onPick(symbol) }) { Text("بازکردن چارت", color = Blue, fontSize = 10.sp) }
                }
            }
            HorizontalDivider(color = Panel2)
        }
        Text("برای نمایش نمادهای نوبیتکس در واچ‌لیست اصلی، منبع بازار را در تنظیمات روی نوبیتکس انتخاب کنید.", color = Muted, fontSize = 10.sp)
        Text("نکته: حجم بالا به‌تنهایی سیگنال خرید یا فروش نیست؛ فقط برای پیدا کردن بازارهای نقدشونده‌تر استفاده می‌شود.", color = Muted, fontSize = 10.sp)
    }
}

@Composable
fun NobitexTab() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val saved = remember { SecureSecrets.load(context) }
    var apiKey by remember { mutableStateOf(saved?.first ?: "") }
    var privateKey by remember { mutableStateOf(saved?.second ?: "") }
    var status by remember { mutableStateOf("کلیدها را وارد و ذخیره کنید.") }
    var busy by remember { mutableStateOf(false) }
    var walletsText by remember { mutableStateOf("") }
    var market by remember { mutableStateOf("spot") }
    var side by remember { mutableStateOf("buy") }
    var baseCurrency by remember { mutableStateOf("btc") }
    var quoteCurrency by remember { mutableStateOf(Prefs.scannerQuoteCurrency) }
    var amount by remember { mutableStateOf("") }
    var price by remember { mutableStateOf("") }
    var leverage by remember { mutableStateOf("2") }
    var confirmOrder by remember { mutableStateOf(false) }

    SectionCard("اتصال امن به نوبیتکس") {
        Text("کلید خصوصی در حافظه رمزگذاری‌شده Android Keystore ذخیره می‌شود. کلید را در چت ارسال نکنید.", color = Muted, fontSize = 10.sp)
        OutlinedTextField(value = apiKey, onValueChange = { apiKey = it }, label = { Text("API Key عمومی") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = privateKey, onValueChange = { privateKey = it }, label = { Text("Private Key / Secret (Ed25519)") },
            visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                runCatching { require(apiKey.isNotBlank() && privateKey.isNotBlank()); SecureSecrets.save(context, apiKey.trim(), privateKey.trim()); status = "کلیدها به‌صورت رمزگذاری‌شده ذخیره شدند." }
                    .onFailure { status = "خطا: ${it.message}" }
            }, colors = ButtonDefaults.buttonColors(containerColor = Green), modifier = Modifier.weight(1f)) { Text("ذخیره کلیدها", color = Color.Black) }
            OutlinedButton(onClick = {
                SecureSecrets.clear(context); apiKey = ""; privateKey = ""; status = "کلیدها از گوشی پاک شدند."
            }, modifier = Modifier.weight(1f)) { Text("حذف کلیدها") }
        }
        Button(enabled = !busy, onClick = {
            busy = true
            scope.launch {
                status = runCatching { NobitexRepository.testConnection(context) }.fold({ it }, { "اتصال ناموفق: ${it.message}" })
                busy = false
            }
        }, modifier = Modifier.fillMaxWidth()) { Text(if (busy) "در حال اتصال…" else "آزمایش اتصال") }
        Text(status, color = Muted, fontSize = 11.sp)
    }

    SectionCard("موجودی کیف‌پول") {
        Button(enabled = !busy, onClick = {
            busy = true
            scope.launch {
                walletsText = runCatching { NobitexRepository.wallets(context).toString(2) }.getOrElse { "خطا: ${it.message}" }
                busy = false
            }
        }) { Text("دریافت اطلاعات کیف‌پول") }
        if (walletsText.isNotBlank()) Text(walletsText, color = White, fontSize = 10.sp)
    }

    SectionCard("ثبت سفارش دستی") {
        Text("معامله فقط پس از تأیید صریح شما ارسال می‌شود. سفارش‌ها از نوع Limit هستند.", color = Muted, fontSize = 10.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = market == "spot", onClick = { market = "spot" }, label = { Text("اسپات") })
            FilterChip(selected = market == "margin", onClick = { market = "margin" }, label = { Text("تعهدی") })
            FilterChip(selected = side == "buy", onClick = { side = "buy" }, label = { Text("خرید") })
            FilterChip(selected = side == "sell", onClick = { side = "sell" }, label = { Text("فروش") })
        }
        OutlinedTextField(value = baseCurrency, onValueChange = { baseCurrency = it.lowercase().filter(Char::isLetter) }, label = { Text("ارز پایه (مثلاً btc)") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = quoteCurrency, onValueChange = { quoteCurrency = it.lowercase().filter(Char::isLetter) }, label = { Text("ارز مظنه (مثلاً usdt یا rls)") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = amount, onValueChange = { amount = it }, label = { Text("مقدار دارایی") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = price, onValueChange = { price = it }, label = { Text("قیمت واحد") }, modifier = Modifier.fillMaxWidth())
        if (market == "margin") OutlinedTextField(value = leverage, onValueChange = { leverage = it }, label = { Text("اهرم (طبق محدودیت حساب)") }, modifier = Modifier.fillMaxWidth())
        Button(enabled = !busy, onClick = { confirmOrder = true }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Green)) {
            Text("بررسی و ثبت سفارش", color = Color.Black)
        }
        if (confirmOrder) AlertDialog(
            onDismissRequest = { confirmOrder = false },
            title = { Text("تأیید نهایی سفارش") },
            text = { Text("${if (market == "spot") "اسپات" else "تعهدی"} | ${if (side == "buy") "خرید" else "فروش"} | $baseCurrency/$quoteCurrency\nمقدار: $amount\nقیمت: $price${if (market == "margin") "\nاهرم: $leverage" else ""}\n\nبا تأیید، درخواست واقعی به نوبیتکس ارسال می‌شود.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmOrder = false; busy = true
                    scope.launch {
                        status = runCatching {
                            val result = if (market == "spot")
                                NobitexRepository.spotOrder(context, side, baseCurrency, quoteCurrency, amount, price)
                            else NobitexRepository.marginOrder(context, side, baseCurrency, quoteCurrency, amount, price, leverage)
                            "پاسخ نوبیتکس: " + result.toString(2)
                        }.getOrElse { "ثبت سفارش ناموفق: ${it.message}" }
                        busy = false
                    }
                }) { Text("تأیید و ارسال", color = Red) }
            },
            dismissButton = { TextButton(onClick = { confirmOrder = false }) { Text("انصراف") } }
        )
        Text(status, color = Muted, fontSize = 10.sp)
    }
}

@Composable
fun SettingsTab(onSave: (IndicatorSettings) -> Unit = {}) {
    var s by remember { mutableStateOf(Prefs.indicator) }
    var source by remember { mutableStateOf(Prefs.marketDataSource) }
    SectionCard("منبع اطلاعات بازار") {
        Text("منبع انتخاب‌شده برای فهرست نمادها، واچ‌لیست، چارت، قیمت زنده و پایش سیگنال‌ها.", color = Muted, fontSize = 10.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = source == "BIQUOTE", onClick = { source = "BIQUOTE"; Prefs.marketDataSource = source }, label = { Text("منبع فعلی") })
            FilterChip(selected = source == "NOBITEX", onClick = { source = "NOBITEX"; Prefs.marketDataSource = source }, label = { Text("نوبیتکس") })
        }
        Text(if (source == "NOBITEX") "نمادها و کندل‌ها مستقیماً از نوبیتکس دریافت می‌شوند. برای معامله، API Key را جداگانه در بخش نوبیتکس ثبت کنید."
            else "اطلاعات چارت و واچ‌لیست از منبع قبلی نرم‌افزار (biquote.io) دریافت می‌شود.", color = Muted, fontSize = 10.sp)
        Text("در هر دو حالت، موتور تولید سیگنال فقط ۱۰۰ بازار برتر نوبیتکس را اسکن می‌کند و از واچ‌لیست استفاده نمی‌کند.", color = Muted, fontSize = 10.sp)
    }
    SectionCard("فیلتر سیگنال‌ها") {
        var confidence by remember { mutableStateOf(Prefs.minSignalConfidence.toString()) }
        OutlinedTextField(value = confidence, onValueChange = { confidence = it.filter(Char::isDigit).take(3) },
            label = { Text("حداقل درصد اطمینان فنی (۰ تا ۱۰۰)") }, modifier = Modifier.fillMaxWidth())
        Text("سیگنال‌هایی که امتیاز تطابق فنی آن‌ها کمتر از این مقدار باشد صادر نمی‌شوند.", color = Muted, fontSize = 10.sp)
        TextButton(onClick = { Prefs.minSignalConfidence = (confidence.toIntOrNull() ?: 60).coerceIn(0,100); confidence = Prefs.minSignalConfidence.toString() }) {
            Text("ذخیره حداقل اطمینان", color = Green)
        }
    }
    SectionCard("اندیکاتور روی چارت") {
        Text("نمایش UT Bot از خود صفحه چارت قابل روشن/خاموش کردن است و به‌صورت پیش‌فرض فعال می‌باشد.", color = Muted, fontSize = 10.sp)
        NumberRow("حساسیت خرید", s.aBuy) { s = s.copy(aBuy = it) }
        NumberRow("دوره ATR خرید", s.cBuy.toDouble()) { s = s.copy(cBuy = it.toInt()) }
        NumberRow("حساسیت فروش", s.aSell) { s = s.copy(aSell = it) }
        NumberRow("دوره ATR فروش", s.cSell.toDouble()) { s = s.copy(cSell = it.toInt()) }
        SwitchRow("کندل‌های LinReg", s.linReg) { s = s.copy(linReg = it) }
        NumberRow("طول رگرسیون", s.linregLength.toDouble()) { s = s.copy(linregLength = it.toInt()) }
        NumberRow("هموارسازی سیگنال", s.signalLength.toDouble()) { s = s.copy(signalLength = it.toInt()) }
        SwitchRow("سیگنال SMA (در غیر این صورت EMA)", s.smaSignal) { s = s.copy(smaSignal = it) }
        SwitchRow("زون‌های Longevity", s.showZones) { s = s.copy(showZones = it) }
        NumberRow("طول Longevity", s.longevityLength.toDouble()) { s = s.copy(longevityLength = it.toInt()) }
        SwitchRow("خطوط حمایت و مقاومت", s.showSR) { s = s.copy(showSR = it) }
        SwitchRow("پنل داشبورد", s.showDashboard) { s = s.copy(showDashboard = it) }
    }
    SectionCard("اندیکاتورهای پنل") {
        NumberRow("MACD Fast", s.macdFast.toDouble()) { s = s.copy(macdFast = it.toInt()) }
        NumberRow("MACD Slow", s.macdSlow.toDouble()) { s = s.copy(macdSlow = it.toInt()) }
        NumberRow("MACD Signal", s.macdSignal.toDouble()) { s = s.copy(macdSignal = it.toInt()) }
        NumberRow("Stoch Length", s.stochLength.toDouble()) { s = s.copy(stochLength = it.toInt()) }
        NumberRow("RSI Length", s.rsiLength.toDouble()) { s = s.copy(rsiLength = it.toInt()) }
    }
    Button(
        onClick = { Prefs.indicator = s; onSave(s) },
        colors = ButtonDefaults.buttonColors(containerColor = Green),
        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp)
    ) { Text("ذخیره تنظیمات", color = Color.Black) }
}

@Composable
fun SectionCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = Panel), modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Column(Modifier.padding(12.dp)) {
            Text(title, color = White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            content()
        }
    }
}

@Composable
fun SwitchRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = White, fontSize = 12.sp, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
fun NumberRow(title: String, value: Double, onChange: (Double) -> Unit) {
    var txt by remember(value) { mutableStateOf(value.toString()) }
    OutlinedTextField(
        value = txt, onValueChange = { v -> txt = v; v.toDoubleOrNull()?.let(onChange) },
        label = { Text(title) }, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        textStyle = LocalTextStyle.current.copy(fontSize = 12.sp, color = White)
    )
}
