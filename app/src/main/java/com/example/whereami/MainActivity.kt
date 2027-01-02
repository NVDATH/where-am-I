package com.example.whereami

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.wear.compose.material.SwipeToDismissBox
import androidx.wear.compose.material.Text
import com.google.android.gms.location.CurrentLocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val LOCATION_TIMEOUT_MS = 15_000L
private const val LOCATION_MAX_AGE_MS = 10_000L
private const val MIN_CLOSE_DELAY_MS = 8_000L
private const val CLOSE_DELAY_PER_CHAR_MS = 150L

private enum class Page(val parent: Page?) {
    MAIN(null), INTERVAL(MAIN), SETTINGS(MAIN), SPEECH(SETTINGS), VOICE(SETTINGS)
}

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

    val prefs = remember { context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }
    val interval = TrackingService.activeInterval
    val isWatch = remember { context.packageManager.hasSystemFeature(PackageManager.FEATURE_WATCH) }
    var page by remember { mutableStateOf(Page.MAIN) }
    var wasTracking by remember { mutableStateOf(false) }
    var pendingInterval by remember { mutableStateOf(0) }

    fun speakOut(message: String, autoCloseAfter: Boolean = false) {
        statusText = message
        view.announceForAccessibility(message)

        autoCloseJob?.cancel()
        if (autoCloseAfter && TrackingService.activeInterval == 0) {
            // Longer messages need more time before TalkBack finishes reading
            val closeDelay = maxOf(MIN_CLOSE_DELAY_MS, message.length * CLOSE_DELAY_PER_CHAR_MS)
            autoCloseJob = scope.launch {
                delay(closeDelay)
                if (page == Page.MAIN) (context as? Activity)?.finish()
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
                        val resultText = buildDetailedLocationText(context, location).text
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

    fun applyInterval() {
        val intent = Intent(context, TrackingService::class.java)
        val minutes = pendingInterval
        TrackingService.activeInterval = minutes
        if (minutes == 0) {
            context.stopService(intent)
        } else {
            ContextCompat.startForegroundService(
                context, intent.putExtra(TrackingService.EXTRA_INTERVAL, minutes)
            )
            speakOut("อัปเดตทุก $minutes นาที")
        }
    }

    // Tracking starts even if notifications are refused; only the stop button is hidden
    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { applyInterval() }

    fun selectInterval(minutes: Int) {
        autoCloseJob?.cancel()
        val hasLocation = listOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ).any {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }
        if (!hasLocation) {
            checkPermissionAndFetch()
            return
        }

        pendingInterval = minutes
        page = Page.MAIN
        if (minutes != 0 && Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            applyInterval()
        }
    }

    // Covers stopping from both the app and the notification
    LaunchedEffect(interval) {
        if (interval != 0) {
            wasTracking = true
            autoCloseJob?.cancel()
        } else if (wasTracking) {
            wasTracking = false
            speakOut("ปิดการอัปเดตต่อเนื่องแล้ว", autoCloseAfter = true)
        }
    }

    LaunchedEffect(Unit) {
        checkPermissionAndFetch()
    }

    fun open(target: Page) {
        autoCloseJob?.cancel()
        page = target
    }

    BackHandler(enabled = page != Page.MAIN) { page.parent?.let { open(it) } }

    @Composable
    fun PageContent(shown: Page) {
        key(shown) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 32.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                when (shown) {
                    Page.MAIN -> {
                        Text(
                            text = statusText,
                            color = Color.White,
                            fontSize = 18.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClickLabel = "ค้นหาตำแหน่งใหม่", role = Role.Button) {
                                    checkPermissionAndFetch()
                                }
                        )
                        if (isWatch) {
                            val current = if (interval == 0) "ปิด" else "ทุก $interval นาที"
                            SettingsButton("อัปเดต: $current") { open(Page.INTERVAL) }
                        } else {
                            IntervalPanel(interval, ::selectInterval)
                        }
                        SettingsButton("ตั้งค่า") { open(Page.SETTINGS) }
                    }
                    Page.INTERVAL -> IntervalPanel(interval, ::selectInterval)
                    Page.SETTINGS -> {
                        SettingsButton("ข้อความที่พูด") { open(Page.SPEECH) }
                        SettingsButton("เสียง") { open(Page.VOICE) }
                    }
                    Page.SPEECH -> SpeechPanel()
                    Page.VOICE -> VoicePanel()
                }
            }
        }
    }

    if (isWatch) {
        SwipeToDismissBox(
            onDismissed = { page.parent?.let { open(it) } },
            backgroundKey = page.parent ?: "none",
            contentKey = page,
            userSwipeEnabled = page != Page.MAIN
        ) { isBackground ->
            val shown = if (isBackground) page.parent else page
            shown?.let { PageContent(it) }
        }
    } else {
        PageContent(page)
    }
}
