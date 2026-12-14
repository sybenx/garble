package org.stypox.dicio.skills.work_clock

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.stypox.dicio.skills.places.AddressLookup
import org.stypox.dicio.skills.places.DeviceFix
import org.stypox.dicio.skills.places.DeviceLocation
import org.stypox.dicio.skills.places.GeoPoint
import org.stypox.dicio.skills.places.LocationAccess
import org.stypox.dicio.skills.places.LookupResult
import org.stypox.dicio.skills.places.SavedPlace
import org.stypox.dicio.skills.places.SavedPlaceKind
import org.stypox.dicio.skills.places.SavedPlaces

private val WORK = GeoPoint(40.5000, -111.9000)

private fun saved(work: SavedPlace?) = object : SavedPlaces {
    override suspend fun get(kind: SavedPlaceKind) = if (kind == SavedPlaceKind.WORK) work else null
    override suspend fun set(kind: SavedPlaceKind, place: SavedPlace) {}
    override suspend fun forget(kind: SavedPlaceKind) = false
}

private fun at(
    fix: DeviceFix?, access: LocationAccess = LocationAccess.PRECISE, enabled: Boolean = true,
) = object : DeviceLocation {
    override fun access() = access
    override suspend fun requestAccess() = access
    override fun isEnabled() = enabled
    override suspend fun current() = fix
    override suspend fun placeName(point: GeoPoint): String? = null
}

private fun fix(lat: Double, lon: Double, accuracy: Float? = 15f, precise: Boolean = true) =
    DeviceFix(GeoPoint(lat, lon), accuracy, precise)

private val noLookup = { AddressLookup { LookupResult.Failed } }

class AtWorkCheckTest : StringSpec({
    "at work: clocks in" {
        AtWorkCheck.check(at(fix(40.5005, -111.9003)), saved(SavedPlace(null, WORK)), noLookup) shouldBe
            AtWorkCheck.Result.AtWork
    }

    "a street address's map point some way from the door still counts as at work" {
        // about 280 meters, with a 7 meter fix
        AtWorkCheck.check(at(fix(40.50252, -111.9, 7f)), saved(SavedPlace("1 Depot Road", WORK, lookedUp = true)),
            noLookup) shouldBe AtWorkCheck.Result.AtWork
    }

    "just too far: the distance said is more than what is allowed" {
        val r = AtWorkCheck.check(at(fix(40.5047, -111.9, 7f)), saved(SavedPlace(null, WORK)), noLookup)
        r.shouldBeInstanceOf<AtWorkCheck.Result.Away>()
        AtWorkCheck.distance(r.meters) shouldBe "550 meters"
    }

    "a few miles away: not clocked in, and says how far" {
        val r = AtWorkCheck.check(at(fix(40.56, -111.9)), saved(SavedPlace(null, WORK)), noLookup)
        r.shouldBeInstanceOf<AtWorkCheck.Result.Away>()
        AtWorkCheck.distance(r.meters) shouldBe "about 4.1 miles"
    }

    "approximate location a kilometer off still counts as at work" {
        AtWorkCheck.check(at(fix(40.509, -111.9, null, precise = false), LocationAccess.APPROXIMATE),
            saved(SavedPlace(null, WORK)), noLookup) shouldBe AtWorkCheck.Result.AtWork
    }

    "work saved only as an address is found on the map" {
        val lookup = { AddressLookup { LookupResult.Found(WORK) } }
        AtWorkCheck.check(at(fix(40.5, -111.9)), saved(SavedPlace("1 Depot Road", null)), lookup) shouldBe
            AtWorkCheck.Result.AtWork
        AtWorkCheck.check(at(fix(40.5, -111.9)), saved(SavedPlace("1 Depot Road", null)), noLookup) shouldBe
            AtWorkCheck.Result.WorkNotOnMap
    }

    "no work place, no location: not clocked in" {
        AtWorkCheck.check(at(fix(40.5, -111.9)), saved(null), noLookup) shouldBe AtWorkCheck.Result.NoWorkPlace
        AtWorkCheck.check(at(null, LocationAccess.NONE), saved(SavedPlace(null, WORK)), noLookup) shouldBe
            AtWorkCheck.Result.NoAccess
        AtWorkCheck.check(at(null, enabled = false), saved(SavedPlace(null, WORK)), noLookup) shouldBe
            AtWorkCheck.Result.LocationOff
        AtWorkCheck.check(at(null), saved(SavedPlace(null, WORK)), noLookup) shouldBe AtWorkCheck.Result.NoFix
    }

    "distances read naturally" {
        AtWorkCheck.distance(320.0) shouldBe "350 meters"
        AtWorkCheck.distance(1609.0) shouldBe "about a mile"
        AtWorkCheck.distance(40_000.0) shouldBe "about 24 miles"
    }
})
