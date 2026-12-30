package com.cloud123.app.data

import okhttp3.OkHttpClient

object ExtDirectHttpClient {
    val instance: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(6, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
            .callTimeout(16, java.util.concurrent.TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .dispatcher(okhttp3.Dispatcher().apply {
                maxRequests = 24
                maxRequestsPerHost = 8
            })
            .dns(object : okhttp3.Dns {
                override fun lookup(hostname: String): List<java.net.InetAddress> {
                    return runCatching {
                        java.net.InetAddress.getAllByName(hostname).toList()
                            .sortedByDescending { it is java.net.Inet6Address }
                    }.getOrDefault(emptyList())
                }
            })
            .build()
    }
}
