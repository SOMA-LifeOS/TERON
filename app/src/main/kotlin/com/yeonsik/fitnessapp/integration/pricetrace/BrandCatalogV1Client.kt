package com.yeonsik.fitnessapp.integration.pricetrace

import com.yeonsik.fitnessapp.feature.nutrition.model.PriceTraceBrandRow
import com.yeonsik.fitnessapp.feature.nutrition.model.PriceTraceBrandSelection
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

class BrandCatalogV1Client @JvmOverloads constructor(private val catalog: PricCatalogClient = PricCatalogClient()) {
    val isAvailable get() = catalog.isAvailable

    @Throws(Exception::class)
    fun search(query: String?, limit: Int, offset: Int): List<PriceTraceBrandRow> {
        require(limit in 20..50 && offset >= 0) { "Invalid Brand page" }
        val args = JSONObject().put("p_query", query?.trim()?.takeIf { it.isNotEmpty() } ?: JSONObject.NULL)
            .put("p_limit", limit).put("p_offset", offset)
        val body = try { catalog.post(PricCatalogClient.Route.BRANDS, args) } catch (error: Exception) {
            throw IOException("브랜드를 불러오지 못했습니다. 연결을 확인하고 다시 시도하세요.", error)
        }
        return try { parse(body).also { require(it.size <= limit) } } catch (error: Exception) {
            throw IOException("브랜드 응답을 확인하지 못했습니다.", error)
        }
    }

    companion object {
        private val FIELDS = setOf("brand_id", "canonical_name", "parent_brand_id", "parent_canonical_name",
            "matched_name", "match_kind", "logo_url", "official_site_url")

        @JvmStatic
        fun parse(body: String): List<PriceTraceBrandRow> {
            val rows = JSONArray(body)
            return (0 until rows.length()).map { index ->
                val row = rows.getJSONObject(index)
                require(row.keys().asSequence().toSet() == FIELDS) { "Unexpected Brand wire fields" }
                val selection = PriceTraceBrandSelection(text(row, "brand_id"), text(row, "canonical_name"),
                    nullableText(row, "parent_brand_id"), nullableText(row, "parent_canonical_name"))
                val kind = text(row, "match_kind")
                require(kind == "canonical" || kind == "alias")
                PriceTraceBrandRow(selection, text(row, "matched_name"), kind,
                    nullableText(row, "logo_url"), nullableText(row, "official_site_url"))
            }
        }

        private fun text(row: JSONObject, key: String): String {
            val value = row.get(key)
            require(value is String && value.isNotBlank()) { "Invalid Brand $key" }
            return value
        }
        private fun nullableText(row: JSONObject, key: String): String? = if (row.isNull(key)) null else text(row, key)
    }
}
