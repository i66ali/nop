package com.alisadeghi.tradingpro

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

private data class PriceRange(val low: Double, val high: Double)

private fun chartPriceRange(
    candles: List<MarketCandle>, result: IndicatorResult?, start: Int, visible: Int,
    showLinReg: Boolean, showZones: Boolean, showSR: Boolean, showTrails: Boolean,
    signal: SignalRecord? = null
): PriceRange {
    if (candles.isEmpty()) return PriceRange(0.0, 1.0)
    val end = (start + visible).coerceAtMost(candles.size)
    val view = candles.subList(start.coerceAtLeast(0), end)
    var lo = view.minOf { it.low }
    var hi = view.maxOf { it.high }
    result?.let { r ->
        if (showLinReg) {
            for (i in start until min(end, r.linregCandles.size)) {
                r.linregCandles[i]?.let { lo = min(lo, it.low); hi = max(hi, it.high) }
                r.signalLine.getOrNull(i)?.let { if (it.isFinite()) { lo = min(lo, it); hi = max(hi, it) } }
            }
        }
        if (showTrails) {
            for (i in start until min(end, r.buyTrail.size)) {
                val b = r.buyTrail[i]; val s = r.sellTrail[i]
                if (b.isFinite()) { lo = min(lo, b); hi = max(hi, b) }
                if (s.isFinite()) { lo = min(lo, s); hi = max(hi, s) }
            }
        }
        if (showSR) r.srLevels.forEach { (_, p) ->
            if (p in lo..hi * 1.3 || p in lo * 0.7..hi) { lo = min(lo, p); hi = max(hi, p) }
        }
        if (showZones) (r.zonesUpper + r.zonesLower).forEach { (idx, a, b) ->
            if (idx >= start && idx < end) { lo = min(lo, min(a, b)); hi = max(hi, max(a, b)) }
        }
    }
    signal?.let { sig ->
        lo = min(lo, min(sig.entry, min(sig.stopLoss, sig.takeProfit)))
        hi = max(hi, max(sig.entry, max(sig.stopLoss, sig.takeProfit)))
    }
    if (!lo.isFinite() || !hi.isFinite() || hi <= lo) {
        val center = view.lastOrNull()?.close ?: 1.0
        return PriceRange(center * 0.99, center * 1.01)
    }
    val pad = (hi - lo) * 0.06
    return PriceRange(lo - pad, hi + pad)
}

/**
 * نمودار کندلی لمسی: زوم دو انگشتی، جابه‌جایی افقی، اسکرول محور قیمت،
 * نمایش UT Bot، سطوح سیگنال و خطوط افقی/عمودی دلخواه.
 */
