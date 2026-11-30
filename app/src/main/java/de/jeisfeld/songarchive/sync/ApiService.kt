package de.jeisfeld.songarchive.sync

import okhttp3.OkHttpClient
import okhttp3.ResponseBody
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.GET
import retrofit2.http.Query
import retrofit2.http.Streaming

interface ApiService {
    @GET("admin/download_data.php?fallback_chords=1")
    suspend fun fetchAllData(@Query("user") user: String? = null): SyncResponse

    @GET("admin/check_update.php?fallback_chords=1")
    suspend fun checkUpdate(@Query("user") user: String? = null): CheckUpdateResponse

    @Streaming
    @GET("admin/download_chord_fallbacks.php")
    suspend fun downloadChordFallbacks(@Query("user") user: String?, @Query("revision") revision: String): ResponseBody
}

object RetrofitClient {
    private val okHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .addInterceptor { chain ->
                val requestBuilder = chain.request().newBuilder()
                BasicAuthProvider.authorizationHeader?.let { header ->
                    requestBuilder.addHeader("Authorization", header)
                }
                chain.proceed(requestBuilder.build())
            }
            .build()
    }

    val api: ApiService by lazy {
        Retrofit.Builder()
            .baseUrl("https://heilsame-lieder.de/")
            .client(okHttpClient)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(ApiService::class.java)
    }

    val httpClient: OkHttpClient
        get() = okHttpClient
}

