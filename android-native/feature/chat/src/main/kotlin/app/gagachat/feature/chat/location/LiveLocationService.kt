package app.gagachat.feature.chat.location

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import app.gagachat.core.data.repository.AuthRepository
import app.gagachat.core.data.repository.MessageRepository
import app.gagachat.feature.chat.R
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

internal fun isLiveLocationFixUsable(
    latitude: Double,
    longitude: Double,
    timestampMillis: Long,
    nowMillis: Long,
    accuracyMeters: Float?,
): Boolean {
    val age = nowMillis - timestampMillis
    return latitude.isFinite() && longitude.isFinite() &&
        latitude in -85.0511..85.0511 && longitude in -180.0..180.0 &&
        timestampMillis > 0L && age in -30_000L..120_000L &&
        (accuracyMeters == null || accuracyMeters.isFinite() && accuracyMeters >= 0f && accuracyMeters <= 200f)
}

/**
 * Owns an explicitly user-started live-location share independently of a chat
 * screen/ViewModel. The service is started while the chat is visible, persists
 * only the active message id/owner/expiry, and stops on expiry, explicit stop,
 * account change, or loss of location permission.
 */
@AndroidEntryPoint
class LiveLocationService : Service(), LocationListener {
    @Inject lateinit var messages: MessageRepository
    @Inject lateinit var auth: AuthRepository

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var locationManager: LocationManager? = null
    private var messageId: String? = null
    private var ownerId: String? = null
    private var expiresAt: Long = 0L
    private var lastPushedAt: Long = 0L
    private var lastPushedLocation: Location? = null
    private var lastAcceptedFixAt: Long = 0L
    private var expiryJob: kotlinx.coroutines.Job? = null
    private var heartbeatJob: kotlinx.coroutines.Job? = null
    private var sessionJob: kotlinx.coroutines.Job? = null
    private var shareGeneration: Long = 0L
    private var updateInFlight: Boolean = false
    private var lastUpdateAttemptAt: Long = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            val requestedStopId = intent.getStringExtra(EXTRA_MESSAGE_ID)
            if (requestedStopId.isNullOrBlank() || requestedStopId == messageId) {
                stopShare()
            } else if (messageId == null) {
                stopSelf()
            }
            return START_NOT_STICKY
        }

        val requestedId = intent?.getStringExtra(EXTRA_MESSAGE_ID)
        val requestedOwner = intent?.getStringExtra(EXTRA_OWNER_ID)
        val requestedExpiry = intent?.getLongExtra(EXTRA_EXPIRES_AT, 0L) ?: 0L
        if (!requestedId.isNullOrBlank() && !requestedOwner.isNullOrBlank() && requestedExpiry > 0L) {
            // Cancel the previous share's timers/listeners before replacing its
            // identity; otherwise an old expiry/session callback could stop the
            // newly selected share.
            expiryJob?.cancel()
            heartbeatJob?.cancel()
            sessionJob?.cancel()
            removeLocationUpdates()
            val previousId = messageId
            val previousOwner = ownerId
            if (!previousId.isNullOrBlank() && previousId != requestedId && auth.sessionFlow.value?.userId == previousOwner) {
                scope.launch(Dispatchers.IO) { runCatching { messages.stopLiveLocation(previousId) } }
            }
            shareGeneration += 1
            messageId = requestedId
            ownerId = requestedOwner
            expiresAt = requestedExpiry
            lastPushedAt = 0L
            lastPushedLocation = null
            lastAcceptedFixAt = 0L
            lastUpdateAttemptAt = 0L
            updateInFlight = false
            persistActiveShare()
        } else {
            restoreActiveShare()
            shareGeneration += 1
        }

        if (!isShareValid() || !hasLocationPermission()) {
            // A START_STICKY restart may arrive after expiry, logout or permission
            // revocation. Clear local state and stop immediately; the server-side
            // expiry remains authoritative and avoids an FGS start-timeout.
            clearActiveShare()
            stopSelf()
            return START_NOT_STICKY
        }

        createNotificationChannel()
        try {
            val notification = buildNotification()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (_: Exception) {
            clearActiveShare()
            stopSelf()
            return START_NOT_STICKY
        }

        beginLocationUpdates()
        scheduleExpiry()
        scheduleFreshnessHeartbeat()
        sessionJob?.cancel()
        sessionJob = scope.launch {
            auth.sessionFlow.collect { session ->
                if (session?.userId != ownerId) stopShare()
            }
        }
        return START_STICKY
    }

    override fun onLocationChanged(location: Location) {
        val now = System.currentTimeMillis()
        if (!isShareValid() || !isValidFix(location, now)) return
        val previous = lastPushedLocation
        val wasWaitingOrStale = lastAcceptedFixAt == 0L || now - lastAcceptedFixAt > LOCATION_STALE_AFTER_MS
        lastAcceptedFixAt = now
        if (wasWaitingOrStale) refreshForegroundNotification()
        val movedEnough = previous == null || previous.distanceTo(location) >= MIN_DISTANCE_METERS
        val intervalElapsed = now - lastPushedAt >= locationIntervalMillis()
        if (!movedEnough && !intervalElapsed) return

        val id = messageId ?: return
        if (updateInFlight) return
        // A failed network write must not advance the last-success timestamp or
        // location. Retry after a short backoff even when the user is stationary.
        if (now - lastUpdateAttemptAt < UPDATE_RETRY_BACKOFF_MS) return
        val fix = Location(location)
        val generation = shareGeneration
        updateInFlight = true
        lastUpdateAttemptAt = now
        scope.launch(Dispatchers.IO) {
            val succeeded = runCatching {
                messages.updateLiveLocation(id, fix.latitude, fix.longitude)
            }.isSuccess
            withContext(Dispatchers.Main.immediate) {
                updateInFlight = false
                if (succeeded && generation == shareGeneration && id == messageId) {
                    lastPushedLocation = fix
                    lastPushedAt = System.currentTimeMillis()
                    refreshForegroundNotification()
                }
            }
        }
    }

    @Deprecated("Deprecated in platform API")
    override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) = Unit
    override fun onProviderEnabled(provider: String) = Unit
    override fun onProviderDisabled(provider: String) { beginLocationUpdates() }

    override fun onDestroy() {
        removeLocationUpdates()
        expiryJob?.cancel()
        heartbeatJob?.cancel()
        sessionJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    private fun beginLocationUpdates() {
        removeLocationUpdates()
        if (!hasLocationPermission() || !isShareValid()) return
        val manager = getSystemService(LOCATION_SERVICE) as? LocationManager ?: return
        locationManager = manager
        val providers = buildList {
            if (isGranted(Manifest.permission.ACCESS_FINE_LOCATION)) add(LocationManager.GPS_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
        }.filter { provider -> runCatching { manager.isProviderEnabled(provider) }.getOrDefault(false) }
        if (providers.isEmpty()) {
            refreshForegroundNotification()
            return
        }
        try {
            // Listen to GPS and network together: GPS gives better outdoor
            // precision while network fixes are faster indoors and in dense
            // Dhaka neighbourhoods. The validation/dedup gate below chooses
            // only fresh, bounded-accuracy fixes.
            providers.forEach { provider ->
                manager.requestLocationUpdates(
                    provider,
                    locationIntervalMillis(),
                    MIN_DISTANCE_METERS,
                    this,
                    Looper.getMainLooper(),
                )
            }
            val now = System.currentTimeMillis()
            val cached = providers.asSequence()
                .mapNotNull { provider -> runCatching { manager.getLastKnownLocation(provider) }.getOrNull() }
                .filter { isValidFix(it, now) }
                .minByOrNull { (now - it.time).coerceAtLeast(0L) + (if (it.hasAccuracy()) it.accuracy.toLong() * 2L else 500L) }
            if (cached != null) onLocationChanged(cached)
        } catch (_: SecurityException) {
            stopShare()
        } catch (_: IllegalArgumentException) {
            // No enabled provider: retain the visible share state and retry on provider change.
        }
    }

    private fun removeLocationUpdates() {
        runCatching { locationManager?.removeUpdates(this) }
        locationManager = null
    }

    private fun scheduleExpiry() {
        expiryJob?.cancel()
        expiryJob = scope.launch {
            while (isActive && System.currentTimeMillis() < expiresAt) {
                delay((expiresAt - System.currentTimeMillis()).coerceAtMost(60_000L))
            }
            if (isActive) stopShare()
        }
    }

    /**
     * LocationListener may not emit callbacks while the device is stationary.
     * Re-check the provider's newest cached fix periodically so recipients still
     * receive a fresh timestamp without forcing continuous high-rate GPS polling.
     */
    private fun scheduleFreshnessHeartbeat() {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            while (isActive && System.currentTimeMillis() < expiresAt) {
                delay(60_000L)
                if (!hasLocationPermission()) {
                    stopShare()
                    break
                }
                if (lastAcceptedFixAt == 0L || System.currentTimeMillis() - lastAcceptedFixAt > LOCATION_STALE_AFTER_MS) {
                    refreshForegroundNotification()
                }
                val manager = locationManager ?: continue
                val latest = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
                    .asSequence()
                    .filter { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) }
                    .mapNotNull { provider -> runCatching { manager.getLastKnownLocation(provider) }.getOrNull() }
                    .maxByOrNull { it.time }
                if (latest != null) onLocationChanged(latest)
            }
        }
    }

    private fun locationIntervalMillis(): Long {
        val remaining = (expiresAt - System.currentTimeMillis()).coerceAtLeast(0L)
        return when {
            remaining <= 20L * 60_000L -> FAST_UPDATE_MS
            remaining <= 2L * 60 * 60_000L -> BALANCED_UPDATE_MS
            else -> BATTERY_SAVER_UPDATE_MS
        }
    }

    private fun isValidFix(location: Location, now: Long): Boolean =
        isLiveLocationFixUsable(
            latitude = location.latitude,
            longitude = location.longitude,
            timestampMillis = location.time,
            nowMillis = now,
            accuracyMeters = if (location.hasAccuracy()) location.accuracy else null,
        )

    private fun hasLocationPermission() =
        isGranted(Manifest.permission.ACCESS_FINE_LOCATION) || isGranted(Manifest.permission.ACCESS_COARSE_LOCATION)

    private fun isGranted(permission: String) =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private fun isShareValid(): Boolean {
        val id = messageId
        val owner = ownerId
        if (auth.sessionFlow.value == null) auth.bootstrap()
        return !id.isNullOrBlank() && !owner.isNullOrBlank() &&
            expiresAt > System.currentTimeMillis() && auth.sessionFlow.value?.userId == owner
    }

    private fun persistActiveShare() {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
            .putString(KEY_MESSAGE_ID, messageId).putString(KEY_OWNER_ID, ownerId)
            .putLong(KEY_EXPIRES_AT, expiresAt).apply()
    }

    private fun restoreActiveShare() {
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        messageId = prefs.getString(KEY_MESSAGE_ID, null)
        ownerId = prefs.getString(KEY_OWNER_ID, null)
        expiresAt = prefs.getLong(KEY_EXPIRES_AT, 0L)
    }

    private fun clearActiveShare() {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().clear().apply()
        messageId = null
        ownerId = null
        expiresAt = 0L
    }

    private fun stopShare() {
        val stopGeneration = shareGeneration
        val id = messageId
        val owner = ownerId
        removeLocationUpdates()
        expiryJob?.cancel()
        heartbeatJob?.cancel()
        sessionJob?.cancel()
        clearActiveShare()
        scope.launch(Dispatchers.IO) {
            if (!id.isNullOrBlank() && auth.sessionFlow.value?.userId == owner) {
                // Bound the backend call: a hanging request must never keep the
                // foreground notification (and the GPS listener) alive.
                withTimeoutOrNull(STOP_ACK_TIMEOUT_MS) {
                    runCatching { messages.stopLiveLocation(id) }
                }
            }
            withContext(Dispatchers.Main) {
                // A new share may have started while the previous stop was
                // waiting for the backend. Never let that old stop kill it.
                if (shareGeneration == stopGeneration) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
    }

    /**
     * Ends a share this process is not currently tracking. Used when the stop
     * intent arrives after a process restart, so the recipient still sees the
     * share end instead of a pin that silently stops moving.
     */
    private fun endShareWithoutService(id: String) {
        if (auth.sessionFlow.value == null) auth.bootstrap()
        val owner = auth.sessionFlow.value?.userId
        scope.launch(Dispatchers.IO) {
            if (!owner.isNullOrBlank()) {
                withTimeoutOrNull(STOP_ACK_TIMEOUT_MS) {
                    runCatching { messages.stopLiveLocation(id) }
                }
            }
            withContext(Dispatchers.Main) { stopSelf() }
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Live location", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shown while you are sharing your live location"
                setSound(null, null)
                enableVibration(false)
            },
        )
    }

    private fun refreshForegroundNotification() {
        if (messageId == null) return
        runCatching {
            getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, buildNotification())
        }
    }

    private fun buildNotification(): Notification {
        val now = System.currentTimeMillis()
        val statusText = when {
            lastAcceptedFixAt == 0L -> "Waiting for GPS or network location"
            now - lastAcceptedFixAt > LOCATION_STALE_AFTER_MS -> "Location signal delayed · checking again"
            else -> "Your location is being shared"
        }
        val stopIntent = PendingIntent.getService(
            this, 1, Intent(this, LiveLocationService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_location_share)
            .setContentTitle("GaGa live location is active")
            .setContentText("$statusText · sharing ends automatically")
            .setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop sharing", stopIntent)
            .apply {
                if (launchIntent != null) setContentIntent(
                    PendingIntent.getActivity(
                        this@LiveLocationService, 2, launchIntent,
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    ),
                )
            }.build()
    }

    companion object {
        const val ACTION_START = "app.gagachat.location.START_LIVE"
        const val ACTION_STOP = "app.gagachat.location.STOP_LIVE"
        const val EXTRA_MESSAGE_ID = "message_id"
        const val EXTRA_OWNER_ID = "owner_id"
        const val EXTRA_EXPIRES_AT = "expires_at"
        private const val PREFS = "gaga_live_location_service"
        private const val KEY_MESSAGE_ID = "message_id"
        private const val KEY_OWNER_ID = "owner_id"
        private const val KEY_EXPIRES_AT = "expires_at"
        private const val CHANNEL_ID = "gaga_live_location"
        private const val NOTIFICATION_ID = 90041
        private const val FAST_UPDATE_MS = 15_000L
        private const val BALANCED_UPDATE_MS = 30_000L
        private const val BATTERY_SAVER_UPDATE_MS = 60_000L
        private const val MIN_DISTANCE_METERS = 10f
        private const val UPDATE_RETRY_BACKOFF_MS = 8_000L
        private const val LOCATION_STALE_AFTER_MS = 150_000L
        private const val STOP_ACK_TIMEOUT_MS = 6_000L

        fun startIntent(context: android.content.Context, messageId: String, ownerId: String, expiresAt: Long) =
            Intent(context, LiveLocationService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_MESSAGE_ID, messageId)
                putExtra(EXTRA_OWNER_ID, ownerId)
                putExtra(EXTRA_EXPIRES_AT, expiresAt)
            }

        fun stopIntent(context: android.content.Context, messageId: String? = null) =
            Intent(context, LiveLocationService::class.java).apply {
                action = ACTION_STOP
                if (messageId != null) putExtra(EXTRA_MESSAGE_ID, messageId)
            }
    }
}