@Composable
fun PriceChart(
    candles: List<MarketCandle>,
    result: IndicatorResult?,
    settings: IndicatorSettings,
    digits: Int,
    showLinReg: Boolean,
    showZones: Boolean,
    showSR: Boolean,
    showTrails: Boolean,
    showMarkers: Boolean,
    showVolume: Boolean = true,
    livePrice: Double? = null,
    zoom: Float = 1f,
    panBars: Float = 0f,
    priceScale: Float = 1f,
    pricePan: Float = 0f,
    onViewportChange: (Float, Float, Float, Float) -> Unit = { _, _, _, _ -> },
    drawings: List<ChartDrawing> = emptyList(),
    signal: SignalRecord? = null,
    drawMode: String? = null,
    modifier: Modifier = Modifier,
    onTap: (Int?) -> Unit = {},
    onDrawAt: (Int, Double) -> Unit = { _, _ -> }
) {
    val density = LocalDensity.current
    val axisWidth = 78.dp
    val textPaint = remember(density) {
        android.graphics.Paint().apply {
            color = android.graphics.Color.parseColor("#8B93A5")
            textSize = with(density) { 9.dp.toPx() }
            isAntiAlias = true
            textAlign = android.graphics.Paint.Align.LEFT
        }
    }
    val axisPricePaint = remember(density) {
        android.graphics.Paint().apply {
            color = android.graphics.Color.WHITE
            textSize = with(density) { 10.dp.toPx() }
            isAntiAlias = true
            isFakeBoldText = true
            textAlign = android.graphics.Paint.Align.LEFT
        }
    }
    val changePaint = remember(density) {
        android.graphics.Paint().apply {
            textSize = with(density) { 8.dp.toPx() }
            isAntiAlias = true
            textAlign = android.graphics.Paint.Align.LEFT
        }
    }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(candles, result, zoom, panBars, priceScale, pricePan, drawMode, signal, showVolume, showLinReg, showZones, showSR, showTrails) {
                detectTapGestures { point ->
                    if (candles.isEmpty()) return@detectTapGestures
                    val axisPx = axisWidth.toPx()
                    val plotWidth = (size.width - axisPx).coerceAtLeast(1f)
                    val upper = min(candles.size, 240).coerceAtLeast(1)
                    val visible = (90f / zoom.coerceIn(0.45f, 4.5f)).toInt().coerceIn(min(20, upper), upper)
                    val start = (candles.size - visible - panBars.toInt()).coerceIn(0, candles.size - visible)
                    if (point.x !in 0f..plotWidth) return@detectTapGestures
                    val barWidth = plotWidth / visible
                    val idx = (start + (point.x / barWidth).toInt()).coerceIn(start, start + visible - 1)
                    val plotHeight = size.height * if (showVolume) 0.78f else 0.93f
                    if (drawMode != null && point.y > plotHeight) return@detectTapGestures
                    val base = chartPriceRange(candles, result, start, visible, showLinReg, showZones, showSR, showTrails, signal)
                    val center = (base.low + base.high) / 2.0 + pricePan
                    val range = ((base.high - base.low) * priceScale.coerceIn(0.45f, 4.0f)).coerceAtLeast(1e-10)
                    val low = center - range / 2.0
                    val high = center + range / 2.0
                    val price = high - (point.y / plotHeight.coerceAtLeast(1f)) * range
                    if (drawMode != null) onDrawAt(idx, price) else onTap(idx)
                }
            }
            .pointerInput(candles, result, zoom, panBars, priceScale, pricePan, signal, showVolume, showLinReg, showZones, showSR, showTrails) {
                detectTransformGestures { centroid, pan, zoomChange, _ ->
                    val axisPx = axisWidth.toPx()
                    val plotWidth = (size.width - axisPx).coerceAtLeast(1f)
                    if (candles.size < 2) return@detectTransformGestures
                    val upper = min(candles.size, 240).coerceAtLeast(1)
                    val visible = (90f / zoom.coerceIn(0.45f, 4.5f)).toInt().coerceIn(min(20, upper), upper)
                    val barWidth = plotWidth / visible.coerceAtLeast(1)
                    val base = chartPriceRange(candles, result, 0, candles.size.coerceAtLeast(1), showLinReg, showZones, showSR, showTrails, signal)
                    val currentRange = (base.high - base.low) * priceScale.coerceIn(0.45f, 4f)
                    if (centroid.x >= plotWidth) {
                        val panPrice = pricePan + (pan.y / size.height.coerceAtLeast(1).toFloat()) * currentRange
                        onViewportChange(zoom, panBars, priceScale, panPrice.toFloat())
                    } else {
                        val newZoom = (zoom * zoomChange).coerceIn(0.45f, 4.5f)
                        val newPan = (panBars + pan.x / barWidth.coerceAtLeast(1f)).coerceAtLeast(0f)
                        val newPricePan = pricePan - (pan.y / size.height.coerceAtLeast(1).toFloat()) * currentRange * 0.15f
                        onViewportChange(newZoom, newPan, priceScale, newPricePan.toFloat())
                    }
                }
            }
    ) {
        if (candles.isEmpty()) return@Canvas
        val axisPx = axisWidth.toPx()
        val plotWidth = (size.width - axisPx).coerceAtLeast(1f)
        val upper = min(candles.size, 240).coerceAtLeast(1)
        val visible = (90f / zoom.coerceIn(0.45f, 4.5f)).toInt().coerceIn(min(20, upper), upper)
        val start = (candles.size - visible - panBars.toInt()).coerceIn(0, candles.size - visible)
        val view = candles.subList(start, start + visible)
        val plotHeight = size.height * if (showVolume) 0.78f else 0.93f
        val base = chartPriceRange(candles, result, start, visible, showLinReg, showZones, showSR, showTrails, signal)
        val center = (base.low + base.high) / 2.0 + pricePan
        val range = ((base.high - base.low) * priceScale.coerceIn(0.45f, 4f)).coerceAtLeast(1e-10)
        val lo = center - range / 2.0
        val hi = center + range / 2.0
        fun yOf(price: Double): Float = (plotHeight - ((price - lo) / range * plotHeight)).toFloat()
        val barWidth = plotWidth / visible
        val bodyWidth = (barWidth * 0.62f).coerceAtLeast(1f)
        fun xOf(index: Int): Float = ((index - start) + 0.5f) * barWidth

        // Background, horizontal grid and right-side scrolling price scale
        val grid = Color(0xFF293143)
        for (tick in 0..6) {
            val p = lo + range * tick / 6.0
            val y = yOf(p)
            drawLine(grid, Offset(0f, y), Offset(plotWidth, y), 1f)
            drawIntoCanvas { it.nativeCanvas.drawText(Formats.price(p, digits), plotWidth + 5.dp.toPx(), y + 3.dp.toPx(), textPaint) }
        }
        drawLine(Color(0xFF3B4355), Offset(plotWidth, 0f), Offset(plotWidth, size.height), 1f)

        // Longevity zones
        result?.let { r ->
            if (showZones) {
                fun drawZone(z: Triple<Int, Double, Double>, color: Color) {
                    if (z.first < start || z.first >= start + visible) return
                    val x1 = xOf(z.first) - barWidth / 2f
                    drawLine(color, Offset(x1, yOf(z.second)), Offset(plotWidth, yOf(z.second)), 7.dp.toPx())
                    drawLine(color, Offset(x1, yOf(z.third)), Offset(plotWidth, yOf(z.third)), 7.dp.toPx())
                }
                r.zonesUpper.forEach { drawZone(it, Color(0x44EF4444)) }
                r.zonesLower.forEach { drawZone(it, Color(0x4422C55E)) }
            }
            if (showSR) r.srLevels.forEach { (label, price) ->
                if (price > lo && price < hi) {
                    val y = yOf(price)
                    drawLine(Color(0x665A94FF), Offset(0f, y), Offset(plotWidth, y), 1.dp.toPx())
                    drawIntoCanvas { it.nativeCanvas.drawText(label, 3.dp.toPx(), y - 3.dp.toPx(), textPaint) }
                }
            }
        }

        // Candlesticks and LinReg overlay
        view.forEachIndexed { vi, candle ->
            val index = start + vi
            val x = xOf(index)
            val up = candle.close >= candle.open
            val candleColor = if (up) Green else Red
            drawLine(candleColor, Offset(x, yOf(candle.high)), Offset(x, yOf(candle.low)), 1.6f)
            val top = yOf(max(candle.open, candle.close))
            val bottom = yOf(min(candle.open, candle.close))
            drawRect(candleColor, Offset(x - bodyWidth / 2f, top), androidx.compose.ui.geometry.Size(bodyWidth, max(bottom - top, 1f)))
            if (showLinReg) {
                result?.linregCandles?.getOrNull(index)?.let { lr ->
                    val color = if (lr.close >= lr.open) Color(0x8861E5A4) else Color(0x88FF7777)
                    val t = yOf(max(lr.open, lr.close)); val b = yOf(min(lr.open, lr.close))
                    drawRect(color, Offset(x - bodyWidth / 2f, t), androidx.compose.ui.geometry.Size(bodyWidth, max(b - t, 1f)))
                }
            }
        }

        // UT Bot trailing stop lines and signal labels
        result?.let { r ->
            fun drawLineArray(values: DoubleArray, color: Color, stroke: Float) {
                val path = Path()
                var started = false
                for (i in start until min(start + visible, values.size)) {
                    val value = values[i]
                    if (!value.isFinite()) { started = false; continue }
                    val p = Offset(xOf(i), yOf(value))
                    if (!started) { path.moveTo(p.x, p.y); started = true } else path.lineTo(p.x, p.y)
                }
                drawPath(path, color, style = Stroke(stroke))
            }
            if (showTrails) {
                drawLineArray(r.buyTrail, Color(0xFF32D583), 2f)
                drawLineArray(r.sellTrail, Color(0xFFFF6464), 2f)
            }
            if (showMarkers) {
                val markerPaint = android.graphics.Paint(textPaint).apply {
                    color = android.graphics.Color.WHITE
                    textSize = 9.dp.toPx()
                    textAlign = android.graphics.Paint.Align.CENTER
                    isFakeBoldText = true
                }
                r.buyMarkers.filter { it in start until start + visible && it < candles.size }.forEach { i ->
                    drawIntoCanvas { it.nativeCanvas.drawText("▲ BUY", xOf(i), (yOf(candles[i].low) + 13.dp.toPx()).coerceAtMost(plotHeight - 2f), markerPaint) }
                }
                r.sellMarkers.filter { it in start until start + visible && it < candles.size }.forEach { i ->
                    drawIntoCanvas { it.nativeCanvas.drawText("▼ SELL", xOf(i), (yOf(candles[i].high) - 5.dp.toPx()).coerceAtLeast(10f), markerPaint) }
                }
            }
        }

        // Manual horizontal / vertical lines
        drawings.forEach { drawing ->
            if (drawing.vertical) {
                val targetTime = drawing.value.toLong()
                val index = candles.indices.minByOrNull { abs(candles[it].time - targetTime) }
                if (index != null && index in start until start + visible) {
                    val x = xOf(index)
                    drawLine(Color(0xFFB084F5), Offset(x, 0f), Offset(x, plotHeight), 1.5f, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(7f, 5f)))
                }
            } else if (drawing.value in lo..hi) {
                val y = yOf(drawing.value)
                drawLine(Color(0xFFB084F5), Offset(0f, y), Offset(plotWidth, y), 1.5f, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(7f, 5f)))
                drawIntoCanvas { it.nativeCanvas.drawText(drawing.label, 4.dp.toPx(), y - 3.dp.toPx(), textPaint) }
            }
        }

        // Signal entry, stop and target levels
        signal?.let { sig ->
            fun level(value: Double, label: String, color: Color) {
                if (value <= lo || value >= hi) return
                val y = yOf(value)
                drawLine(color, Offset(0f, y), Offset(plotWidth, y), 2.dp.toPx())
                val paint = android.graphics.Paint(axisPricePaint).apply { textSize = 9.dp.toPx(); this.color = color.toArgb() }
                drawIntoCanvas { it.nativeCanvas.drawText("$label ${Formats.price(value, digits)}", 4.dp.toPx(), y - 4.dp.toPx(), paint) }
            }
            level(sig.entry, "ENTRY", Color(0xFF60A5FA))
            level(sig.stopLoss, "STOP", Red)
            level(sig.takeProfit, "TARGET", Green)
        }

        // Latest close, price move and percentage shown in the price column
        val last = view.last()
        val currentPrice = livePrice?.takeIf { it.isFinite() && it > 0.0 } ?: last.close
        val previous = candles.getOrNull((start + visible - 2).coerceAtLeast(0))
        val pct = if (previous != null && previous.close != 0.0) (currentPrice - previous.close) / previous.close * 100.0 else 0.0
        val lastY = yOf(currentPrice).coerceIn(12f, plotHeight - 4f)
        drawLine(White.copy(alpha = 0.7f), Offset(0f, lastY), Offset(plotWidth, lastY), 1f)
        drawIntoCanvas { canvas ->
            canvas.nativeCanvas.drawText(Formats.price(currentPrice, digits), plotWidth + 5.dp.toPx(), lastY - 5.dp.toPx(), axisPricePaint)
            changePaint.color = if (pct >= 0) android.graphics.Color.rgb(34, 197, 94) else android.graphics.Color.rgb(239, 68, 68)
            canvas.nativeCanvas.drawText((if (pct >= 0) "+" else "") + Formats.num(pct, 2) + "%", plotWidth + 5.dp.toPx(), lastY + 9.dp.toPx(), changePaint)
        }

        // Volume histogram
        if (showVolume) {
            val volumeHeight = (size.height - plotHeight).coerceAtLeast(1f)
            val maxVol = max(view.maxOf { it.volume }, 1e-10)
            view.forEachIndexed { i, candle ->
                val h = (candle.volume / maxVol * volumeHeight * 0.84f).toFloat()
                drawRect(
                    if (candle.close >= candle.open) Color(0x5534D399) else Color(0x55EF4444),
                    Offset(i * barWidth + barWidth * 0.16f, size.height - h),
                    androidx.compose.ui.geometry.Size(bodyWidth, h)
                )
            }
        }
    }
}

