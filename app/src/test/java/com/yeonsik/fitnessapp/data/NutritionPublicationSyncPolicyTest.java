package com.yeonsik.fitnessapp.data;

import org.junit.Test;

import static org.junit.Assert.assertTrue;

public final class NutritionPublicationSyncPolicyTest {
    @Test
    public void ordinarySyncNeverPushesPublishedNutritionRows() {
        assertTrue(NutritionCatalogRepository.publicationSafePushWhere("nutrition_foods")
                .contains("visibility = 'private'"));
        assertTrue(NutritionCatalogRepository.publicationSafePushWhere(
                "nutrition_food_nutrients"
        ).contains("parent.visibility = 'private'"));
        assertTrue(NutritionCatalogRepository.publicationSafePushWhere(
                "nutrition_food_components"
        ).contains("parent.visibility = 'private'"));
    }

    @Test
    public void ordinarySyncDoesNotChangeLinksForPublishedFoods() {
        String where = NutritionCatalogRepository.publicationSafePushWhere(
                "product_nutrition_links"
        );
        assertTrue(where.contains("owner_id = ?"));
        assertTrue(where.contains("parent.visibility = 'private'"));
    }

    @Test
    public void publicationUsesTheTrustedEdgeFunctionInsteadOfTheOwnerRpc() {
        assertTrue(NutritionCatalogRepository.PRODUCT_NUTRITION_PUBLICATION_FUNCTION_PATH
                .equals("/functions/v1/publish-product-nutrition"));
    }
}
