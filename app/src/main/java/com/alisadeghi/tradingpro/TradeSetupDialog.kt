package com.alisadeghi.tradingpro

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun TradeSetupDialog(
    symbol: SymbolInfo,
    suggestedSide: String,
    referencePrice: Double,
    initialTakeProfit: Double? = null,
    initialStopLoss: Double? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var side by remember { mutableStateOf(suggestedSide) }
    var execution by remember { mutableStateOf("market") }
    var amount by remember { mutableStateOf("") }
    var entry by remember(referencePrice) {
        mutableStateOf(if (referencePrice > 0 && referencePrice.isFinite()) String.format(Locale.US, "%." + symbol.digits + "f", referencePrice) else "")
    }
    var takeProfit by remember(suggestedSide, initialTakeProfit) {
        mutableStateOf(initialTakeProfit?.takeIf { it > 0.0 && it.isFinite() }?.let { String.format(Locale.US, "%." + symbol.digits + "f", it) } ?: "")
    }
    var stopLoss by remember(suggestedSide, initialStopLoss) {
        mutableStateOf(initialStopLoss?.takeIf { it > 0.0 && it.isFinite() }?.let { String.format(Locale.US, "%." + symbol.digits + "f", it) } ?: "")
    }
    var confirm by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    val hasCredentials = remember { runCatching { SecureSecrets.load(context) != null }.getOrDefault(false) }
    val connected = symbol.marketSymbol.isNotBlank() && hasCredentials
    val valid = amount.toBigDecimalOrNull()?.signum() == 1 &&
        entry.toBigDecimalOrNull()?.signum() == 1 &&
        takeProfit.toBigDecimalOrNull()?.signum() == 1 &&
        stopLoss.toBigDecimalOrNull()?.signum() == 1

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("تنظیم معامله ${symbol.name}") },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
                Text("نوع معامله: اسپات نوبیتکس", color = Muted, fontSize = 10.sp)
                Text("جهت معامله", color = Muted, fontSize = 11.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = side == "buy", onClick = { side = "buy" }, label = { Text("BUY / خرید") })
                    FilterChip(selected = side == "sell", onClick = { side = "sell" }, label = { Text("SELL / فروش") })
                }
                Text("نوع ورود", color = Muted, fontSize = 11.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = execution == "market", onClick = { execution = "market" }, label = { Text("Market") })
                    FilterChip(selected = execution == "limit", onClick = { execution = "limit" }, label = { Text("Limit") })
                }
                OutlinedTextField(value = amount, onValueChange = { amount = it }, label = { Text("مقدار دارایی پایه") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                OutlinedTextField(value = entry, onValueChange = { entry = it }, label = { Text(if (execution == "limit") "قیمت سفارش Limit" else "قیمت مرجع برای کنترل TP/SL") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                OutlinedTextField(value = takeProfit, onValueChange = { takeProfit = it }, label = { Text("Take Profit / حدسود") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                OutlinedTextField(value = stopLoss, onValueChange = { stopLoss = it }, label = { Text("Stop Loss / حدضرر") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                Spacer(Modifier.height(6.dp))
                Text(
                    if (execution == "market")
                        "ورود با قیمت لحظه‌ای بازار انجام می‌شود؛ قیمت درج‌شده فقط برای کنترل منطقی حدسود و حدضرر است. پس از پرشدن ورود، OCO برای مقدار پرشده درخواست می‌شود."
                    else
                        "ورود فقط در قیمت Limit تعیین‌شده انجام می‌شود. تا زمانی که سفارش پر نشود، پوزیشن و سفارش OCO حدسود/حدضرر ایجاد نمی‌شود؛ اگر سفارش جزئی پر شود، OCO فقط برای مقدار پرشده ثبت خواهد شد.",
                    color = Muted, fontSize = 10.sp
                )
                if (!connected) Text("برای ارسال معامله واقعی، نماد باید از بازار نوبیتکس انتخاب شده باشد و API Key و کلید خصوصی را در بخش نوبیتکس ذخیره کنید.", color = Red, fontSize = 10.sp)
                if (status.isNotBlank()) Text(status, color = if (status.contains("ناموفق") || status.startsWith("خطا") || status.contains("خارج از پوشش") || status.contains("پر نشده")) Red else Green, fontSize = 11.sp)
            }
        },
        confirmButton = {
            Button(enabled = connected && valid && !busy, onClick = { confirm = true }) {
                Text(if (busy) "در حال ارسال…" else "بررسی و تأیید سفارش")
            }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("بستن") } }
    )

    if (confirm) {
        AlertDialog(
            onDismissRequest = { if (!busy) confirm = false },
            title = { Text("تأیید نهایی معامله") },
            text = { Text("اسپات | ${side.uppercase()} ${symbol.name}\nمقدار: $amount\nقیمت ${if (execution == "market") "مرجع" else "Limit"}: $entry\nحدسود: $takeProfit\nحدضرر: $stopLoss\n\nبا تأیید، سفارش ${if (execution == "market") "Market" else "Limit"} واقعی به نوبیتکس ارسال می‌شود.") },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    confirm = false
                    busy = true
                    status = "در حال ارسال سفارش…"
                    scope.launch {
                        status = runCatching {
                            NobitexRepository.executeSignalTrade(
                                context = context,
                                side = side,
                                base = symbol.baseCurrency,
                                quote = symbol.quoteCurrency,
                                amount = amount.trim(),
                                entryReference = entry.trim(),
                                takeProfit = takeProfit.trim(),
                                stopLoss = stopLoss.trim(),
                                execution = execution
                            )
                        }.fold(
                            onSuccess = { it },
                            onFailure = { "ثبت سفارش ناموفق: ${it.message}" }
                        )
                        busy = false
                    }
                }) { Text("ارسال سفارش واقعی", color = Red) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("انصراف") } }
        )
    }
}