/** پنجره اندیکاتور جداگانه با RSI و MACD که با چارت اصلی هم‌زمان زوم و اسکرول می‌شود. */
@Composable
fun IndicatorPane(
    candles: List<MarketCandle>, settings: IndicatorSettings,
    zoom: Float, panBars: Float, modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val labelPaint = remember(density) {
        android.graphics.Paint().apply {
            color = android.graphics.Color.parseColor("#AAB3C5")
            textSize = with(density) { 9.dp.toPx() }
            isAntiAlias = true
        }
    }
    val close = remember(candles) { DoubleArray(candles.size) { candles[it].close } }
    val rsi = remember(close, settings.rsiLength) { IndicatorEngine.rsi(close, settings.rsiLength) }
    val fast = remember(close, settings.macdFast) { IndicatorEngine.emaArr(close, settings.macdFast) }
    val slow = remember(close, settings.macdSlow) { IndicatorEngine.emaArr(close, settings.macdSlow) }
    val macd = remember(fast, slow, settings.macdSignal) {
        val line = DoubleArray(close.size) { i -> if (fast[i].isFinite() && slow[i].isFinite()) fast[i] - slow[i] else Double.NaN }
        val signal = IndicatorEngine.emaArr(line, settings.macdSignal)
        DoubleArray(close.size) { i -> if (line[i].isFinite() && signal[i].isFinite()) line[i] - signal[i] else Double.NaN }
    }
    Canvas(modifier = modifier.fillMaxSize()) {
        if (candles.size < 2) return@Canvas
        val upper = min(candles.size, 240).coerceAtLeast(1)
        val visible = (90f / zoom.coerceIn(0.45f, 4.5f)).toInt().coerceIn(min(20, upper), upper)
        val start = (candles.size - visible - panBars.toInt()).coerceIn(0, candles.size - visible)
        val barW = size.width / visible
        val rsiTop = 13.dp.toPx()
        val rsiBottom = size.height * 0.64f
        for (line in listOf(30.0, 50.0, 70.0)) {
            val y = rsiBottom - (line / 100.0 * (rsiBottom - rsiTop)).toFloat()
            drawLine(Color(0xFF30394B), Offset(0f, y), Offset(size.width, y), 1f)
        }
        val rsiPath = Path()
        var started = false
        for (i in start until min(start + visible, rsi.size)) {
            val value = rsi[i]
            if (!value.isFinite()) { started = false; continue }
            val x = (i - start + 0.5f) * barW
            val y = rsiBottom - (value / 100.0 * (rsiBottom - rsiTop)).toFloat()
            if (!started) { rsiPath.moveTo(x, y); started = true } else rsiPath.lineTo(x, y)
        }
        drawPath(rsiPath, Color(0xFF60A5FA), style = Stroke(1.7f))
        val macdTop = size.height * 0.72f
        val macdBottom = size.height * 0.96f
        val maxMacd = (start until min(start + visible, macd.size)).mapNotNull { macd[it].takeIf { v -> v.isFinite() }?.let { v -> abs(v) } }.maxOrNull()?.coerceAtLeast(1e-10) ?: 1.0
        val mid = (macdTop + macdBottom) / 2f
        drawLine(Color(0xFF30394B), Offset(0f, mid), Offset(size.width, mid), 1f)
        for (i in start until min(start + visible, macd.size)) {
            val value = macd[i]
            if (!value.isFinite()) continue
            val h = (abs(value) / maxMacd * ((macdBottom - macdTop) / 2f).toDouble()).toFloat()
            val x = (i - start + 0.15f) * barW
            drawRect(if (value >= 0) Color(0xAA34D399) else Color(0xAAEF6464), Offset(x, if (value >= 0) mid - h else mid), androidx.compose.ui.geometry.Size(max(1f, barW * 0.7f), max(1f, h)))
        }
        drawIntoCanvas {
            it.nativeCanvas.drawText("RSI(${settings.rsiLength})", 5.dp.toPx(), 10.dp.toPx(), labelPaint)
            it.nativeCanvas.drawText("MACD", 5.dp.toPx(), macdTop - 2.dp.toPx(), labelPaint)
        }
    }
}
