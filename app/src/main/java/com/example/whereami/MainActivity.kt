package com.example.whereami

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Text
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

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
    val coroutineScope = rememberCoroutineScope()

    var statusText by remember { mutableStateOf("กำลังเตรียมค้นหาตำแหน่ง...") }
    var isLoading by remember { mutableStateOf(false) }

    fun speakOut(message: String) {
        statusText = message
        view.announceForAccessibility(message)
    }

    @SuppressLint("MissingPermission")
    fun fetchLocation() {
        if (isLoading) return
        isLoading = true
        speakOut("กำลังค้นหาตำแหน่ง...")

        val fusedLocationClient = LocationServices.getFusedLocationProviderClient(context)
        val cancellationTokenSource = CancellationTokenSource()

        fusedLocationClient.getCurrentLocation(
            Priority.PRIORITY_HIGH_ACCURACY,
            cancellationTokenSource.token
        ).addOnSuccessListener { location ->
            if (location != null) {
                coroutineScope.launch {
                    val addressText = getAddressFromLocation(context, location.latitude, location.longitude)
                    isLoading = false
                    speakOut(addressText)
                }
            } else {
                isLoading = false
                speakOut("ไม่พบสัญญาณ GPS แตะหน้าจอเพื่อลองใหม่")
            }
        }.addOnFailureListener {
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
        val hasFine = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        if (hasFine) {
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

    // สั่งให้เริ่มทำงานอัตโนมัติทันทีที่เปิดหน้าจอแอปขึ้นมา
    LaunchedEffect(Unit) {
        checkPermissionAndFetch()
    }

    // ยังคงแตะหน้าจอเพื่อค้นหาซ้ำได้ตลอดเวลา
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .semantics {
                role = Role.Button
                contentDescription = "$statusText แตะ 2 ครั้งเพื่อค้นหาซ้ำ"
            }
            .clickable {
                checkPermissionAndFetch()
            }
            .padding(16.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = statusText,
            color = Color.White,
            fontSize = 18.sp,
            textAlign = TextAlign.Center
        )
    }
}

suspend fun getAddressFromLocation(context: Context, lat: Double, lon: Double): String {
    return withContext(Dispatchers.IO) {
        try {
            val geocoder = Geocoder(context, Locale("th", "TH"))
            @Suppress("DEPRECATION")
            val addresses = geocoder.getFromLocation(lat, lon, 1)
            if (!addresses.isNullOrEmpty()) {
                val addr = addresses[0]
                val parts = listOfNotNull(
                    addr.thoroughfare,
                    addr.subLocality,
                    addr.locality,
                    addr.adminArea
                ).distinct()

                if (parts.isNotEmpty()) {
                    "คุณอยู่ที่ ${parts.joinToString(" ")}"
                } else {
                    addr.getAddressLine(0) ?: "พิกัด $lat, $lon"
                }
            } else {
                "ไม่พบชื่อสถานที่ พิกัดคือ ละติจูด ${String.format("%.4f", lat)} ลองจิจูด ${String.format("%.4f", lon)}"
            }
        } catch (e: Exception) {
            "ไม่สามารถแปลงชื่อสถานที่ได้ อาจไม่มีอินเทอร์เน็ต"
        }
    }
}
