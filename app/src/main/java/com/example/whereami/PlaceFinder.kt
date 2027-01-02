package com.example.whereami

import android.content.Context
import android.location.Geocoder
import android.location.Location
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.roundToInt

private const val USER_AGENT = "WhereAmI/1.4 (+https://github.com/NVDATH/where-am-I)"
private const val SEARCH_RADIUS_M = 50
private const val LONGDO_RADIUS_M = 100
private const val ACCURACY_WARNING_M = 30f
private const val NON_POI_PENALTY_M = 20f
private const val DUPLICATE_RADIUS_M = 30f
private const val MAX_PLACES = 2

suspend fun buildDetailedLocationText(
    context: Context,
    location: Location,
    heading: String? = null
): String = coroutineScope {
    val lat = location.latitude
    val lon = location.longitude
    val place = async { findNearbyPlace(lat, lon) }
    val address = async { getAddressFromGeocoder(context, lat, lon) }
    val lookup = place.await()
    val nearbyPlace = lookup.places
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

    val direction = heading?.let { " กำลังมุ่งหน้าไปทาง$it" } ?: ""
    // Source status is only useful when nothing was found
    val status = if (nearbyPlace == null) " ${lookup.status}" else ""

    "$text$direction$warning$status"
}

private fun formatCoordinate(value: Double): String = String.format(Locale.US, "%.4f", value)

private data class PlaceLookup(val places: String?, val status: String)

private class Candidate(
    val name: String,
    val lat: Double,
    val lon: Double,
    val distance: Float,
    val score: Float = distance,
    val tags: List<String> = emptyList()
)

private fun distanceBetween(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Float {
    val result = FloatArray(1)
    Location.distanceBetween(lat1, lon1, lat2, lon2, result)
    return result[0]
}

// The same shop often appears twice under a Thai and an English name
private fun isSamePlace(a: Candidate, b: Candidate): Boolean {
    if (distanceBetween(a.lat, a.lon, b.lat, b.lon) > DUPLICATE_RADIUS_M) return false
    return a.name.contains(b.name, true) || b.name.contains(a.name, true) ||
        a.tags.any { it.equals(b.name, true) } || b.tags.any { it.equals(a.name, true) }
}

private fun describePlaces(candidates: List<Candidate>): String? {
    val picked = mutableListOf<Candidate>()
    for (candidate in candidates.sortedBy { it.score }) {
        if (picked.none { isSamePlace(it, candidate) }) picked.add(candidate)
        if (picked.size == MAX_PLACES) break
    }
    if (picked.isEmpty()) return null
    return picked.joinToString(" และ ") { "${it.name} ห่างประมาณ ${it.distance.roundToInt()} เมตร" }
}

private data class Response(val body: String?, val error: String?)

private suspend fun findNearbyPlace(lat: Double, lon: Double): PlaceLookup = withContext(Dispatchers.IO) {
    val longdo = searchLongdo(lat, lon)
    if (longdo.places != null) return@withContext longdo

    val osm = searchOsm(lat, lon)
    PlaceLookup(osm.places, "${longdo.status} ${osm.status}")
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

        val candidates = mutableListOf<Candidate>()
        for (i in 0 until items.length()) {
            val item = items.getJSONObject(i)
            val name = item.optString("name").trim()
            if (name.isEmpty() || name.startsWith("ถนน") || name.startsWith("ซอย")) continue
            // Vending machines are useless as landmarks
            if (name.startsWith("ตู้") || name.contains("เต่าบิน")) continue
            if (!item.has("lat") || !item.has("lon")) continue
            val itemLat = item.getDouble("lat")
            val itemLon = item.getDouble("lon")
            val tagArray = item.optJSONArray("tag")
            val tags = List(tagArray?.length() ?: 0) { tagArray!!.optString(it) }
            if (tags.any { it.equals("Tao Bin", true) }) continue
            candidates.add(
                Candidate(name, itemLat, itemLon, distanceBetween(lat, lon, itemLat, itemLon), tags = tags)
            )
        }

        val places = describePlaces(candidates)
        if (places == null) {
            PlaceLookup(null, "Longdo ไม่พบสถานที่")
        } else {
            PlaceLookup(places, "ข้อมูลจาก Longdo")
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
        val place = pickNearestPlaces(JSONObject(body), lat, lon)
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
private fun pickNearestPlaces(json: JSONObject, lat: Double, lon: Double): String? {
    val elements = json.getJSONArray("elements")
    val candidates = mutableListOf<Candidate>()

    for (i in 0 until elements.length()) {
        val element = elements.getJSONObject(i)
        val tags = element.optJSONObject("tags") ?: continue
        if (!isLandmark(tags)) continue
        if (tags.optString("amenity") == "vending_machine") continue
        val name = tags.optString("name:th").ifEmpty { tags.optString("name") }
        if (name.isEmpty()) continue

        val point = element.optJSONObject("center") ?: element
        if (!point.has("lat") || !point.has("lon")) continue
        val pointLat = point.getDouble("lat")
        val pointLon = point.getDouble("lon")
        val distance = distanceBetween(lat, lon, pointLat, pointLon)
        val score = distance + if (isPointOfInterest(tags)) 0f else NON_POI_PENALTY_M
        candidates.add(Candidate(name, pointLat, pointLon, distance, score))
    }

    return describePlaces(candidates)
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
