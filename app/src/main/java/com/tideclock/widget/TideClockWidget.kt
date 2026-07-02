package com.tideclock.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.*

class TideClockWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (appWidgetId in appWidgetIds) {
            updateAppWidget(context, appWidgetManager, appWidgetId)
        }
    }

    companion object {
        private const val ACTION_REFRESH = "com.tideclock.widget.REFRESH"

        internal fun updateAppWidget(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int) {
            val views = RemoteViews(context.packageName, R.layout.widget_layout)
            val intent = Intent(context, TideClockService::class.java).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                action = ACTION_REFRESH
            }
            context.startService(intent)
        }
    }
}

class TideClockService : LifecycleService() {

    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
    private lateinit var prefs: SharedPreferences

    override fun onCreate() {
        super.onCreate()
        prefs = getSharedPreferences("tideclock", MODE_PRIVATE)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        appWidgetId = intent?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID

        lifecycleScope.launch {
            try {
                android.util.Log.d("TideClock", "Starting widget update. appWidgetId=$appWidgetId")
                val widgetBitmap = withContext(Dispatchers.IO) { fetchDataAndRenderWidget() }
                if (widgetBitmap != null && appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                    android.util.Log.d("TideClock", "Widget rendered OK, updating AppWidget")
                    val appWidgetManager = AppWidgetManager.getInstance(this@TideClockService)
                    val views = RemoteViews(packageName, R.layout.widget_layout)
                    views.setImageViewBitmap(R.id.widget_image, widgetBitmap)
                    appWidgetManager.updateAppWidget(appWidgetId, views)
                    android.util.Log.d("TideClock", "AppWidget updated successfully")
                } else {
                    android.util.Log.d("TideClock", "Widget bitmap was null")
                    val placeholder = withContext(Dispatchers.IO) { renderErrorWidget() }
                    if (placeholder != null && appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                        val appWidgetManager = AppWidgetManager.getInstance(this@TideClockService)
                        val views = RemoteViews(packageName, R.layout.widget_layout)
                        views.setImageViewBitmap(R.id.widget_image, placeholder)
                        appWidgetManager.updateAppWidget(appWidgetId, views)
                    }
                }
            } catch (e: Exception) {
                android.util.Log.e("TideClock", "Widget update failed", e)
                e.printStackTrace()
                try {
                    val err = withContext(Dispatchers.IO) { renderErrorWidget() }
                    if (err != null && appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                        val appWidgetManager = AppWidgetManager.getInstance(this@TideClockService)
                        val views = RemoteViews(packageName, R.layout.widget_layout)
                        views.setImageViewBitmap(R.id.widget_image, err)
                        appWidgetManager.updateAppWidget(appWidgetId, views)
                    }
                } catch (e2: Exception) {}
            }
            stopSelf()
        }

        return super.onStartCommand(intent, flags, startId)
    }

