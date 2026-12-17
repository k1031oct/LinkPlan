package com.example.data.map

import com.example.BuildConfig
import com.example.data.InMemoryPlacesQuotaStore
import com.example.data.PlacesEndpointQuota
import com.example.data.PlacesQuotaStore
import com.example.model.PlaceAutocompleteSuggestion
import com.example.model.PlaceDomainLogic
import com.example.model.PlaceSearchResult
import com.example.model.PlaceSearchSource
import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query
import java.util.concurrent.TimeUnit

@JsonClass(generateAdapter = true)
data class PlacesCircleDto(
    @Json(name = "center") val center: PlacesLatLngDto,
    @Json(name = "radius") val radius: Double
)

@JsonClass(generateAdapter = true)
data class PlacesLocationBiasDto(
    @Json(name = "circle") val circle: PlacesCircleDto
)

@JsonClass(generateAdapter = true)
data class PlacesLatLngDto(
    @Json(name = "latitude") val latitude: Double,
    @Json(name = "longitude") val longitude: Double
)

@JsonClass(generateAdapter = true)
data class PlacesLocalizedTextDto(
    @Json(name = "text") val text: String? = null
)

@JsonClass(generateAdapter = true)
data class PlacesAutocompleteRequest(
    @Json(name = "input") val input: String,
    @Json(name = "sessionToken") val sessionToken: String? = null,
    @Json(name = "languageCode") val languageCode: String = "ja",
    @Json(name = "locationBias") val locationBias: PlacesLocationBiasDto? = null
)

@JsonClass(generateAdapter = true)
data class PlacesStructuredFormatDto(
    @Json(name = "mainText") val mainText: PlacesLocalizedTextDto? = null,
    @Json(name = "secondaryText") val secondaryText: PlacesLocalizedTextDto? = null
)

@JsonClass(generateAdapter = true)
data class PlacesPredictionDto(
    @Json(name = "placeId") val placeId: String? = null,
    @Json(name = "text") val text: PlacesLocalizedTextDto? = null,
    @Json(name = "structuredFormat") val structuredFormat: PlacesStructuredFormatDto? = null,
    @Json(name = "types") val types: List<String>? = null
)

@JsonClass(generateAdapter = true)
data class PlacesSuggestionItemDto(
    @Json(name = "placePrediction") val placePrediction: PlacesPredictionDto? = null
)

@JsonClass(generateAdapter = true)
data class PlacesAutocompleteResponse(
    @Json(name = "suggestions") val suggestions: List<PlacesSuggestionItemDto>? = null
)

@JsonClass(generateAdapter = true)
data class PlacesSearchTextRequest(
    @Json(name = "textQuery") val textQuery: String,
    @Json(name = "languageCode") val languageCode: String = "ja",
    @Json(name = "maxResultCount") val maxResultCount: Int = 8,
    @Json(name = "locationBias") val locationBias: PlacesLocationBiasDto? = null
)

@JsonClass(generateAdapter = true)
data class PlacesPlaceDto(
    @Json(name = "id") val id: String? = null,
    @Json(name = "displayName") val displayName: PlacesLocalizedTextDto? = null,
    @Json(name = "formattedAddress") val formattedAddress: String? = null,
    @Json(name = "location") val location: PlacesLatLngDto? = null,
    @Json(name = "types") val types: List<String>? = null,
    @Json(name = "primaryTypeDisplayName") val primaryTypeDisplayName: PlacesLocalizedTextDto? = null
)

@JsonClass(generateAdapter = true)
data class PlacesSearchTextResponse(
    @Json(name = "places") val places: List<PlacesPlaceDto>? = null
)

interface GooglePlacesNewApi {
    @POST("v1/places:autocomplete")
    suspend fun autocomplete(
        @Header("X-Goog-Api-Key") apiKey: String,
        @Header("X-Goog-FieldMask") fieldMask: String = FIELD_MASK_AUTOCOMPLETE,
        @Body request: PlacesAutocompleteRequest
    ): PlacesAutocompleteResponse

    @GET("v1/places/{placeId}")
    suspend fun getPlace(
        @Header("X-Goog-Api-Key") apiKey: String,
        @Header("X-Goog-FieldMask") fieldMask: String,
        @Path("placeId") placeId: String,
        @Query("sessionToken") sessionToken: String? = null,
        @Query("languageCode") languageCode: String = "ja"
    ): PlacesPlaceDto

    @POST("v1/places:searchText")
    suspend fun searchText(
        @Header("X-Goog-Api-Key") apiKey: String,
        @Header("X-Goog-FieldMask") fieldMask: String = FIELD_MASK_SEARCH_TEXT,
        @Body request: PlacesSearchTextRequest
    ): PlacesSearchTextResponse

