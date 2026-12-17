package com.example.gpsoffline

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.provider.Settings
import android.graphics.*
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.view.MotionEvent
import android.view.View
import android.widget.*
import androidx.core.app.ActivityCompat
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.NetworkInterface
import java.net.URL
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.Executors
import kotlin.math.*

class MainActivity : Activity(), LocationListener {
    private lateinit var locText: TextView
    private lateinit var ipText: TextView
    private lateinit var mapView: OfflineMapView
    private lateinit var db: HistoryDb
    private lateinit var locationManager: LocationManager
    private val io = Executors.newSingleThreadExecutor()
    private var lastLocation: Location? = null
    private var lastPublicIp: String? = null
    private var uploadUrl = ""
    private var autoUpload = false
    private var publicIp = "尚未查询"
    private val prefs by lazy { getSharedPreferences("gps_offline", MODE_PRIVATE) }
    private val pickMap = 1001
    private val permissionRequest = 1002

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        db = HistoryDb(this)
        locationManager = getSystemService(LOCATION_SERVICE) as LocationManager
        uploadUrl = prefs.getString("upload_url", "") ?: ""
        autoUpload = prefs.getBoolean("auto_upload", false)
        buildUi()
        requestLocation()
        refreshIp()
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 14, 18, 14)
        }
        val title = TextView(this).apply {
            text = "GPS Offline  ·  离线定位与 IP 监测"
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
        }
        root.addView(title)
        locText = TextView(this).apply { text = "GPS：等待定位权限…"; textSize = 14f; setPadding(0,12,0,8) }
        root.addView(locText)
        mapView = OfflineMapView(this)
        root.addView(mapView, LinearLayout.LayoutParams(-1, 0, 1f))
        val mapRow = LinearLayout(this)
        mapRow.addView(Button(this).apply {
            text = "导入 MBTiles"
            setOnClickListener {
                val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE); type = "*/*"
                }
                startActivityForResult(i, pickMap)
            }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        mapRow.addView(Button(this).apply {
            text = "定位到我"; setOnClickListener { lastLocation?.let { mapView.setLocation(it.latitude, it.longitude) } }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(mapRow)

        ipText = TextView(this).apply { textSize = 14f; setPadding(0,12,0,6) }
        root.addView(ipText)
        root.addView(Button(this).apply { text = "刷新 IP"; setOnClickListener { refreshIp() } })
        val urlInput = EditText(this).apply {
            hint = "你的 HTTPS 上传接口，例如 https://example.com/api/ip"
            setSingleLine(true); setText(uploadUrl); textSize = 13f
        }
        root.addView(urlInput)
        root.addView(Button(this).apply {
            text = "保存上传地址"
            setOnClickListener {
                uploadUrl = urlInput.text.toString().trim()
                prefs.edit().putString("upload_url", uploadUrl).apply()
                toast("上传地址已保存")
            }
        })
        val auto = CheckBox(this).apply {
            text = "IP 变化时自动上传（默认关闭）"
            isChecked = autoUpload
            setOnCheckedChangeListener { _, checked ->
                autoUpload = checked
                prefs.edit().putBoolean("auto_upload", checked).apply()
            }
        }
        root.addView(auto)
        root.addView(Button(this).apply {
            text = "手动上传当前 IP"
            setOnClickListener { uploadCurrentIp() }
        })
        root.addView(Button(this).apply {
            text = "查看最近 IP 记录"
            setOnClickListener { showHistory() }
        })
        setContentView(root)
    }

    private fun requestLocation() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), permissionRequest)
            return
        }
        try {
            locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, this)
            val cached = locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER)
            if (cached != null) onLocationChanged(cached)
            locText.text = "GPS：正在搜索卫星信号…"
        } catch (e: Exception) {
            locText.text = "GPS 启动失败：${e.message}"
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == permissionRequest) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) requestLocation()
            else locText.text = "未获得定位权限。可在系统设置中授权。"
        }
    }

    override fun onLocationChanged(location: Location) {
        lastLocation = location
        val speed = if (location.hasSpeed()) String.format(Locale.US, "%.1f km/h", location.speed * 3.6) else "暂无"
        val bearing = if (location.hasBearing()) String.format(Locale.US, "%.0f°", location.bearing) else "暂无"
        val alt = if (location.hasAltitude()) String.format(Locale.US, "%.1f m", location.altitude) else "暂无"
        locText.text = String.format(
            Locale.US,
            "GPS 已定位\n纬度：%.6f\n经度：%.6f\n精度：±%.1f m\n海拔：%s    速度：%s    航向：%s",
            location.latitude, location.longitude, location.accuracy, alt, speed, bearing
        )
        mapView.setLocation(location.latitude, location.longitude)
        db.addTrack(location)
    }

    private fun localIp(): String {
        return try {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { !it.isLoopbackAddress && it.hostAddress?.contains(':') == false }
                ?.hostAddress ?: "未连接"
        } catch (_: Exception) { "不可用" }
    }

    private fun refreshIp() {
        ipText.text = "正在查询公网 IP…"
        io.execute {
            val lan = localIp()
            val result = try {
                val c = URL("https://api.ipify.org").openConnection() as HttpURLConnection
                c.connectTimeout = 7000; c.readTimeout = 7000; c.requestMethod = "GET"
                c.inputStream.bufferedReader().use { it.readText().trim() }.also { c.disconnect() }
            } catch (_: Exception) { "" }
            runOnUiThread {
                if (result.isBlank()) {
                    ipText.text = "公网 IP：离线或查询失败\n局域网 IP：$lan"
                } else {
                    publicIp = result
                    ipText.text = "公网 IP：$result\n局域网 IP：$lan"
                    if (lastPublicIp != null && lastPublicIp != result) {
                        db.addIp(lastPublicIp!!, result, lan)
                        if (autoUpload) uploadCurrentIp()
                    } else if (lastPublicIp == null) {
                        db.addIp("", result, lan)
                    }
                    lastPublicIp = result
                }
            }
        }
    }

    private fun uploadCurrentIp() {
        val endpoint = uploadUrl
        if (!endpoint.startsWith("https://")) {
            toast("请先保存 HTTPS 上传地址")
            return
        }
        if (publicIp == "尚未查询" || publicIp.isBlank()) {
            toast("请先联网刷新公网 IP")
            return
        }
        val payload = JSONObject().apply {
            put("install_id", prefs.getString("install_id", null) ?: UUID.randomUUID().toString().also {
                prefs.edit().putString("install_id", it).apply()
            })
            put("public_ip", publicIp)
            put("local_ip", localIp())
            put("observed_at", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }.format(Date()))
        }
        io.execute {
            val message = try {
                val conn = URL(endpoint).openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.connectTimeout = 10000; conn.readTimeout = 10000
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.setRequestProperty("Accept", "application/json")
                conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                conn.disconnect()
                if (code in 200..299) "上传成功（HTTP $code）" else "上传失败（HTTP $code）"
            } catch (e: Exception) { "上传失败：${e.message}" }
            runOnUiThread { toast(message) }
        }
    }

    private fun showHistory() {
        val rows = db.ipHistory()
        val text = if (rows.isEmpty()) "暂无 IP 记录" else rows.joinToString("\n\n") {
            "${it[0]}\n${it[1]} → ${it[2]}\n局域网：${it[3]}"
        }
        AlertDialog.Builder(this).setTitle("IP 历史记录").setMessage(text)
            .setPositiveButton("关闭", null).show()
    }

    override fun onProviderEnabled(provider: String) {}
    override fun onProviderDisabled(provider: String) { runOnUiThread { locText.text = "GPS 已关闭，请在系统设置中开启定位服务。" } }
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == pickMap && resultCode == Activity.RESULT_OK) {
            val uri = data?.data ?: return
            try {
                contentResolver.openInputStream(uri).use { input ->
                    val out = File(filesDir, "offline.mbtiles")
                    input!!.copyTo(out.outputStream())
                    mapView.loadMbtiles(out)
                    toast("离线地图已导入")
                }
            } catch (e: Exception) { toast("导入失败：${e.message}") }
        }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
    override fun onDestroy() {
        super.onDestroy()
        try { locationManager.removeUpdates(this) } catch (_: Exception) {}
        io.shutdown()
    }
}

