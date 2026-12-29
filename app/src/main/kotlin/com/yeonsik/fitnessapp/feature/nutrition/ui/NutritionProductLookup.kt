package com.yeonsik.fitnessapp.feature.nutrition.ui

import com.yeonsik.fitnessapp.data.NutritionProfile
import com.yeonsik.fitnessapp.data.ProductReadV1
import com.yeonsik.fitnessapp.feature.nutrition.model.PricOffer
import org.json.JSONArray
import org.json.JSONObject

/** Read-only product lookup; selection and registration remain owned by the editor. */
interface NutritionProductLookup {
    fun search(query: String): List<ProductReadV1>
    fun offers(query: String): List<PricOffer> = emptyList()
    fun nutrition(product: ProductReadV1): ProductNutritionPreview? = null
}

internal data class ProductSearch(
    val products: List<ProductReadV1>,
    val offers: List<PricOffer>,
    val warning: String?
)

// An unavailable source must not hide valid results from the other catalog.
internal fun NutritionProductLookup.lookup(query: String): ProductSearch {
    val products = runCatching { search(query) }
    val sellers = runCatching { offers(query) }
    val warning = when {
        products.isFailure && sellers.isFailure -> "검색에 실패했습니다. 다시 시도하거나 직접 입력하세요."
        products.isFailure -> "표준 제품을 불러오지 못했습니다. 다시 검색할 수 있습니다."
        sellers.isFailure -> "판매처 상품을 불러오지 못했습니다. 다시 검색할 수 있습니다."
        else -> null
    }
    return ProductSearch(products.getOrNull().orEmpty(), sellers.getOrNull().orEmpty(), warning)
}

data class ProductNutritionPreview(val basisAmount: Double, val basisUnit: String, val profile: NutritionProfile)

data class NutritionProductPickerState(
    val query: String = "",
    val results: List<ProductReadV1> = emptyList(),
    val selected: ProductReadV1? = null,
    val offers: List<PricOffer> = emptyList(),
    val offer: PricOffer? = null,
    val manualFields: Map<FoodEntryField, String> = emptyMap(),
    val manualUnit: String = "",
    val manualPackageAmount: String = "",
    val searched: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
    val notice: String? = null
) {
    val selectedName get() = selected != null || offer != null
    val selectedBrand get() = selected != null || offer?.brand != null
}

/** Save only contract values, including every child of a grouped standard-product result. */
internal object NutritionProductDraftCodec {
    fun encode(product: ProductReadV1): String = JSONArray().apply {
        product.exactCatalogVariants().forEach { item ->
            put(JSONObject().apply {
                put("catalogProductId", item.catalogProductId); put("standardProductId", item.standardProductId)
                put("name", item.name); put("brand", item.brand)
                put("manufacturerName", item.manufacturerName); put("subBrandName", item.subBrandName)
                put("sellerName", item.sellerName); put("latestObservedPriceKrw", item.latestObservedPriceKrw as Any?)
                put("observedAt", item.observedAt); put("revision", item.revision)
                put("contentAmount", item.contentAmount as Any?); put("contentUnit", item.contentUnit); put("packageCount", item.packageCount as Any?)
            })
        }
    }.toString()

    fun decode(value: String?): ProductReadV1? = value?.let { encoded -> runCatching {
        val rows = JSONArray(encoded)
        require(rows.length() in 1..1000)
        val products = (0 until rows.length()).map { index ->
            val row = rows.getJSONObject(index)
            ProductReadV1.fromMap(row.keys().asSequence().associateWith { key -> row.opt(key).takeUnless { it == JSONObject.NULL } })
        }
        require(products.size == 1 || (products.map { it.standardProductId }.distinct().size == 1 && products.first().standardProductId != null))
        if (products.size == 1) products.single() else ProductReadV1.search(products, "", 1).single()
    }.getOrNull() }
}
