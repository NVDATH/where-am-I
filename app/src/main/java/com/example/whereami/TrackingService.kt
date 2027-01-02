package com.example.whereami

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.IBinder
import android.os.PowerManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.google.android.gms.location.CurrentLocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

const val PREFS_NAME = "settings"
const val PREF_DIRECTION = "announce_direction"

private const val CHANNEL_ID = "tracking"
private const val NOTIFICATION_ID = 1
private const val ACTION_STOP = "com.example.whereami.STOP"
// Lets the user finish cycling through the options
private const val FIRST_DELAY_MS = 3_000L
private const val MOVING_SPEED_MPS = 0.7f
private const val MIN_MOVE_M = 25f
private val DIRECTIONS = listOf(
    "ทิศเหนือ", "ทิศตะวันออกเฉียงเหนือ", "ทิศตะวันออก", "ทิศตะวันออกเฉียงใต้",
    "ทิศใต้", "ทิศตะวันตกเฉียงใต้", "ทิศตะวันตก", "ทิศตะวันตกเฉียงเหนือ"
)

class TrackingService : Service() {
    companion object {
        const val EXTRA_INTERVAL = "interval_minutes"
        var activeInterval = 0
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var loop: Job? = null
    private var previous: Location? = null
    private val ttsReady = CompletableDeferred<Boolean>()
    private var tts: TextToSpeech? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private lateinit var audioManager: AudioManager

    private val audioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val focusRequest =
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(audioAttributes)
            .build()

    override fun onBind(intent: Intent?): IBinder? = null

    @SuppressLint("WakelockTimeout")
    override fun onCreate() {
        super.onCreate()
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        // Without this the timer stalls while the screen is off
        wakeLock = (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "whereami:tracking")
            .apply { acquire() }

        tts = TextToSpeech(this) { status ->
            val ok = status == TextToSpeech.SUCCESS
            if (ok) {
                tts?.language = Locale("th", "TH")
                tts?.setAudioAttributes(audioAttributes)
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) {
                        audioManager.abandonAudioFocusRequest(focusRequest)
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        audioManager.abandonAudioFocusRequest(focusRequest)
                    }
                })
            }
            ttsReady.complete(ok)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val minutes = intent?.getIntExtra(EXTRA_INTERVAL, 0) ?: 0
        if (intent?.action == ACTION_STOP || minutes <= 0) {
            activeInterval = 0
            stopSelf()
            return START_NOT_STICKY
        }

        activeInterval = minutes
        ServiceCompat.startForeground(
            this, NOTIFICATION_ID, buildNotification(minutes),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        )

        loop?.cancel()
        previous = null
        loop = scope.launch {
            delay(FIRST_DELAY_MS)
            while (true) {
                announce()
                delay(minutes * 60_000L)
            }
        }
        return START_NOT_STICKY
    }

    @SuppressLint("MissingPermission")
    private suspend fun currentLocation(): Location? {
        val result = CompletableDeferred<Location?>()
        val request = CurrentLocationRequest.Builder()
            .setPriority(Priority.PRIORITY_HIGH_ACCURACY)
            .setDurationMillis(15_000L)
            .setMaxUpdateAgeMillis(10_000L)
            .build()
        try {
            LocationServices.getFusedLocationProviderClient(this)
                .getCurrentLocation(request, CancellationTokenSource().token)
                .addOnSuccessListener { result.complete(it) }
                .addOnFailureListener { result.complete(null) }
        } catch (e: SecurityException) {
            result.complete(null)
        }
        return result.await()
    }

    private suspend fun announce() {
        val location = currentLocation()
        val text = if (location == null) {
            "ไม่พบสัญญาณ GPS"
        } else {
            val enabled = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(PREF_DIRECTION, true)
            val heading = if (enabled) headingOf(location) else null
            buildDetailedLocationText(this, location, heading)
        }
        speak(text)
    }

    // Direction of travel; null when standing still or GPS is only drifting
    private fun headingOf(location: Location): String? {
        val last = previous
        val moved = last != null &&
            last.distanceTo(location) > maxOf(MIN_MOVE_M, location.accuracy, last.accuracy)
        val bearing = when {
            location.hasBearing() && location.hasSpeed() && location.speed > MOVING_SPEED_MPS ->
                location.bearing
            moved -> last!!.bearingTo(location)
            else -> null
        }
        if (last == null || moved) previous = location

        return bearing?.let { DIRECTIONS[(((it + 360f) % 360f) / 45f).roundToInt() % 8] }
    }

    private suspend fun speak(text: String) {
        if (!ttsReady.await()) return
        audioManager.requestAudioFocus(focusRequest)
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "location")
    }

    private fun buildNotification(minutes: Int): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "อัปเดตตำแหน่ง", NotificationManager.IMPORTANCE_LOW)
        )
        val stop = PendingIntent.getService(
            this, 0,
            Intent(this, TrackingService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("Where Am I")
            .setContentText("อัปเดตทุก $minutes นาที")
            .setOngoing(true)
            .addAction(android.R.drawable.ic_media_pause, "หยุด", stop)
            .build()
    }

    override fun onDestroy() {
        activeInterval = 0
        scope.cancel()
        tts?.shutdown()
        audioManager.abandonAudioFocusRequest(focusRequest)
        wakeLock?.release()
        super.onDestroy()
    }
}