class HistoryDb(ctx: android.content.Context) : SQLiteOpenHelper(ctx, "gps_offline.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE ip_history(id INTEGER PRIMARY KEY AUTOINCREMENT, at TEXT, old_ip TEXT, new_ip TEXT, local_ip TEXT)")
        db.execSQL("CREATE TABLE tracks(id INTEGER PRIMARY KEY AUTOINCREMENT, at INTEGER, lat REAL, lon REAL, accuracy REAL, speed REAL)")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}
    fun addIp(old: String, new: String, local: String) {
        writableDatabase.execSQL("INSERT INTO ip_history(at,old_ip,new_ip,local_ip) VALUES(?,?,?,?)",
            arrayOf(Date().toString(), old, new, local))
    }
    fun ipHistory(): List<List<String>> {
        val out = mutableListOf<List<String>>()
        readableDatabase.rawQuery("SELECT at,old_ip,new_ip,local_ip FROM ip_history ORDER BY id DESC LIMIT 30", null).use { c ->
            while (c.moveToNext()) out.add(listOf(c.getString(0), c.getString(1), c.getString(2), c.getString(3)))
        }
        return out
    }
    fun addTrack(l: Location) {
        writableDatabase.execSQL("INSERT INTO tracks(at,lat,lon,accuracy,speed) VALUES(?,?,?,?,?)",
            arrayOf(System.currentTimeMillis(), l.latitude, l.longitude, l.accuracy, if (l.hasSpeed()) l.speed else 0f))
    }
}

