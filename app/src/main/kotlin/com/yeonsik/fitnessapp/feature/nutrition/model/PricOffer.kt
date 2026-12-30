package com.yeonsik.fitnessapp.feature.nutrition.model

import org.json.JSONObject
import java.time.LocalDate

/** An offer is a seller's observation. It never identifies a standard product or its nutrition. */
data class PricOffer(
    val sourceProductId: String,
    val name: String,
    val brand: String?,
    val packageLabel: String?,
    val priceKrw: Long?,
    val observedAt: String?
) {
    init {
        require(sourceProductId.matches(Regex("korean-military-px:welfare[.]mil[.]kr:shop:p_code:[A-Za-z0-9._-]{1,100}")))
        require(name.isNotBlank() && name.length <= 512)
        require(brand == null || brand.length <= 256)
        require(packageLabel == null || packageLabel.length <= 512)
        require(priceKrw == null || priceKrw in 0L..1_000_000_000L)
        if (observedAt != null) LocalDate.parse(observedAt.take(10))
    }

    fun snapshot() = JSONObject().put("sourceProductId", sourceProductId)
        .put("name", name).put("brand", brand).put("packageLabel", packageLabel)
        .put("priceKrw", priceKrw as Any?).put("observedAt", observedAt)
        .put("sourceLabel", SOURCE_LABEL)

    companion object {
        const val SOURCE_LABEL = "PRIC · 국군복지단 PX"

        fun fromSource(source: String?): PricOffer? = source?.takeIf { it.startsWith("{") }?.let {
            runCatching { from(JSONObject(it).getJSONObject("pric_offer")) }.getOrNull()
        }

        fun from(row: JSONObject): PricOffer {
            fun text(key: String): String? {
                if (row.isNull(key)) return null
                val value = row.get(key)
                require(value is String)
                return value.trim().takeIf(String::isNotEmpty)
            }
            fun integer(key: String): Long? {
                if (row.isNull(key)) return null
                val number = row.get(key)
                require(number is Number && number.toDouble() == number.toLong().toDouble())
                return number.toLong()
            }
            val label = text("sourceLabel")
            require(label == null || label == SOURCE_LABEL)
            val specification = text("packageLabel") ?: run {
                val value = row.opt("contentAmount") as? Number
                val unit = text("contentUnit")
                if (value != null && value.toDouble() > 0 && value.toDouble().isFinite() && unit != null) {
                    val count = integer("packageCount")?.takeIf { it > 1 }
                    "$value $unit" + (count?.let { " × $it" } ?: "")
                } else null
            }
            return PricOffer(checkNotNull(text("sourceProductId")), checkNotNull(text("name")),
                text("brand"), specification, integer("priceKrw"), text("observedAt"))
        }
    }
}
