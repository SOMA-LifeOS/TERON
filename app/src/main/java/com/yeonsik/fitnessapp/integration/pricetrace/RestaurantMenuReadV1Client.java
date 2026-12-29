package com.yeonsik.fitnessapp.integration.pricetrace;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/** Read-only consumer for PriceTrace menu queries and legacy directory/detail contracts. */
public final class RestaurantMenuReadV1Client {
    private static final String CONTRACT_NAMESPACE = "pricetrace";
    private final PricCatalogClient catalog;

    public RestaurantMenuReadV1Client() { this(new PricCatalogClient()); }

    public RestaurantMenuReadV1Client(PricCatalogClient catalog) { this.catalog = catalog; }

    public List<DiningTarget> searchDiningTargets(String query) throws Exception {
        String trimmed = query == null ? "" : query.trim();
        if (trimmed.isEmpty()) throw new IllegalArgumentException("식당 또는 메뉴 이름을 입력하세요.");
        JSONObject arguments = new JSONObject();
        arguments.put("p_restaurant_id", JSONObject.NULL);
        arguments.put("p_catalog_product_id", JSONObject.NULL);
        arguments.put("p_query", trimmed);
        arguments.put("p_limit", 50);
        return RestaurantMenuReadV1Parser.parse(catalog.post(PricCatalogClient.Route.MENUS, arguments));
    }

    public List<RestaurantSummary> searchRestaurants(String query) throws Exception {
        JSONObject arguments = new JSONObject();
        arguments.put("p_query", query == null || query.trim().isEmpty()
                ? JSONObject.NULL : query.trim());
        arguments.put("p_limit", 50);
        JSONObject payload = new JSONObject(catalog.post(PricCatalogClient.Route.RESTAURANTS, arguments));
        requireContract(payload, "restaurant-directory.v1");
        JSONArray rows = payload.optJSONArray("restaurants");
        if (rows == null) {
            throw new IOException("PriceTrace 식당 목록 응답에 restaurants가 없습니다.");
        }
        List<RestaurantSummary> result = new ArrayList<>();
        for (int index = 0; index < rows.length(); index++) {
            JSONObject row = rows.optJSONObject(index);
            if (row == null) {
                throw new IOException("PriceTrace 식당 목록 항목이 올바르지 않습니다.");
            }
            JSONObject restaurant = requiredObject(row, "restaurant");
            result.add(new RestaurantSummary(
                    requiredUuid(restaurant, "id"),
                    requiredText(restaurant, "brand"),
                    parseLocations(row.optJSONArray("locations"))
            ));
        }
        return Collections.unmodifiableList(result);
    }

    public RestaurantDetail loadRestaurant(String restaurantId) throws Exception {
        String requestedId = requireUuid(restaurantId);
        JSONObject arguments = new JSONObject();
        arguments.put("p_restaurant_id", requestedId);
        JSONObject payload = new JSONObject(catalog.post(PricCatalogClient.Route.RESTAURANT, arguments));
        requireContract(payload, "restaurant-detail.v1");
        JSONObject restaurant = requiredObject(payload, "restaurant");
        String responseId = requiredUuid(restaurant, "id");
        if (!requestedId.equals(responseId)) {
            throw new IOException("PriceTrace 식당 상세 응답의 identity가 요청과 다릅니다.");
        }
        JSONArray menus = payload.optJSONArray("menus");
        if (menus == null) {
            throw new IOException("PriceTrace 식당 상세 응답에 menus가 없습니다.");
        }
        List<RestaurantMenu> parsedMenus = new ArrayList<>();
        for (int index = 0; index < menus.length(); index++) {
            JSONObject menu = menus.optJSONObject(index);
            if (menu == null) {
                throw new IOException("PriceTrace 메뉴 항목이 올바르지 않습니다.");
            }
            parsedMenus.add(new RestaurantMenu(
                    requiredUuid(menu, "id"),
                    requiredUuid(menu, "catalogProductId"),
                    requiredText(menu, "name")
            ));
        }
        return new RestaurantDetail(
                responseId,
                requiredText(restaurant, "brand"),
                parseLocations(payload.optJSONArray("locations")),
                Collections.unmodifiableList(parsedMenus)
        );
    }

    private static void requireContract(JSONObject payload, String expected) throws IOException {
        if (!expected.equals(payload.optString("schemaVersion", ""))
                || !CONTRACT_NAMESPACE.equals(payload.optString("namespace", ""))) {
            throw new IOException("지원하지 않는 PriceTrace 식당 계약입니다.");
        }
    }

