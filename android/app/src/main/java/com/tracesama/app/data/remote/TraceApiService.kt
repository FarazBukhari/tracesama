package com.tracesama.app.data.remote

import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.Part
import retrofit2.http.Path
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

interface TraceApiService {
    @GET("health")
    suspend fun getHealth(): HealthDto

    @GET("network/egress-check")
    suspend fun checkEgress(): EgressCheckDto

    @POST("jobs/extract")
    suspend fun extractFromUrl(@Body body: ExtractUrlRequestDto): JobResponseDto

    @Multipart
    @POST("jobs/extract")
    suspend fun extractFromFile(
        @Part file: MultipartBody.Part,
        @Part("mode") mode: RequestBody,
        @Part("interval_seconds") intervalSeconds: RequestBody,
        @Part("scene_threshold") sceneThreshold: RequestBody,
        @Part("max_frames") maxFrames: RequestBody,
        @Part("phash_threshold") phashThreshold: RequestBody,
        @Part("dhash_threshold") dhashThreshold: RequestBody,
        @Part("auto_search") autoSearch: RequestBody,
        @Part("provider") provider: RequestBody,
    ): JobResponseDto

    @GET("jobs/{id}")
    suspend fun getJob(@Path("id") jobId: String): JobResponseDto

    @POST("jobs/{id}/search")
    suspend fun searchJob(
        @Path("id") jobId: String,
        @Body body: SearchJobRequestDto,
    ): JobResponseDto
}

/**
 * Rewrites request scheme/host/port dynamically so switching between a public URL
 * and Tailscale MagicDNS (e.g. http://sama-server:8000) takes effect immediately.
 */
class DynamicBaseUrlHolder(initialBaseUrl: String) {
    private val ref = AtomicReference(normalizeBaseUrl(initialBaseUrl))

    fun current(): String = ref.get()

    fun update(rawUrl: String) {
        ref.set(normalizeBaseUrl(rawUrl))
    }

    fun resolveAbsolute(pathOrUrl: String): String {
        if (pathOrUrl.startsWith("http://") || pathOrUrl.startsWith("https://")) {
            return pathOrUrl
        }
        val base = current().trimEnd('/')
        val rel = pathOrUrl.trimStart('/')
        return "$base/$rel"
    }

    val interceptor: Interceptor = Interceptor { chain ->
        val original = chain.request()
        val parsed = current().toHttpUrlOrNull()
        if (parsed == null) {
            return@Interceptor chain.proceed(original)
        }
        val rebuiltUrl = original.url.newBuilder()
            .scheme(parsed.scheme)
            .host(parsed.host)
            .port(parsed.port)
            .build()
        val updatedRequest = original.newBuilder().url(rebuiltUrl).build()
        chain.proceed(updatedRequest)
    }

    companion object {
        fun normalizeBaseUrl(raw: String): String {
            val trimmed = raw.trim().ifBlank { "http://sama-server:8000" }
            val withScheme = if (
                trimmed.startsWith("http://") || trimmed.startsWith("https://")
            ) {
                trimmed
            } else {
                "http://$trimmed"
            }
            return withScheme.trimEnd('/') + "/"
        }
    }
}

object TraceApiFactory {
    val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
    }

    fun createHttpClient(baseUrlHolder: DynamicBaseUrlHolder): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(baseUrlHolder.interceptor)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(180, TimeUnit.SECONDS)
            .writeTimeout(180, TimeUnit.SECONDS)
            .build()

    fun create(baseUrlHolder: DynamicBaseUrlHolder, client: OkHttpClient = createHttpClient(baseUrlHolder)): TraceApiService {
        val retrofit = Retrofit.Builder()
            .baseUrl("http://localhost:8000/")
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()

        return retrofit.create(TraceApiService::class.java)
    }
}
