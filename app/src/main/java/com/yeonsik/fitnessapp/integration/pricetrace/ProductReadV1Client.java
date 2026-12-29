package com.yeonsik.fitnessapp.integration.pricetrace;

import com.yeonsik.fitnessapp.feature.nutrition.model.PricOffer;
import com.yeonsik.fitnessapp.data.ProductReadV1;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.util.HashSet;
import java.util.Set;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Product identities and seller offers have separate contracts and storage. */
public final class ProductReadV1Client {
    private final PricCatalogClient catalog;

    public ProductReadV1Client() { this(new PricCatalogClient()); }

    public ProductReadV1Client(PricCatalogClient catalog) { this.catalog = catalog; }

    public List<PricOffer> searchOffers(String query) throws Exception {
        String term = query == null ? "" : query.trim();
        if (term.isEmpty()) throw new IllegalArgumentException("검색할 제품 이름을 입력하세요.");
        JSONObject args = new JSONObject().put("p_query", term).put("p_limit", 30);
        String body = catalog.post(PricCatalogClient.Route.OFFERS, args);
        JSONArray offers = new JSONObject(body).getJSONArray("offers");
        if (offers.length() > 30) throw new IOException("판매처 상품 응답을 확인할 수 없습니다.");
        List<PricOffer> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < offers.length(); i++) {
            PricOffer offer = PricOffer.Companion.from(offers.getJSONObject(i));
            if (seen.add(offer.getSourceProductId())) result.add(offer);
        }
        return result;
    }

    public List<ProductReadV1> searchProducts(String query) throws Exception {
        return ProductReadV1.search(fetch(null, query, 50), query, 50);
    }

    public ProductReadV1 findProduct(String catalogProductId) throws Exception {
        List<ProductReadV1> products = fetch(catalogProductId, null, 1);
        if (products.isEmpty()) {
            return null;
        }
        ProductReadV1 product = products.get(0);
        if (!product.catalogProductId.equals(catalogProductId)) {
            throw new IllegalStateException(
                    "product-read.v1 RPC가 요청하지 않은 catalogProductId를 반환했습니다."
            );
        }
        return product;
    }

    private List<ProductReadV1> fetch(
            String catalogProductId,
            String query,
            int limit
    ) throws Exception {
        JSONObject arguments = new JSONObject();
        arguments.put("p_catalog_product_id", catalogProductId == null ? JSONObject.NULL : catalogProductId);
        arguments.put("p_query", query == null || query.trim().isEmpty() ? JSONObject.NULL : query.trim());
        arguments.put("p_limit", Math.max(1, Math.min(limit, 100)));
        String body = catalog.post(PricCatalogClient.Route.PRODUCTS, arguments);
        List<ProductReadV1> products = ProductReadV1.fromContractMap(toMap(new JSONObject(body)));
        if (products.size() > limit) throw new IOException("상품 응답 개수를 확인할 수 없습니다.");
        return products;
    }

    private static Map<String, Object> toMap(JSONObject row) {
        Map<String, Object> values = new LinkedHashMap<>();
        Iterator<String> keys = row.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            values.put(key, toValue(row.opt(key)));
        }
        return values;
    }

    private static List<Object> toList(JSONArray array) {
        List<Object> values = new ArrayList<>();
        for (int index = 0; index < array.length(); index++) {
            values.add(toValue(array.opt(index)));
        }
        return values;
    }

    private static Object toValue(Object value) {
        if (value == null || value == JSONObject.NULL) {
            return null;
        }
        if (value instanceof JSONObject) {
            return toMap((JSONObject) value);
        }
        if (value instanceof JSONArray) {
            return toList((JSONArray) value);
        }
        return value;
    }
}
