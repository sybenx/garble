package org.stypox.dicio.skills.work_clock

import org.dicio.skill.context.SkillContext
import org.stypox.dicio.R
import org.stypox.dicio.skills.places.AddressLookup
import org.stypox.dicio.skills.places.DeviceLocation
import org.stypox.dicio.skills.places.GeoPoint
import org.stypox.dicio.skills.places.LocationLookup
import org.stypox.dicio.skills.places.LocationResult
import org.stypox.dicio.skills.places.LookupResult
import org.stypox.dicio.skills.places.SavedPlaceKind
import org.stypox.dicio.skills.places.SavedPlaces
import java.util.Locale
import kotlin.math.asin
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Clocking in only works at work: the phone has to be near the work place saved in Garble
 * ("this is my work", or the "Home and work" setting). Clocking out and the status are never
 * checked, and neither is "clock in anyway" ([NotAtWorkOutput]'s button).
 */
object AtWorkCheck {

    sealed interface Result {
        data object AtWork : Result
        /** [meters] from work, as far as the phone can tell. */
        data class Away(val meters: Double) : Result
        data object NoWorkPlace : Result
        /** The work address has no point on the map and none could be found for it. */
        data object WorkNotOnMap : Result
        data object NoAccess : Result
        data object LocationOff : Result
        data object NoFix : Result
    }

    /**
     * How near counts as at work, before the fix's own uncertainty is added. Wide, because the
     * work point is often only the map's guess for the street address, which can be a few hundred
     * meters from the door or the yard.
     */
    const val NEAR_METERS = 500.0

    /** Approximate access is a point within about 2 km, so the uncertainty used when none is given. */
    private const val APPROXIMATE_METERS = 2000.0

    suspend fun check(location: DeviceLocation, saved: SavedPlaces, lookup: () -> AddressLookup): Result {
        val work = saved.get(SavedPlaceKind.WORK) ?: return Result.NoWorkPlace
        val workPoint = work.point ?: when (val found = work.address?.let { lookup().find(it) }) {
            is LookupResult.Found -> found.point
            else -> return Result.WorkNotOnMap
        }
        val fix = when (val here = LocationLookup.locate(location, withName = false)) {
            is LocationResult.Found -> here.fix
            LocationResult.NoAccess -> return Result.NoAccess
            LocationResult.Off -> return Result.LocationOff
            LocationResult.NoFix -> return Result.NoFix
        }
        val uncertainty = fix.accuracyMeters?.toDouble()
            ?: if (fix.precise) 0.0 else APPROXIMATE_METERS
        val meters = metersBetween(fix.point, workPoint)
        return if (meters <= NEAR_METERS + min(uncertainty, APPROXIMATE_METERS)) Result.AtWork
        else Result.Away(meters)
    }

    /** What Garble says instead of clocking in, or null when the phone is at work. */
    suspend fun refusal(ctx: SkillContext): String? {
        val result = check(DeviceLocation.of(ctx), SavedPlaces.of(ctx)) { AddressLookup.of(ctx) }
        return message(result) { id, arg -> ctx.android.getString(id, arg) }
    }

    fun message(result: Result, str: (Int, String?) -> String): String? = when (result) {
        Result.AtWork -> null
        is Result.Away -> str(R.string.work_clock_not_at_work, distance(result.meters))
        Result.NoWorkPlace -> str(R.string.work_clock_no_work_place, null)
        Result.WorkNotOnMap -> str(R.string.work_clock_work_not_on_map, null)
        Result.NoAccess -> str(R.string.work_clock_location_no_access, null)
        Result.LocationOff -> str(R.string.work_clock_location_off, null)
        Result.NoFix -> str(R.string.work_clock_location_no_fix, null)
    }

    /** "600 meters" (rounded up, so it never sounds near enough), "about 4 miles" */
    fun distance(meters: Double): String {
        val miles = meters / 1609.344
        return when {
            miles < 0.5 -> "${ceil(meters / 50).toInt().coerceAtLeast(1) * 50} meters"
            miles < 10 -> String.format(Locale.US, "%.1f", miles).removeSuffix(".0")
                .let { if (it == "1") "about a mile" else "about $it miles" }
            else -> "about ${miles.toInt()} miles"
        }
    }

    /** The great-circle distance between [a] and [b]. */
    fun metersBetween(a: GeoPoint, b: GeoPoint): Double {
        val lat1 = Math.toRadians(a.latitude)
        val lat2 = Math.toRadians(b.latitude)
        val dLat = lat2 - lat1
        val dLon = Math.toRadians(b.longitude - a.longitude)
        val h = sin(dLat / 2).pow(2) + cos(lat1) * cos(lat2) * sin(dLon / 2).pow(2)
        return 2 * 6_371_000.0 * asin(sqrt(min(1.0, h)))
    }
}