    companion object {
        // Strictly minimized FieldMasks (NO Enterprise fields: no rating, reviews, openingHours, phone, website, priceLevel, photos)
        const val FIELD_MASK_AUTOCOMPLETE =
            "suggestions.placePrediction.placeId,suggestions.placePrediction.text,suggestions.placePrediction.structuredFormat,suggestions.placePrediction.types"
        const val FIELD_MASK_DETAILS_SELECTION =
            "id,displayName,formattedAddress,location,types"
        const val FIELD_MASK_COORDINATES_ONLY =
            "id,location"
        const val FIELD_MASK_SEARCH_TEXT =
            "places.id,places.displayName,places.formattedAddress,places.location,places.types,places.primaryTypeDisplayName"
    }
}

sealed interface PlaceOutcome<out T> {
    data class Success<T>(val data: T, val usedFallbackNominatim: Boolean = false, val note: String? = null) : PlaceOutcome<T>
    data class QuotaExceeded(val message: String) : PlaceOutcome<Nothing>
    data class Error(val message: String) : PlaceOutcome<Nothing>
}

class PlacesSearchRepository(
    private val nominatimRepo: PlaceGeocodingRepository,
    private val quotaStore: PlacesQuotaStore = InMemoryPlacesQuotaStore(),
    private val apiKeyProvider: () -> String = { BuildConfig.PLACES_API_KEY }
) {
    private val placesApi: GooglePlacesNewApi by lazy {
        val client = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .build()
        val moshi = Moshi.Builder()
            .addLast(KotlinJsonAdapterFactory())
            .build()
        Retrofit.Builder()
            .baseUrl("https://places.googleapis.com/")
            .client(client)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(GooglePlacesNewApi::class.java)
    }

    fun hasValidPlacesApiKey(): Boolean {
        val key = apiKeyProvider().trim()
        return key.isNotEmpty() &&
            key != "YOUR_GOOGLE_PLACES_API_KEY" &&
            !key.startsWith("MY_")
    }

    suspend fun autocomplete(
        query: String,
        sessionToken: String,
        biasLat: Double?,
        biasLng: Double?
    ): PlaceOutcome<List<PlaceAutocompleteSuggestion>> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext PlaceOutcome.Success(emptyList())
        val apiKey = apiKeyProvider().trim()
        if (!hasValidPlacesApiKey()) {
            return@withContext PlaceOutcome.Success(emptyList(), usedFallbackNominatim = true, note = "Placesキー未設定のため検索確定時にNominatimを使用します")
        }
        if (!quotaStore.tryConsume(PlacesEndpointQuota.AUTOCOMPLETE)) {
            return@withContext PlaceOutcome.QuotaExceeded("本日の候補予測上限（320回）に達したため、検索確定（Nominatim含む）をご利用ください")
        }
        try {
            val bias = if (biasLat != null && biasLng != null) {
                PlacesLocationBiasDto(PlacesCircleDto(PlacesLatLngDto(biasLat, biasLng), 50_000.0))
            } else null
            val resp = placesApi.autocomplete(
                apiKey = apiKey,
                request = PlacesAutocompleteRequest(
                    input = trimmed,
                    sessionToken = sessionToken,
                    locationBias = bias
                )
            )
            val list = resp.suggestions.orEmpty().mapNotNull { item ->
                val p = item.placePrediction ?: return@mapNotNull null
                val pid = p.placeId?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val primary = p.structuredFormat?.mainText?.text?.takeIf { it.isNotBlank() }
                    ?: p.text?.text?.takeIf { it.isNotBlank() }
                    ?: return@mapNotNull null
                val secondary = p.structuredFormat?.secondaryText?.text.orEmpty()
                PlaceAutocompleteSuggestion(
                    placeId = pid,
                    primaryText = primary,
                    secondaryText = secondary,
                    typeLabel = PlaceDomainLogic.typeLabelFromGooglePlaceTypes(p.types)
                )
            }
            PlaceOutcome.Success(list)
        } catch (e: CancellationException) {
            throw e
        } catch (e: HttpException) {
            PlaceOutcome.Error("候補取得に失敗しました（HTTP ${e.code()}）")
        } catch (e: Exception) {
            PlaceOutcome.Error(e.localizedMessage ?: "候補取得中に通信エラーが発生しました")
        }
    }

    suspend fun getPlaceDetailsForSelection(
        placeId: String,
        sessionToken: String?
    ): PlaceOutcome<PlaceSearchResult> = withContext(Dispatchers.IO) {
        val apiKey = apiKeyProvider().trim()
        if (!hasValidPlacesApiKey()) {
            return@withContext PlaceOutcome.Error("PLACES_API_KEYが未設定です")
        }
        if (!quotaStore.tryConsume(PlacesEndpointQuota.DETAILS)) {
            return@withContext PlaceOutcome.QuotaExceeded("本日の場所詳細取得上限（320回）に達しました")
        }
        try {
            val dto = placesApi.getPlace(
                apiKey = apiKey,
                fieldMask = GooglePlacesNewApi.FIELD_MASK_DETAILS_SELECTION,
                placeId = placeId,
                sessionToken = sessionToken
            )
            val loc = dto.location ?: return@withContext PlaceOutcome.Error("選択した場所の座標を取得できませんでした")
            val short = dto.displayName?.text?.trim()?.takeIf { it.isNotEmpty() } ?: "選択した場所"
            val full = dto.formattedAddress?.trim()?.takeIf { it.isNotEmpty() } ?: short
            PlaceOutcome.Success(
                PlaceSearchResult(
                    displayName = full,
                    shortName = short,
                    latitude = loc.latitude,
                    longitude = loc.longitude,
                    googlePlaceId = dto.id ?: placeId,
                    source = PlaceSearchSource.GOOGLE_PLACES,
                    typeLabel = PlaceDomainLogic.typeLabelFromGooglePlaceTypes(dto.types)
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: HttpException) {
            PlaceOutcome.Error("場所詳細の取得に失敗しました（HTTP ${e.code()}）")
        } catch (e: Exception) {
            PlaceOutcome.Error(e.localizedMessage ?: "場所詳細取得中に通信エラーが発生しました")
        }
    }

    suspend fun refreshCoordinatesOnly(googlePlaceId: String): Result<Pair<Double, Double>> =
        withContext(Dispatchers.IO) {
            val apiKey = apiKeyProvider().trim()
            if (!hasValidPlacesApiKey()) {
                return@withContext Result.failure(IllegalStateException("PLACES_API_KEY未設定のため座標を再取得できません"))
            }
            if (!quotaStore.tryConsume(PlacesEndpointQuota.DETAILS)) {
                return@withContext Result.failure(IllegalStateException("本日の場所詳細取得上限に達したため座標を再取得できません"))
            }
            try {
                val dto = placesApi.getPlace(
                    apiKey = apiKey,
                    fieldMask = GooglePlacesNewApi.FIELD_MASK_COORDINATES_ONLY,
                    placeId = googlePlaceId
                )
                val loc = dto.location
                    ?: return@withContext Result.failure(IllegalStateException("Google Placesから座標を取得できませんでした"))
                Result.success(loc.latitude to loc.longitude)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    /**
     * Searches places via Google Places API (New) SearchText when key & daily quota permit,
     * falling back cleanly to Nominatim on missing key, quota exhaustion, or network/API error.
     */
    suspend fun searchPlacesWithFallback(
        query: String,
        biasLat: Double?,
        biasLng: Double?
    ): PlaceOutcome<List<PlaceSearchResult>> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext PlaceOutcome.Success(emptyList())

        var fallbackNote: String? = null
        if (!hasValidPlacesApiKey()) {
            fallbackNote = "PLACES_API_KEY未設定のためNominatimで検索しました"
        } else if (!quotaStore.tryConsume(PlacesEndpointQuota.SEARCH_TEXT)) {
            fallbackNote = "本日のGoogle Places検索上限（160回）に達したためNominatimで検索しました"
        } else {
            try {
                val bias = if (biasLat != null && biasLng != null) {
                    PlacesLocationBiasDto(PlacesCircleDto(PlacesLatLngDto(biasLat, biasLng), 50_000.0))
                } else null
                val resp = placesApi.searchText(
                    apiKey = apiKeyProvider().trim(),
                    request = PlacesSearchTextRequest(
                        textQuery = trimmed,
                        locationBias = bias
                    )
                )
                val now = System.currentTimeMillis()
                val mapped = resp.places.orEmpty().mapNotNull { dto ->
                    val loc = dto.location ?: return@mapNotNull null
                    val short = dto.displayName?.text?.trim()?.takeIf { it.isNotEmpty() } ?: trimmed
                    val full = dto.formattedAddress?.trim()?.takeIf { it.isNotEmpty() } ?: short
                    PlaceSearchResult(
                        displayName = full,
                        shortName = short,
                        latitude = loc.latitude,
                        longitude = loc.longitude,
                        googlePlaceId = dto.id,
                        source = PlaceSearchSource.GOOGLE_PLACES,
                        typeLabel = PlaceDomainLogic.typeLabelFromGooglePlaceTypes(
                            dto.types,
                            dto.primaryTypeDisplayName?.text
                        ),
                        fetchedAtEpochMillis = now
                    )
                }
                return@withContext PlaceOutcome.Success(mapped, usedFallbackNominatim = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: HttpException) {
                fallbackNote = "Google Places応答エラー（HTTP ${e.code()}）のためNominatimへ切替"
            } catch (_: Exception) {
                fallbackNote = "Google Places通信失敗のためNominatimへ切替"
            }
        }

        nominatimRepo.search(trimmed, biasLat, biasLng).fold(
            onSuccess = { list ->
                PlaceOutcome.Success(list, usedFallbackNominatim = true, note = fallbackNote)
            },
            onFailure = { err ->
                PlaceOutcome.Error(err.localizedMessage ?: "場所検索に失敗しました（ネットワークを確認してください）")
            }
        )
    }

    suspend fun reverseGeocode(lat: Double, lng: Double): Result<PlaceSearchResult> =
        nominatimRepo.reverse(lat, lng)
}
