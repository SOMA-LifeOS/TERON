package com.yeonsik.fitnessapp.feature.nutrition.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.yeonsik.fitnessapp.core.ui.*
import com.yeonsik.fitnessapp.feature.nutrition.model.PricOffer
import java.text.NumberFormat
import java.util.Locale

/** Plain rendering boundary: lookup, drafts and registration belong to the controller. */
@Composable
internal fun NutritionProductPicker(state: NutritionProductPickerState, actions: NutritionEditorActions,
    enabled: Boolean, modifier: Modifier = Modifier) {
    val focus = LocalFocusManager.current
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("제품 찾기", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        if (!state.selectedName) {
            val search = { focus.clearFocus(); actions.searchProducts() }
            AppTextField(state.query, actions::updateProductQuery, Modifier.fillMaxWidth().testTag("nutrition-product-query"),
                enabled = enabled, label = { Text("제품명 또는 브랜드") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { if (enabled && !state.loading) search() }))
            AppOutlinedButton(search, Modifier.fillMaxWidth().testTag("nutrition-product-search"),
                enabled = enabled && !state.loading && state.query.isNotBlank()) {
                Text(if (state.loading) "검색 중…" else "제품 검색")
            }
        }
        if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        state.error?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
        val found = state.results.isNotEmpty() || state.offers.isNotEmpty()
        if (state.searched && !state.selectedName && !state.loading && state.error == null) {
            if (state.notice != null) {
                Text(state.notice, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            } else if (!found) {
                Text("일치하는 제품이 없습니다. 다른 이름으로 검색하거나 직접 입력하세요.", style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (found) Column(Modifier.fillMaxWidth().heightIn(max = 280.dp)
            .verticalScroll(rememberScrollState()).testTag("nutrition-product-results"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.results.isNotEmpty()) Text("표준 제품", style = MaterialTheme.typography.labelLarge)
            state.results.forEach { product ->
                AppOutlinedButton({ focus.clearFocus(); actions.selectProduct(product) },
                    Modifier.fillMaxWidth().testTag("nutrition-product-${product.standardProductId ?: product.catalogProductId}"),
                    enabled = enabled && !state.loading) { Text(product.standardProductLabel(), Modifier.fillMaxWidth()) }
            }
            if (state.offers.isNotEmpty()) {
                Text("판매처 상품", style = MaterialTheme.typography.labelLarge)
                Text(PricOffer.SOURCE_LABEL, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            state.offers.forEachIndexed { index, offer ->
                AppOutlinedButton({ focus.clearFocus(); actions.selectOffer(offer) },
                    Modifier.fillMaxWidth().testTag("nutrition-offer-$index"), enabled = enabled && !state.loading) {
                    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        Text(offer.name, style = MaterialTheme.typography.bodyLarge)
                        OfferDescription(offer)
                    }
                }
            }
        }
        state.selected?.let { product ->
            Text("선택됨 · ${product.standardProductLabel()}", Modifier.testTag("nutrition-product-selected"),
                style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            listOfNotNull(product.manufacturerName?.let { "제조회사 · $it" }, product.subBrandName?.let { "서브브랜드 · $it" })
                .forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
            state.notice?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        }
        state.offer?.let { offer ->
            Text(offer.name, Modifier.testTag("nutrition-offer-selected"), style = MaterialTheme.typography.titleMedium)
            Text(PricOffer.SOURCE_LABEL, style = MaterialTheme.typography.labelLarge)
            OfferDescription(offer)
            Text("판매처 정보만 연결됩니다. 용량과 영양정보는 제품 라벨을 확인해 입력하세요.",
                style = MaterialTheme.typography.bodyMedium)
        }
        if (state.selectedName) AppOutlinedButton({ focus.clearFocus(); actions.clearProductSelection() },
            Modifier.fillMaxWidth().testTag("nutrition-product-clear"), enabled = enabled) { Text("선택 해제 · 직접 입력") }
    }
}

@Composable
private fun OfferDescription(offer: PricOffer) {
    val amount = offer.priceKrw?.let { NumberFormat.getIntegerInstance(Locale.KOREA).format(it) + "원" }
    val label = listOfNotNull(offer.brand, offer.packageLabel, amount, offer.observedAt?.let { it.take(10) + " 확인" })
        .joinToString(" · ")
    if (label.isNotEmpty()) Text(label, style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}