class OfflineMapView(ctx: android.content.Context) : View(ctx) {
    private var db: SQLiteDatabase? = null
    private var lat = 0.0
    private var lon = 0.0
    private var zoom = 14
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tileSize = 256f
    private val bitmaps = mutableMapOf<String, Bitmap>()
    private var downX = 0f
    private var downY = 0f

    fun loadMbtiles(file: File) {
        db?.close()
        db = SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        bitmaps.clear(); invalidate()
    }
    fun setLocation(latitude: Double, longitude: Double) {
        lat = latitude; lon = longitude; invalidate()
    }
    fun setCenter(latitude: Double, longitude: Double) = setLocation(latitude, longitude)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.rgb(232, 237, 230))
        val database = db
        if (database == null) {
            paint.color = Color.DKGRAY; paint.textSize = 32f
            canvas.drawText("导入 MBTiles 离线地图", 28f, height / 2f, paint)
            paint.textSize = 22f
            canvas.drawText("定位数据可在地图导入后显示", 28f, height / 2f + 42f, paint)
            return
        }
        val n = 1 shl zoom
        val latRad = Math.toRadians(lat.coerceIn(-85.0, 85.0))
        val worldX = (lon + 180.0) / 360.0 * n
        val worldY = (1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / Math.PI) / 2.0 * n
        val centerX = width / 2f
        val centerY = height / 2f
        val tileX = floor(worldX).toInt()
        val tileY = floor(worldY).toInt()
        val fracX = ((worldX - tileX) * tileSize.toDouble()).toFloat()
        val fracY = ((worldY - tileY) * tileSize.toDouble()).toFloat()
        val radius = ceil(max(width, height) / tileSize / 2).toInt() + 1
        for (dx in -radius..radius) for (dy in -radius..radius) {
            val x = tileX + dx
            val y = tileY + dy
            if (y !in 0 until n) continue
            val col = ((x % n) + n) % n
            val tmsRow = n - 1 - y
            val key = "$zoom/$col/$tmsRow"
            val bmp = bitmaps[key] ?: queryTile(database, zoom, col, tmsRow)?.also { bitmaps[key] = it }
            if (bmp != null) {
                val left = centerX + (dx * tileSize - fracX)
                val top = centerY + (dy * tileSize - fracY)
                canvas.drawBitmap(bmp, null, RectF(left, top, left + tileSize, top + tileSize), paint)
            }
        }
        paint.color = Color.RED
        canvas.drawCircle(centerX, centerY, 9f, paint)
        paint.style = Paint.Style.STROKE; paint.strokeWidth = 3f
        canvas.drawCircle(centerX, centerY, 17f, paint)
        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE; paint.textSize = 24f
        canvas.drawText("GPS", centerX + 20f, centerY - 15f, paint)
    }

    private fun queryTile(database: SQLiteDatabase, z: Int, x: Int, y: Int): Bitmap? {
        return try {
            database.rawQuery("SELECT tile_data FROM tiles WHERE zoom_level=? AND tile_column=? AND tile_row=?",
                arrayOf(z.toString(), x.toString(), y.toString())).use { c ->
                if (c.moveToFirst()) BitmapFactory.decodeByteArray(c.getBlob(0), 0, c.getBlob(0).size) else null
            }
        } catch (_: Exception) { null }
    }

    override fun onTouchEvent(event: android.view.MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN -> { downX = event.x; downY = event.y; return true }
            MotionEvent.ACTION_UP -> {
                val dx = event.x - downX
                val dy = event.y - downY
                if (abs(dx) < 12 && abs(dy) < 12) {
                    zoom = (zoom + if (event.x > width * 0.7f) 1 else -1).coerceIn(1, 19)
                }
                invalidate(); return true
            }
        }
        return true
    }
}
