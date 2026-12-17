package com.example.model

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory

/**
 * Compact JSON metadata envelope appended inside `SavedPlace.memo` so Google Places IDs and
 * 30-day coordinate cache timestamps persist backwards-compatibly without altering `firestore.rules`.
 * Google-supplied place names and addresses are NEVER persisted to Firestore.
 */
@JsonClass(generateAdapter = true)
internal data class PlaceMetaPayload(
    @Json(name = "src") val source: String? = null,
    @Json(name = "gid") val googlePlaceId: String? = null,
    @Json(name = "cts") val coordCachedAtEpochMillis: Long? = null
)

object PlaceMetaCodec {
    private const val META_PREFIX = "\n[[lp:placemeta:"
    private const val META_PREFIX_SOLO = "[[lp:placemeta:"
    private const val META_SUFFIX = "]]"
    const val PLACE_COORDINATE_TTL_MILLIS: Long = 30L * 86_400_000L

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()
    private val adapter = moshi.adapter(PlaceMetaPayload::class.java)

    fun stripMetadata(rawMemo: String?): String? {
        if (rawMemo.isNullOrBlank()) return null
        val soloIdx = rawMemo.indexOf(META_PREFIX_SOLO)
        val cleaned = if (soloIdx >= 0) rawMemo.substring(0, soloIdx) else rawMemo
        return cleaned.trim().takeIf { it.isNotEmpty() }
    }

    fun encodeMemoForFirestore(place: SavedPlace): String? {
        val visible = stripMetadata(place.memo).orEmpty()
        val hasPlacesMeta = place.placeSource == PlaceSource.PLACES || !place.googlePlaceId.isNullOrBlank()
        if (!hasPlacesMeta) {
            return visible.takeIf { it.isNotEmpty() }?.take(2000)
        }
        val payload = PlaceMetaPayload(
            source = place.placeSource.wireValue,
            googlePlaceId = place.googlePlaceId?.trim()?.take(256)?.takeIf { it.isNotEmpty() },
            coordCachedAtEpochMillis = place.coordCachedAtEpochMillis?.takeIf { it > 0L }
        )
        val envelope = "$META_PREFIX_SOLO${adapter.toJson(payload)}$META_SUFFIX"
        if (visible.isEmpty()) return envelope.take(2000)
        val maxVisible = (2000 - envelope.length - 1).coerceAtLeast(0)
        return "${visible.take(maxVisible)}$META_PREFIX${adapter.toJson(payload)}$META_SUFFIX".take(2000)
    }

    fun decodePlace(raw: SavedPlace): SavedPlace {
        val memo = raw.memo
        if (memo.isNullOrBlank()) {
            return raw.copy(category = PlaceCategory.fromWire(raw.category).wireValue)
        }
        val start = memo.indexOf(META_PREFIX_SOLO)
        if (start < 0) {
            return raw.copy(category = PlaceCategory.fromWire(raw.category).wireValue)
        }
        val end = memo.indexOf(META_SUFFIX, startIndex = start + META_PREFIX_SOLO.length)
        if (end < 0) {
            return raw.copy(category = PlaceCategory.fromWire(raw.category).wireValue)
        }
        val json = memo.substring(start + META_PREFIX_SOLO.length, end)
        val payload = runCatching { adapter.fromJson(json) }.getOrNull()
            ?: return raw.copy(category = PlaceCategory.fromWire(raw.category).wireValue)
        return raw.copy(
            category = PlaceCategory.fromWire(raw.category).wireValue,
            memo = stripMetadata(memo),
            placeSource = PlaceSource.fromWire(payload.source),
            googlePlaceId = payload.googlePlaceId,
            coordCachedAtEpochMillis = payload.coordCachedAtEpochMillis
        )
    }
}

data class PlaceCategoryGroup(
    val category: PlaceCategory,
    val places: List<SavedPlace>
)

data class PinValidationResult(
    val validPinPlaces: List<SavedPlace>,
    val expiredOrUnavailableReasons: Map<String, String>
)

object PlaceDomainLogic {
    fun isGooglePlaceCoordinateExpired(
        place: SavedPlace,
        nowMillis: Long = System.currentTimeMillis()
    ): Boolean {
        if (place.placeSource != PlaceSource.PLACES) return false
        val cachedAt = place.coordCachedAtEpochMillis ?: return true
        return (nowMillis - cachedAt) > PlaceMetaCodec.PLACE_COORDINATE_TTL_MILLIS
    }

    fun groupPlacesByCategory(places: List<SavedPlace>): List<PlaceCategoryGroup> {
        val grouped = places.groupBy { it.categoryEnum }
        return PlaceCategory.DISPLAY_ORDER.mapNotNull { cat ->
            val items = grouped[cat].orEmpty()
            if (items.isEmpty()) null else PlaceCategoryGroup(category = cat, places = items)
        }
    }

    fun evaluatePinAvailability(
        places: List<SavedPlace>,
        refreshFailuresByPlaceId: Map<String, String> = emptyMap(),
        nowMillis: Long = System.currentTimeMillis()
    ): PinValidationResult {
        val valid = mutableListOf<SavedPlace>()
        val unavailable = LinkedHashMap<String, String>()
        for (place in places) {
            val expired = isGooglePlaceCoordinateExpired(place, nowMillis)
            if (!expired) {
                valid += place
            } else {
                val failureReason = refreshFailuresByPlaceId[place.id]
                    ?: "Google Places座標の有効期限（30日）を超過したため再取得が必要です"
                unavailable[place.id] = failureReason
            }
        }
        return PinValidationResult(
            validPinPlaces = valid,
            expiredOrUnavailableReasons = unavailable
        )
    }

    fun typeLabelFromGooglePlaceTypes(types: List<String>?, primaryDisplay: String? = null): String? {
        if (!primaryDisplay.isNullOrBlank()) return primaryDisplay.trim()
        val first = types.orEmpty().firstOrNull() ?: return null
        return when {
            first.contains("station") || first == "transit_station" || first == "subway_station" -> "駅"
            first == "airport" -> "空港"
            first == "restaurant" || first == "cafe" || first == "food" -> "飲食"
            first == "street_address" || first == "premise" || first == "subpremise" || first == "route" -> "住所"
            first == "lodging" -> "宿泊"
            first == "hospital" || first == "clinic" -> "医療"
            first == "park" -> "公園"
            else -> "施設"
        }
    }
}
