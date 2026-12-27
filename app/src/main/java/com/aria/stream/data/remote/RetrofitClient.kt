package com.aria.stream.data.remote

import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory

object RetrofitClient {
    val aniSkipService: AniSkipService by lazy {
        Retrofit.Builder()
            .baseUrl("https://api.aniskip.com/")
            .client(HttpClients.gated)
            .addConverterFactory(MoshiConverterFactory.create())
            .build()
            .create(AniSkipService::class.java)
    }
}
