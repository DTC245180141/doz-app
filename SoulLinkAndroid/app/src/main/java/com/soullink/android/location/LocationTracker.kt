package com.soullink.android.location

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.CancellationSignal
import android.provider.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import uniffi.soullink_core.SoulLinkEngine
import uniffi.soullink_core.UserLocationRecord
import java.util.Locale
import kotlin.coroutines.resume

sealed interface LocationSyncOutcome {
    data class Success(val location: UserLocationRecord) : LocationSyncOutcome
    data object PermissionDenied : LocationSyncOutcome
    data object LocationUnavailable : LocationSyncOutcome
    data class Error(val message: String) : LocationSyncOutcome
}

data class DeviceCoordinatesResult(
    val latitude: Double,
    val longitude: Double,
    val areaName: String,
    val countryCode: String? = null,
)

/**
 * Native Android GPS & International Reverse-Geocoding service using built-in
 * `LocationManager` (`FUSED_PROVIDER` / `GPS_PROVIDER` / `NETWORK_PROVIDER`) + `Geocoder` (API 33+).
 * Supports worldwide WGS84 coordinates (`-90..90`, `-180..180`) and international city/country names.
 */
object LocationTracker {

    private const val LOCATION_TOTAL_TIMEOUT_MS = 8_000L
    private const val LOCATION_PROVIDER_TIMEOUT_MS = 3_500L
    private const val LAST_LOCATION_FRESH_MS = 5L * 60L * 1000L
    private const val GEOCODE_TIMEOUT_MS = 4_000L
    private const val PREFS_NAME = "soullink_location_prefs"
    private const val KEY_LOCATION_REQUESTED = "location_permission_requested"

    val REQUIRED_PERMISSIONS: Array<String> = arrayOf(
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION,
    )

    fun isValidCoordinate(latitude: Double, longitude: Double): Boolean =
        latitude.isFinite() &&
            longitude.isFinite() &&
            latitude in -90.0..90.0 &&
            longitude in -180.0..180.0

    fun hasAnyLocationPermission(context: Context): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    fun hasFineLocationPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED

