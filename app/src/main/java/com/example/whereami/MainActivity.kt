package com.example.whereami

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Text
import com.google.android.gms.location.CurrentLocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.roundToInt

private const val USER_AGENT = "WhereAmI/1.3 (+https://github.com/NVDATH/where-am-I)"
private const val SEARCH_RADIUS_M = 50
private const val LONGDO_RADIUS_M = 100
private const val LOCATION_TIMEOUT_MS = 15_000L
private const val LOCATION_MAX_AGE_MS = 10_000L
private const val ACCURACY_WARNING_M = 30f
private const val MIN_CLOSE_DELAY_MS = 8_000L
private const val CLOSE_DELAY_PER_CHAR_MS = 150L
private const val NON_POI_PENALTY_M = 20f

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                WhereAmIScreen()
            }
        }
    }
}

@Composable
fun WhereAmIScreen() {
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()

    var statusText by remember { mutableStateOf("กำลังเตรียมค้นหาตำแหน่ง...") }
    var isLoading by remember { mutableStateOf(false) }
    var autoCloseJob by remember { mutableStateOf<Job?>(null) }

    fun speakOut(message: String, autoCloseAfter: Boolean = false) {
        statusText = message
        view.announceForAccessibility(message)

        autoCloseJob?.cancel()
        if (autoCloseAfter) {
            // Longer messages need more time before TalkBack finishes reading
            val closeDelay = maxOf(MIN_CLOSE_DELAY_MS, message.length * CLOSE_DELAY_PER_CHAR_MS)
            autoCloseJob = scope.launch {
                delay(closeDelay)
                (context as? Activity)?.finish()
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun fetchLocation() {
        if (isLoading) return
        autoCloseJob?.cancel()

        val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        if (!LocationManagerCompat.isLocationEnabled(locationManager)) {
            speakOut("ตำแหน่งปิดอยู่ กรุณาเปิดตำแหน่งในตั้งค่า แล้วแตะหน้าจอเพื่อลองใหม่")
            return
        }

        isLoading = true
        speakOut("กำลังค้นหาตำแหน่ง...")

        val request = CurrentLocationRequest.Builder()
            .setPriority(Priority.PRIORITY_HIGH_ACCURACY)
            .setDurationMillis(LOCATION_TIMEOUT_MS)
            .setMaxUpdateAgeMillis(LOCATION_MAX_AGE_MS)
            .build()

        LocationServices.getFusedLocationProviderClient(context)
            .getCurrentLocation(request, CancellationTokenSource().token)
            .addOnSuccessListener { location ->
                if (location != null) {
                    scope.launch {
                        val resultText = buildDetailedLocationText(context, location)
                        isLoading = false
                        speakOut(resultText, autoCloseAfter = true)
                    }
                } else {
                    isLoading = false
                    speakOut("ไม่พบสัญญาณ GPS แตะหน้าจอเพื่อลองใหม่")
                }
            }
            .addOnFailureListener {
                isLoading = false
                speakOut("เกิดข้อผิดพลาด แตะหน้าจอเพื่อลองใหม่")
            }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val granted = permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                      permissions[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            fetchLocation()
        } else {
            speakOut("กรุณาอนุญาตสิทธิ์เข้าถึงตำแหน่งในตั้งค่า")
        }
    }

    fun checkPermissionAndFetch() {
        val hasPermission = listOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ).any {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }

        if (hasPermission) {
            fetchLocation()
        } else {
            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    LaunchedEffect(Unit) {
        checkPermissionAndFetch()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClickLabel = "ค้นหาตำแหน่งใหม่",
                role = Role.Button
            ) {
                checkPermissionAndFetch()
            }
            .padding(16.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = statusText,
            color = Color.White,
            fontSize = 18.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.verticalScroll(rememberScrollState())
        )
    }
}

suspend fun buildDetailedLocationText(context: Context, location: Location): String = coroutineScope {
    val lat = location.latitude
    val lon = location.longitude
    val place = async { findNearbyPlace(lat, lon) }
    val address = async { getAddressFromGeocoder(context, lat, lon) }
    val lookup = place.await()
    val nearbyPlace = lookup.place
    val roadAddress = address.await()

    val text = when {
        nearbyPlace != null && roadAddress != null -> "คุณอยู่ใกล้ $nearbyPlace $roadAddress"
        nearbyPlace != null -> "คุณอยู่ใกล้ $nearbyPlace"
        roadAddress != null -> "คุณอยู่ที่ $roadAddress"
        else -> "ไม่พบชื่อสถานที่ พิกัดคือ ละติจูด ${formatCoordinate(lat)} ลองจิจูด ${formatCoordinate(lon)}"
    }

    val warning = if (location.hasAccuracy() && location.accuracy > ACCURACY_WARNING_M) {
        " ตำแหน่งอาจคลาดเคลื่อนประมาณ ${location.accuracy.roundToInt()} เมตร"
    } else {
        ""
    }

    "$text$warning ${lookup.status}"
}

private fun formatCoordinate(value: Double): String = String.format(Locale.US, "%.4f", value)

private data class PlaceLookup(val place: String?, val status: String)

private data class Response(val body: String?, val error: String?)

private suspend fun findNearbyPlace(lat: Double, lon: Double): PlaceLookup = withContext(Dispatchers.IO) {
    val longdo = searchLongdo(lat, lon)
    if (longdo.place != null) return@withContext longdo

    val osm = searchOsm(lat, lon)
    PlaceLookup(osm.place, "${longdo.status} ${osm.status}")
}

// Never put the URL into a message: it contains the API key
private fun httpGet(url: String): Response {
    return try {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 5000
            connection.readTimeout = 5000
            connection.setRequestProperty("User-Agent", USER_AGENT)
            val code = connection.responseCode
            if (code == 200) {
                Response(connection.inputStream.bufferedReader().use { it.readText() }, null)
            } else {
                Response(null, "รหัส $code")
            }
        } finally {
            connection.disconnect()
        }
    } catch (e: Exception) {
        Response(null, e.javaClass.simpleName)
    }
}

private fun searchLongdo(lat: Double, lon: Double): PlaceLookup {
    val key = BuildConfig.LONGDO_API_KEY
    if (key.isEmpty()) return PlaceLookup(null, "Longdo ไม่มี API key")

    val response = httpGet(
        "https://api.longdo.com/POIService/json/search?lat=$lat&lon=$lon" +
            "&span=${LONGDO_RADIUS_M}m&limit=20&locale=th&key=${URLEncoder.encode(key, "UTF-8")}"
    )
    val body = response.body ?: return PlaceLookup(null, "Longdo ค้นหาไม่สำเร็จ ${response.error}")

    return try {
        val json = JSONObject(body)
        val items = json.optJSONArray("data") ?: json.optJSONArray("results")
        if (items == null) {
            val fields = json.keys().asSequence().joinToString(" ")
            return PlaceLookup(null, "Longdo ตอบผิดรูปแบบ $fields")
        }

        var bestName: String? = null
        var bestDistance = Float.MAX_VALUE
        val result = FloatArray(1)
        for (i in 0 until items.length()) {
            val item = items.getJSONObject(i)
            val name = item.optString("name")
            if (name.isEmpty() || name.startsWith("ถนน") || name.startsWith("ซอย")) continue
            if (!item.has("lat") || !item.has("lon")) continue
            Location.distanceBetween(lat, lon, item.getDouble("lat"), item.getDouble("lon"), result)
            if (result[0] < bestDistance) {
                bestDistance = result[0]
                bestName = name
            }
        }

        if (bestName == null) {
            PlaceLookup(null, "Longdo ไม่พบสถานที่")
        } else {
            PlaceLookup("$bestName ห่างประมาณ ${bestDistance.roundToInt()} เมตร", "ข้อมูลจาก Longdo")
        }
    } catch (e: Exception) {
        PlaceLookup(null, "Longdo อ่านข้อมูลไม่ได้")
    }
}

private fun searchOsm(lat: Double, lon: Double): PlaceLookup {
    val query = """
        [out:json][timeout:4];
        node(around:$SEARCH_RADIUS_M,$lat,$lon)["name"];
        out body 100;
        way(around:$SEARCH_RADIUS_M,$lat,$lon)["name"];
        out tags center 100;
    """.trimIndent()

    val response = httpGet(
        "https://overpass-api.de/api/interpreter?data=${URLEncoder.encode(query, "UTF-8")}"
    )
    val body = response.body
        ?: return PlaceLookup(null, "OpenStreetMap ค้นหาไม่สำเร็จ ${response.error}")

    return try {
        val place = pickNearestPlace(JSONObject(body), lat, lon)
        if (place == null) {
            PlaceLookup(null, "OpenStreetMap ไม่พบสถานที่")
        } else {
            PlaceLookup(place, "ข้อมูลจาก OpenStreetMap")
        }
    } catch (e: Exception) {
        PlaceLookup(null, "OpenStreetMap อ่านข้อมูลไม่ได้")
    }
}

// Overpass returns elements ordered by ID, not by distance
private fun pickNearestPlace(json: JSONObject, lat: Double, lon: Double): String? {
    val elements = json.getJSONArray("elements")
    var bestName: String? = null
    var bestDistance = 0f
    var bestScore = Float.MAX_VALUE
    val result = FloatArray(1)

    for (i in 0 until elements.length()) {
        val element = elements.getJSONObject(i)
        val tags = element.optJSONObject("tags") ?: continue
        if (!isLandmark(tags)) continue
        val name = tags.optString("name:th").ifEmpty { tags.optString("name") }
        if (name.isEmpty()) continue

        val point = element.optJSONObject("center") ?: element
        if (!point.has("lat") || !point.has("lon")) continue
        Location.distanceBetween(lat, lon, point.getDouble("lat"), point.getDouble("lon"), result)

        val score = result[0] + if (isPointOfInterest(tags)) 0f else NON_POI_PENALTY_M
        if (score < bestScore) {
            bestScore = score
            bestDistance = result[0]
            bestName = name
        }
    }

    return bestName?.let { "$it ห่างประมาณ ${bestDistance.roundToInt()} เมตร" }
}

// Roads and areas are already covered by the geocoder address
private fun isLandmark(tags: JSONObject): Boolean {
    if (tags.optString("highway") == "bus_stop") return true
    return listOf("highway", "boundary", "waterway", "route", "place").none { tags.has(it) }
}

private fun isPointOfInterest(tags: JSONObject): Boolean =
    tags.optString("highway") == "bus_stop" ||
        listOf("amenity", "shop", "tourism", "office", "leisure", "public_transport", "railway")
            .any { tags.has(it) }

suspend fun getAddressFromGeocoder(context: Context, lat: Double, lon: Double): String? {
    return withContext(Dispatchers.IO) {
        try {
            val geocoder = Geocoder(context, Locale("th", "TH"))
            @Suppress("DEPRECATION")
            val addresses = geocoder.getFromLocation(lat, lon, 1)
            if (!addresses.isNullOrEmpty()) {
                val addr = addresses[0]
                val parts = listOfNotNull(
                    addr.thoroughfare?.takeUnless { it == "Unnamed Road" },
                    addr.subLocality,
                    addr.locality,
                    addr.adminArea
                ).distinct()

                if (parts.isNotEmpty()) {
                    parts.joinToString(" ")
                } else {
                    addr.getAddressLine(0)
                }
            } else {
                null
            }
        } catch (e: Exception) {
            null
        }
    }
}
