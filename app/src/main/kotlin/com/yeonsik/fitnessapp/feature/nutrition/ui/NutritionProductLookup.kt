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
    val error: String?,
    val notice: String?
)

// An unavailable source must not hide valid results from the other catalog.
internal fun NutritionProductLookup.lookup(query: String): ProductSearch {
    val products = runCatching { search(query) }
    val sellers = runCatching { offers(query) }
    val rows = products.getOrNull().orEmpty()
    val offers = sellers.getOrNull().orEmpty()
    val failed = products.isFailure && sellers.isFailure
    val notice = when {
        failed -> null
        products.isFailure && offers.isNotEmpty() -> "판매처 상품만 표시하고 있어요."
        sellers.isFailure && rows.isNotEmpty() -> "표준 제품만 표시하고 있어요."
        products.isFailure -> "일치하는 판매처 상품이 없습니다. 표준 제품은 잠시 후 다시 검색하세요."
        sellers.isFailure -> "일치하는 표준 제품이 없습니다. 판매처 상품은 잠시 후 다시 검색하세요."
        else -> null
    }
    return ProductSearch(rows, offers,
        if (failed) "검색에 실패했습니다. 다시 시도하거나 직접 입력하세요." else null, notice)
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