    private fun fetchDataAndRenderWidget(): Bitmap? {
        return try {
            val lat = if (prefs.contains("lat")) prefs.getFloat("lat", 28.37f).toDouble() else 28.37
            val lon = if (prefs.contains("lon")) prefs.getFloat("lon", -16.71f).toDouble() else -16.71

            val tideData = fetchTideData(lat, lon)
            val waveData = fetchWaveData(lat, lon)
            val windData = fetchWindData(lat, lon)

            renderWidget(tideData, waveData, windData)
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    private fun fetchTideData(lat: Double, lon: Double): JSONObject? {
        val url = URL("https://tideturtle.com/api/v1/tides?lat=${lat}&lon=${lon}")
        val conn = url.openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
        conn.connectTimeout = 10000
        val response = conn.inputStream.bufferedReader().readText()
        return JSONObject(response).optJSONObject("tides")?.optJSONObject("data")
    }

    private fun fetchWaveData(lat: Double, lon: Double): JSONObject? {
        val url = URL("https://marine-api.open-meteo.com/v1/marine?latitude=${lat}&longitude=${lon}&hourly=wave_height,wave_period&timezone=auto")
        val conn = url.openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
        conn.connectTimeout = 10000
        val response = conn.inputStream.bufferedReader().readText()
        return JSONObject(response).optJSONObject("hourly")
    }

    private fun fetchWindData(lat: Double, lon: Double): JSONObject? {
        val url = URL("https://api.open-meteo.com/v1/forecast?latitude=${lat}&longitude=${lon}&hourly=wind_speed_10m,wind_direction_10m,wind_gusts_10m&timezone=auto&forecast_days=1")
        val conn = url.openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
        conn.connectTimeout = 10000
        val response = conn.inputStream.bufferedReader().readText()
        return JSONObject(response).optJSONObject("hourly")
    }

    private fun compassDir(degrees: Double): String {
        val dirs = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
        return dirs[((degrees + 22.5) / 45).toInt() % 8]
    }

    private fun kmhToMph(kmh: Double): Double = kmh * 0.621371

    private fun renderErrorWidget(): Bitmap {
        val W = 400
        val H = 400
        val bitmap = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.parseColor("#071320"))

        val paint = Paint().apply {
            color = Color.WHITE
            textSize = 24f
            textAlign = Paint.Align.CENTER
            isAntiAlias = true
        }
        canvas.drawText("Tide Clock", W / 2f, H / 2f - 20f, paint)
        paint.textSize = 16f
        paint.color = Color.parseColor("#00b4dc")
        canvas.drawText("Tap to configure", W / 2f, H / 2f + 20f, paint)
        paint.color = Color.parseColor("#666")
        paint.textSize = 12f
        canvas.drawText("Loading data...", W / 2f, H / 2f + 60f, paint)
        return bitmap
    }

    private fun renderWidget(tideData: JSONObject?, waveData: JSONObject?, windData: JSONObject?): Bitmap {
        val W = 400
        val H = 400
        val bitmap = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.parseColor("#071320"))

        // ── Background ─────────────────────────────────────────────────────────
        canvas.drawColor(Color.parseColor("#071320"))

        // ── Clock face (smaller, centered) ──────────────────────────────────────
        val clockCX = W / 2f
        val clockCY = 170f       // clock centered in top half
        val clockR = 145f        // radius fits within 25–315 vertically

        // Background circle
        val bgPaint = Paint().apply {
            color = Color.parseColor("#0a1628")
            isAntiAlias = true
        }
        canvas.drawCircle(clockCX, clockCY, clockR, bgPaint)

        // Face gradient
        val facePaint = Paint().apply {
            isAntiAlias = true
            shader = LinearGradient(clockCX, clockCY - clockR, clockCX, clockCY + clockR,
                Color.parseColor("#1a3a5c"), Color.parseColor("#071320"), Shader.TileMode.CLAMP)
        }
        canvas.drawCircle(clockCX, clockCY, clockR * 0.95f, facePaint)

        // Border ring
        val borderPaint = Paint().apply {
            color = Color.parseColor("#2a4a6a")
            style = Paint.Style.STROKE
            strokeWidth = 5f
            isAntiAlias = true
        }
        canvas.drawCircle(clockCX, clockCY, clockR, borderPaint)

        // ── Tide water fill ────────────────────────────────────────────────────
        val extrema = tideData?.optJSONArray("extrema")
        var waterLevel = 0.5f
        if (extrema != null && extrema.length() > 0) {
            val heights = mutableListOf<Double>()
            for (i in 0 until extrema.length()) {
                extrema.optJSONObject(i)?.optDouble("height")?.let { heights.add(it) }
            }
            if (heights.isNotEmpty()) {
                val minH = heights.minOrNull() ?: 0.0
                val maxH = heights.maxOrNull() ?: 1.0
                val current = heights.getOrNull(0) ?: 0.0
                waterLevel = ((current - minH) / (maxH - minH)).toFloat().coerceIn(0.08f, 0.92f)
            }
        }

        val waterFill = clockR * 1.5f * waterLevel
        val waterY = clockCY + clockR - waterFill
        val waterPaint = Paint().apply {
            isAntiAlias = true
            shader = LinearGradient(clockCX, waterY, clockCX, clockCY + clockR,
                Color.parseColor("#0096c8"), Color.parseColor("#003060"), Shader.TileMode.CLAMP)
        }
        val waterPath = Path().apply {
            addArc(RectF(clockCX - clockR, waterY - 30, clockCX + clockR, clockCY + clockR + 50), 180f, 180f)
            lineTo(clockCX - clockR, clockCY + clockR)
            lineTo(clockCX + clockR, clockCY + clockR)
            close()
        }
        canvas.drawPath(waterPath, waterPaint)

        // Wave ripple on water surface
        val wavePaint = Paint().apply {
            color = Color.parseColor("#00b4dc")
            alpha = 90
            isAntiAlias = true
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        val wavePath = Path()
        wavePath.moveTo(clockCX - clockR, waterY)
        for (i in 0..20) {
            val x = clockCX - clockR + (clockR * 2 / 20) * i
            val y = waterY + Math.sin((i * 0.5).toDouble()).toFloat() * 7
            wavePath.lineTo(x, y)
        }
        canvas.drawPath(wavePath, wavePaint)

        // ── Clock tick marks ───────────────────────────────────────────────────
        val markerPaint = Paint().apply {
            isAntiAlias = true
            strokeCap = Paint.Cap.ROUND
        }
        for (i in 0..59) {
            val angle = Math.toRadians((i * 6 - 90).toDouble())
            val isHour = i % 5 == 0
            val innerR = clockR * 0.82f
            val outerR = if (isHour) clockR * 0.92f else clockR * 0.87f
            markerPaint.strokeWidth = if (isHour) 4f else 2f
            markerPaint.alpha = if (isHour) 255 else 110
            markerPaint.color = Color.WHITE
            canvas.drawLine(
                clockCX + Math.cos(angle).toFloat() * innerR,
                clockCY + Math.sin(angle).toFloat() * innerR,
                clockCX + Math.cos(angle).toFloat() * outerR,
                clockCY + Math.sin(angle).toFloat() * outerR,
                markerPaint
            )
        }

        // ── Clock hands ────────────────────────────────────────────────────────
        val now = Calendar.getInstance()
        val hours = now.get(Calendar.HOUR)
        val minutes = now.get(Calendar.MINUTE)
        val seconds = now.get(Calendar.SECOND)

        // Hour hand
        val hourAngle = Math.toRadians(((hours + minutes / 60f) * 30 - 90).toDouble())
        val hourPaint = Paint().apply {
            color = Color.WHITE
            strokeWidth = 7f
            strokeCap = Paint.Cap.ROUND
            isAntiAlias = true
        }
        canvas.drawLine(clockCX, clockCY,
            clockCX + Math.cos(hourAngle).toFloat() * clockR * 0.42f,
            clockCY + Math.sin(hourAngle).toFloat() * clockR * 0.42f, hourPaint)

        // Minute hand
        val minuteAngle = Math.toRadians((minutes + seconds / 60f) * 6 - 90)
        val minutePaint = Paint().apply {
            color = Color.WHITE
            strokeWidth = 5f
            strokeCap = Paint.Cap.ROUND
            isAntiAlias = true
        }
        canvas.drawLine(clockCX, clockCY,
            clockCX + Math.cos(minuteAngle).toFloat() * clockR * 0.62f,
            clockCY + Math.sin(minuteAngle).toFloat() * clockR * 0.62f, minutePaint)

        // Second hand
        val secondAngle = Math.toRadians(seconds * 6 - 90)
        val secondPaint = Paint().apply {
            color = Color.parseColor("#00b4dc")
            strokeWidth = 3f
            strokeCap = Paint.Cap.ROUND
            isAntiAlias = true
        }
        canvas.drawLine(clockCX, clockCY,
            clockCX + Math.cos(secondAngle).toFloat() * clockR * 0.68f,
            clockCY + Math.sin(secondAngle).toFloat() * clockR * 0.68f, secondPaint)

        // Center dot
        canvas.drawCircle(clockCX, clockCY, 10f, Paint().apply { color = Color.WHITE; isAntiAlias = true })
        canvas.drawCircle(clockCX, clockCY, 6f, Paint().apply { color = Color.parseColor("#00b4dc"); isAntiAlias = true })

        // ── Time & date display ─────────────────────────────────────────────────
        val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
        val dateFormat = SimpleDateFormat("EEE, MMM d", Locale.getDefault())
        val displayPaint = Paint().apply {
            color = Color.WHITE
            textSize = clockR * 0.26f
            textAlign = Paint.Align.CENTER
            isAntiAlias = true
        }
        canvas.drawText(timeFormat.format(now.time), clockCX, clockCY + clockR * 0.12f, displayPaint)
        displayPaint.textSize = clockR * 0.095f
        displayPaint.alpha = 170
        canvas.drawText(dateFormat.format(now.time), clockCX, clockCY + clockR * 0.26f, displayPaint)

        // ── Bottom info row ─────────────────────────────────────────────────────
        // Widget height is 400; clock bottom is at clockCY + clockR = 170+145 = 315
        // Info row spans y = 322 to y = 390, full width with padding

        val infoY = 358f      // y center of info row
        val infoPadding = 22f  // left/right margin
        val rowW = W - infoPadding * 2   // 356px usable width

        // Separator line
        val sepPaint = Paint().apply {
            color = Color.parseColor("#1e4a6e")
            strokeWidth = 1.5f
            isAntiAlias = true
        }
        canvas.drawLine(infoPadding, clockCY + clockR + 8, W - infoPadding, clockCY + clockR + 8, sepPaint)

        // ── Parse real data ────────────────────────────────────────────────────
        // Tide
        var tideText = "--ft --"
        var tideSubText = "--"
        if (extrema != null && extrema.length() >= 1) {
            val h = (extrema.optJSONObject(0)?.optDouble("height") ?: 0.0) * 3.28084
            val isHigh = extrema.optJSONObject(0)?.optBoolean("isHigh") ?: false
            tideText = String.format("%.1f ft %s", h, if (isHigh) "HIGH" else "LOW")
            if (extrema.length() >= 2) {
                val nextTime = extrema.optJSONObject(1)?.optString("time") ?: ""
                if (nextTime.isNotEmpty()) {
                    try {
                        val t = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).parse(nextTime)
                        tideSubText = java.text.SimpleDateFormat("HH:mm", Locale.US).format(t!!)
                    } catch(e: Exception) { tideSubText = nextTime.takeLast(5) }
                }
            }
        }

        // Wave
        val waveH = (waveData?.optJSONArray("wave_height")?.optDouble(0) ?: 0.7) * 3.28084
        val waveP = waveData?.optJSONArray("wave_period")?.optDouble(0) ?: 6.8
        val waveD = waveData?.optJSONArray("wave_direction")?.optDouble(0) ?: 0.0
        val waveText = String.format("%.1f ft", waveH)
        val waveSubText = String.format("%.1fs %s", waveP, compassDir(waveD))

        // Wind
        val windS = kmhToMph(windData?.optJSONArray("wind_speed_10m")?.optDouble(0) ?: 0.0)
        val windG = kmhToMph(windData?.optJSONArray("wind_gusts_10m")?.optDouble(0) ?: 0.0)
        val windD = windData?.optJSONArray("wind_direction_10m")?.optDouble(0) ?: 0.0
        val windText = String.format("%.0f mph", windS)
        val windSubText = String.format("g%.0fmph %s", windG, compassDir(windD))

        // 3 equal blocks
        val blockW = (rowW - 12) / 3f   // 2px gaps between blocks
        val labelPaint = Paint().apply {
            color = Color.parseColor("#00b4dc")
            textSize = 11f
            textAlign = Paint.Align.CENTER
            isAntiAlias = true
        }
        val valuePaint = Paint().apply {
            color = Color.WHITE
            textSize = 13f
            textAlign = Paint.Align.CENTER
            isAntiAlias = true
        }
        val subPaint = Paint().apply {
            color = Color.parseColor("#7ab8d4")
            textSize = 10f
            textAlign = Paint.Align.CENTER
            isAntiAlias = true
        }

        // Block 1: Tide
        val b1x = infoPadding + blockW * 0.5f
        canvas.drawText("TIDE", b1x, infoY - 16f, labelPaint)
        canvas.drawText(tideText, b1x, infoY + 2f, valuePaint)
        canvas.drawText("next " + tideSubText, b1x, infoY + 18f, subPaint)

        // Block 2: Wave
        val b2x = infoPadding + blockW * 1.5f + 6f
        canvas.drawText("WAVE", b2x, infoY - 16f, labelPaint)
        canvas.drawText(waveText, b2x, infoY + 2f, valuePaint)
        canvas.drawText(waveSubText, b2x, infoY + 18f, subPaint)

        // Block 3: Wind
        val b3x = infoPadding + blockW * 2.5f + 12f
        canvas.drawText("WIND", b3x, infoY - 16f, labelPaint)
        canvas.drawText(windText, b3x, infoY + 2f, valuePaint)
        canvas.drawText(windSubText, b3x, infoY + 18f, subPaint)

        // Divider lines between blocks
        val divPaint = Paint().apply {
            color = Color.parseColor("#1e4a6e")
            strokeWidth = 1f
            isAntiAlias = true
        }
        canvas.drawLine(infoPadding + blockW + 4, infoY - 24f, infoPadding + blockW + 4, infoY + 24f, divPaint)
        canvas.drawLine(infoPadding + blockW * 2 + 8, infoY - 24f, infoPadding + blockW * 2 + 8, infoY + 24f, divPaint)

        return bitmap
    }
}
