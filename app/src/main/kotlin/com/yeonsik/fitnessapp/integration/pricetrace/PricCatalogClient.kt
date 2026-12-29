package com.yeonsik.fitnessapp.integration.pricetrace

import com.yeonsik.fitnessapp.BuildConfig
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL

/** Public read-only routes. Neither the SOMA session nor legacy project settings enter this client. */
class PricCatalogClient @JvmOverloads constructor(
    private val project: String = BuildConfig.SOMA_PROJECT_REF,
    private val transport: Transport = HttpTransport
) {
    enum class Route(val slug: String) {
        PRODUCTS("products"), OFFERS("offers"), BRANDS("brands"),
        RESTAURANTS("restaurants"), RESTAURANT("restaurant"), MENUS("menus")
    }

    data class Request(val url: String, val headers: Map<String, String>, val body: String)
    fun interface Transport {
        @Throws(Exception::class)
        fun post(request: Request): String
    }

    val isAvailable get() = project.matches(Regex("[a-z0-9]{20}"))

    @Throws(Exception::class)
    fun post(route: Route, arguments: JSONObject): String {
        check(isAvailable) { "현재 상품 검색을 사용할 수 없습니다." }
        val payload = arguments.toString()
        require(payload.toByteArray().size <= 4096) { "검색어를 줄여 다시 시도하세요." }
        val request = Request(
            "https://$project.supabase.co/functions/v1/soma-pric/v1/catalog/${route.slug}",
            mapOf("Content-Type" to "application/json; charset=utf-8", "Accept" to "application/json"),
            payload
        )
        return transport.post(request).also {
            if (it.isBlank()) throw IOException("검색 결과를 확인하지 못했습니다. 다시 시도하세요.")
        }
    }

    private object HttpTransport : Transport {
        private const val MAX_BYTES = 2_097_152

        override fun post(request: Request): String {
            val connection = URL(request.url).openConnection(Proxy.NO_PROXY) as HttpURLConnection
            try {
                connection.requestMethod = "POST"
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                connection.connectTimeout = 10_000
                connection.readTimeout = 15_000
                request.headers.forEach(connection::setRequestProperty)
                val bytes = request.body.toByteArray(Charsets.UTF_8)
                connection.doOutput = true
                connection.setFixedLengthStreamingMode(bytes.size)
                connection.outputStream.use { it.write(bytes) }
                if (connection.responseCode != 200 || connection.contentLengthLong > MAX_BYTES) {
                    throw IOException("상품 정보를 불러오지 못했습니다.")
                }
                return connection.inputStream.use { input ->
                    val result = ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        if (result.size() + count > MAX_BYTES) throw IOException("검색 결과가 너무 큽니다.")
                        result.write(buffer, 0, count)
                    }
                    result.toString(Charsets.UTF_8.name())
                }
            } finally {
                connection.disconnect()
            }
        }
    }
}
