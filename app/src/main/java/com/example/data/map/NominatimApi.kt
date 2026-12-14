package com.example.data.map

import com.example.model.PlaceSearchResult
import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.CancellationException
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.GET
import retrofit2.http.Query
import java.util.concurrent.TimeUnit

@JsonClass(generateAdapter = true)
data class NominatimPlaceDto(
    @Json(name = "display_name") val displayName: String? = null,
    @Json(name = "name") val name: String? = null,
    @Json(name = "lat") val lat: String? = null,
    @Json(name = "lon") val lon: String? = null
)

interface NominatimApiService {
    @GET("search")
    suspend fun searchPlaces(
        @Query("q") query: String,
        @Query("format") format: String = "json",
        @Query("limit") limit: Int = 6,
        @Query("accept-language") language: String = "ja,en"
    ): List<NominatimPlaceDto>

    @GET("reverse")
    suspend fun reverseGeocode(
        @Query("lat") latitude: Double,
        @Query("lon") longitude: Double,
        @Query("format") format: String = "json",
        @Query("accept-language") language: String = "ja,en"
    ): NominatimPlaceDto
}

class PlaceGeocodingRepository {
    private val service: NominatimApiService by lazy {
        val client = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val req = chain.request().newBuilder()
                    .header("User-Agent", "LinkPlanAndroid/1.0 (https://linkplan.app)")
                    .build()
                chain.proceed(req)
            }
            .build()

        val moshi = Moshi.Builder()
            .addLast(KotlinJsonAdapterFactory())
            .build()

        Retrofit.Builder()
            .baseUrl("https://nominatim.openstreetmap.org/")
            .client(client)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(NominatimApiService::class.java)
    }

    suspend fun search(query: String): Result<List<PlaceSearchResult>> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return Result.success(emptyList())
        return try {
            val dtos = service.searchPlaces(trimmed)
            val mapped = dtos.mapNotNull { dto ->
                val lat = dto.lat?.toDoubleOrNull() ?: return@mapNotNull null
                val lon = dto.lon?.toDoubleOrNull() ?: return@mapNotNull null
                val full = dto.displayName?.trim().orEmpty()
                val short = dto.name?.trim()?.takeIf { it.isNotEmpty() }
                    ?: full.split(",").firstOrNull()?.trim().orEmpty().ifEmpty { trimmed }
                PlaceSearchResult(
                    displayName = full.ifEmpty { short },
                    shortName = short,
                    latitude = lat,
                    longitude = lon
                )
            }
            Result.success(mapped)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun reverse(latitude: Double, longitude: Double): Result<PlaceSearchResult> {
        return try {
            val dto = service.reverseGeocode(latitude, longitude)
            val full = dto.displayName?.trim().orEmpty()
            val short = dto.name?.trim()?.takeIf { it.isNotEmpty() }
                ?: full.split(",").firstOrNull()?.trim().orEmpty()
                    .ifEmpty { "%.4f, %.4f".format(latitude, longitude) }
            Result.success(
                PlaceSearchResult(
                    displayName = full.ifEmpty { short },
                    shortName = short,
                    latitude = latitude,
                    longitude = longitude
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