    fun hasRequestedPermissionBefore(context: Context): Boolean =
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_LOCATION_REQUESTED, false)

    fun markPermissionRequested(context: Context) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_LOCATION_REQUESTED, true)
            .apply()
    }

    fun clearPermissionRequested(context: Context) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_LOCATION_REQUESTED, false)
            .apply()
    }

    tailrec fun findActivity(context: Context): Activity? = when (context) {
        is Activity -> context
        is ContextWrapper -> findActivity(context.baseContext)
        else -> null
    }

    fun shouldShowLocationRationale(context: Context): Boolean {
        val activity = findActivity(context) ?: return false
        return ActivityCompat.shouldShowRequestPermissionRationale(
            activity,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) || ActivityCompat.shouldShowRequestPermissionRationale(
            activity,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        )
    }

    fun isLocationPermissionPermanentlyDenied(context: Context): Boolean =
        !hasAnyLocationPermission(context) &&
            hasRequestedPermissionBefore(context) &&
            !shouldShowLocationRationale(context)

    fun openAppLocationSettings(context: Context): Boolean {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null),
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    suspend fun resolveCurrentCoordinates(context: Context): DeviceCoordinatesResult? {
        val appContext = context.applicationContext
        if (!hasAnyLocationPermission(appContext)) return null
        val location = fetchBestLocation(appContext) ?: return null
        if (!isValidCoordinate(location.latitude, location.longitude)) return null
        val (areaName, countryCode) = reverseGeocodeAreaWithCountry(
            appContext,
            location.latitude,
            location.longitude,
        )
        return DeviceCoordinatesResult(
            latitude = location.latitude,
            longitude = location.longitude,
            areaName = areaName,
            countryCode = countryCode,
        )
    }

    /**
     * Fetches the device's current global WGS84 coordinates, reverse-geocodes them into an
     * international city/region + country label (e.g., "Tokyo, Nhật Bản", "New York, United States",
     * or "Thái Nguyên, Việt Nam"), and dispatches the result to Rust Core `update_my_location`.
     */
    suspend fun syncCurrentLocation(
        context: Context,
        engine: SoulLinkEngine,
        isSharingEnabled: Boolean = true,
    ): LocationSyncOutcome {
        val appContext = context.applicationContext
        if (!hasAnyLocationPermission(appContext)) {
            return LocationSyncOutcome.PermissionDenied
        }

        val location = fetchBestLocation(appContext)
            ?: return LocationSyncOutcome.LocationUnavailable
        if (!isValidCoordinate(location.latitude, location.longitude)) {
            return LocationSyncOutcome.LocationUnavailable
        }

        val (areaName, _) = reverseGeocodeAreaWithCountry(
            appContext,
            location.latitude,
            location.longitude,
        )

        return try {
            val record = withContext(Dispatchers.IO) {
                engine.updateMyLocation(
                    lat = location.latitude,
                    lng = location.longitude,
                    cityDistrict = areaName,
                    isSharing = isSharingEnabled,
                )
            }
            LocationSyncOutcome.Success(record)
        } catch (e: Exception) {
            LocationSyncOutcome.Error(e.message ?: "Không thể đồng bộ vị trí lên máy chủ")
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun fetchBestLocation(context: Context): Location? {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return null

        val nowMs = System.currentTimeMillis()
        val freshestLastKnown = lm.getProviders(true)
            .mapNotNull { provider ->
                runCatching { lm.getLastKnownLocation(provider) }.getOrNull()
            }
            .filter { isValidCoordinate(it.latitude, it.longitude) }
            .maxByOrNull { it.time }

        // Nếu lastLocation còn mới (< 5 phút), dùng ngay để phản hồi tức thì
        if (freshestLastKnown != null && (nowMs - freshestLastKnown.time) in 0L..LAST_LOCATION_FRESH_MS) {
            return freshestLastKnown
        }

        // Nếu lastLocation null hoặc cũ quá 5 phút: chủ động gọi getCurrentLocation với timeout tổng 8 giây
        val candidateProviders = buildList {
            if (lm.hasProvider(LocationManager.FUSED_PROVIDER)) {
                add(LocationManager.FUSED_PROVIDER)
            }
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                add(LocationManager.NETWORK_PROVIDER)
            }
            if (hasFineLocationPermission(context) && lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                add(LocationManager.GPS_PROVIDER)
            }
        }

        val freshLocation = withTimeoutOrNull(LOCATION_TOTAL_TIMEOUT_MS) {
            for (provider in candidateProviders) {
                val loc = withTimeoutOrNull(LOCATION_PROVIDER_TIMEOUT_MS) {
                    awaitCurrentLocation(context, lm, provider)
                }
                if (loc != null && isValidCoordinate(loc.latitude, loc.longitude)) {
                    return@withTimeoutOrNull loc
                }
            }
            null
        }

        return freshLocation ?: freshestLastKnown
    }

    @SuppressLint("MissingPermission")
    private suspend fun awaitCurrentLocation(
        context: Context,
        lm: LocationManager,
        provider: String,
    ): Location? = suspendCancellableCoroutine { cont ->
        val cancellationSignal = CancellationSignal()
        cont.invokeOnCancellation { cancellationSignal.cancel() }
        try {
            lm.getCurrentLocation(
                provider,
                cancellationSignal,
                ContextCompat.getMainExecutor(context),
            ) { loc ->
                if (cont.isActive) {
                    cont.resume(loc)
                }
            }
        } catch (_: SecurityException) {
            if (cont.isActive) cont.resume(null)
        } catch (_: IllegalArgumentException) {
            if (cont.isActive) cont.resume(null)
        }
    }

    private suspend fun reverseGeocodeAreaWithCountry(
        context: Context,
        latitude: Double,
        longitude: Double,
    ): Pair<String, String?> = withContext(Dispatchers.IO) {
        if (!Geocoder.isPresent()) {
            return@withContext formatFallbackCoordinateLabel(latitude, longitude) to null
        }

        val geocoder = Geocoder(context, Locale.getDefault())
        val addresses = withTimeoutOrNull(GEOCODE_TIMEOUT_MS) {
            suspendCancellableCoroutine<List<Address>> { cont ->
                try {
                    geocoder.getFromLocation(
                        latitude,
                        longitude,
                        1,
                        object : Geocoder.GeocodeListener {
                            override fun onGeocode(results: MutableList<Address>) {
                                if (cont.isActive) cont.resume(results)
                            }

                            override fun onError(errorMessage: String?) {
                                if (cont.isActive) cont.resume(emptyList())
                            }
                        },
                    )
                } catch (_: Exception) {
                    if (cont.isActive) cont.resume(emptyList())
                }
            }
        }.orEmpty()

        val first = addresses.firstOrNull()
        val label = formatAddressToArea(first, latitude, longitude)
        val countryCode = first?.countryCode?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        label to countryCode
    }

    internal fun formatFallbackCoordinateLabel(latitude: Double, longitude: Double): String =
        if (isValidCoordinate(latitude, longitude)) {
            String.format(Locale.US, "%.2f, %.2f", latitude, longitude)
        } else {
            "Khu vực hiện tại"
        }

    internal fun formatAddressToArea(
        address: Address?,
        latitude: Double = Double.NaN,
        longitude: Double = Double.NaN,
    ): String {
        if (address == null) {
            return formatFallbackCoordinateLabel(latitude, longitude)
        }

        val cityOrRegion = listOfNotNull(
            address.locality?.trim(),
            address.adminArea?.trim(),
            address.subAdminArea?.trim(),
        ).firstOrNull { it.isNotBlank() }

        val country = address.countryName?.trim()?.takeIf { it.isNotBlank() }

        val parts = mutableListOf<String>()
        if (!cityOrRegion.isNullOrBlank()) {
            parts.add(cityOrRegion)
        }
        if (!country.isNullOrBlank() &&
            parts.none { it.equals(country, ignoreCase = true) }
        ) {
            parts.add(country)
        }

        return if (parts.isEmpty()) {
            formatFallbackCoordinateLabel(latitude, longitude)
        } else {
            parts.joinToString(", ").take(150)
        }
    }

    fun openDirectionInMaps(
        context: Context,
        latitude: Double,
        longitude: Double,
        label: String,
    ): Boolean {
        val encodedLabel = Uri.encode(label)
        val geoUri = Uri.parse("geo:$latitude,$longitude?q=$latitude,$longitude($encodedLabel)")
        val intent = Intent(Intent.ACTION_VIEW, geoUri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}

@Composable
fun LocationPermissionDialog(
    visible: Boolean,
    isPermanentlyDenied: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    if (!visible) return
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (isPermanentlyDenied) {
                    "Cấp quyền vị trí trong Cài đặt"
                } else {
                    "Cho phép truy cập vị trí"
                },
            )
        },
        text = {
            Text(
                text = if (isPermanentlyDenied) {
                    "Bạn đã tắt quyền vị trí cho Meyin. Vui lòng mở Cài đặt ứng dụng và bật quyền Vị trí để khám phá bài viết, Story và bạn bè gần bạn."
                } else {
                    "Meyin cần quyền vị trí (chính xác và tương đối) để nhận diện thành phố/quốc gia hiện tại và sắp xếp bài viết, Story, bạn bè gần bạn nhất."
                },
            )
        },
        confirmButton = {
            Button(onClick = onConfirm) {
                Text(if (isPermanentlyDenied) "Mở Cài đặt" else "Cho phép")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Để sau")
            }
        },
    )
}