    private static List<RestaurantLocation> parseLocations(JSONArray rows) throws IOException {
        if (rows == null) {
            return Collections.emptyList();
        }
        List<RestaurantLocation> locations = new ArrayList<>();
        for (int index = 0; index < rows.length(); index++) {
            JSONObject row = rows.optJSONObject(index);
            if (row == null) {
                throw new IOException("PriceTrace 지점 항목이 올바르지 않습니다.");
            }
            locations.add(new RestaurantLocation(
                    requiredUuid(row, "id"),
                    optionalText(row, "locationLabel"),
                    optionalText(row, "sourceLabel"),
                    optionalText(row, "sourceRestaurantCode")
            ));
        }
        return Collections.unmodifiableList(locations);
    }

    private static JSONObject requiredObject(JSONObject parent, String key) throws IOException {
        JSONObject value = parent.optJSONObject(key);
        if (value == null) {
            throw new IOException("PriceTrace 응답에 " + key + "가 없습니다.");
        }
        return value;
    }

    private static String requiredUuid(JSONObject object, String key) throws IOException {
        return requireUuid(object.optString(key, ""));
    }

    private static String requireUuid(String value) throws IOException {
        String normalized = value == null ? "" : value.trim();
        try {
            return UUID.fromString(normalized).toString();
        } catch (IllegalArgumentException error) {
            throw new IOException("PriceTrace 식별자가 UUID가 아닙니다.", error);
        }
    }

    private static String requiredText(JSONObject object, String key) throws IOException {
        String value = object.optString(key, "").trim();
        if (value.isEmpty()) {
            throw new IOException("PriceTrace 응답에 " + key + "가 없습니다.");
        }
        return value;
    }

    private static String optionalText(JSONObject object, String key) {
        String value = object.optString(key, "").trim();
        return value.isEmpty() ? null : value;
    }

    public static final class DiningTarget {
        public final String restaurantId;
        public final String restaurantName;
        public final List<RestaurantLocation> locations;
        public final String restaurantMenuId;
        public final String menuName;
        public final String catalogProductId;

        DiningTarget(String restaurantId, String restaurantName, List<RestaurantLocation> locations,
                     String restaurantMenuId, String menuName, String catalogProductId) {
            this.restaurantId = restaurantId;
            this.restaurantName = restaurantName;
            this.locations = locations;
            this.restaurantMenuId = restaurantMenuId;
            this.menuName = menuName;
            this.catalogProductId = catalogProductId;
        }
    }

    public static final class RestaurantSummary {
        public final String restaurantId;
        public final String restaurantName;
        public final List<RestaurantLocation> locations;

        private RestaurantSummary(String restaurantId, String restaurantName,
                                   List<RestaurantLocation> locations) {
            this.restaurantId = restaurantId;
            this.restaurantName = restaurantName;
            this.locations = locations;
        }
    }

    public static final class RestaurantDetail {
        public final String restaurantId;
        public final String restaurantName;
        public final List<RestaurantLocation> locations;
        public final List<RestaurantMenu> menus;

        private RestaurantDetail(String restaurantId, String restaurantName,
                                 List<RestaurantLocation> locations,
                                 List<RestaurantMenu> menus) {
            this.restaurantId = restaurantId;
            this.restaurantName = restaurantName;
            this.locations = locations;
            this.menus = menus;
        }
    }

    public static final class RestaurantLocation {
        public final String restaurantLocationId;
        public final String branchName;
        /** Location-data provenance mapped from PriceTrace sourceLabel. */
        public final String locationSourceNamespace;
        /**
         * @deprecated Use {@link #locationSourceNamespace}; retained for source compatibility.
         */
        @Deprecated
        public final String sourceNamespace;
        public final String sourceLocationCode;

        RestaurantLocation(
                String restaurantLocationId,
                String branchName,
                String locationSourceNamespace,
                String sourceLocationCode
        ) {
            this.restaurantLocationId = restaurantLocationId;
            this.branchName = branchName;
            this.locationSourceNamespace = locationSourceNamespace;
            this.sourceNamespace = locationSourceNamespace;
            this.sourceLocationCode = sourceLocationCode;
        }
    }

    public static final class RestaurantMenu {
        public final String restaurantMenuId;
        public final String catalogProductId;
        public final String menuName;

        private RestaurantMenu(String restaurantMenuId, String catalogProductId, String menuName) {
            this.restaurantMenuId = restaurantMenuId;
            this.catalogProductId = catalogProductId;
            this.menuName = menuName;
        }
    }
}
