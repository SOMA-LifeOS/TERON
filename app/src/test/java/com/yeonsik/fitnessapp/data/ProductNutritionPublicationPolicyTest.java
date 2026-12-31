package com.yeonsik.fitnessapp.data;

import org.junit.Test;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public final class ProductNutritionPublicationPolicyTest {
    private static final String CATALOG_ID = "11111111-1111-4111-8111-111111111111";
    private static final String STANDARD_ID = "22222222-2222-4222-8222-222222222222";

    @Test
    public void allowsOnlyAnExactBasisMatch() {
        NutritionFood food = food(210, "g");

        assertNull(ProductNutritionPublicationPolicy.blockReason(
                food,
                product(210.0, "g")
        ));
        assertNull(ProductNutritionPublicationPolicy.blockReason(
                food,
                product(0.21, "kg")
        ));
    }

    @Test
    public void blocksTheObservedHatban210To130Mismatch() {
        String reason = ProductNutritionPublicationPolicy.blockReason(
                food(210, "g"),
                product(130.0, "g")
        );

        assertNotNull(reason);
        assertTrue(reason.contains("210g"));
        assertTrue(reason.contains("130g"));
    }

    @Test
    public void blocksPublicationWhenTheExactPackageCannotBeVerified() {
        assertNotNull(ProductNutritionPublicationPolicy.blockReason(food(210, "g"), null));
        assertNotNull(ProductNutritionPublicationPolicy.blockReason(
                food(210, "g"),
                product(null, null)
        ));
    }

    @Test
    public void acceptsPriceTraceEachForTheNutritionCountUnit() {
        assertNull(ProductNutritionPublicationPolicy.blockReason(
                food(1, "개"),
                product(1.0, "each")
        ));
    }

    private static NutritionFood food(double amount, String unit) {
        return NutritionFood.builder()
                .id("food-1")
                .ownerId("owner-1")
                .name("햇반")
                .brand("CJ")
                .kind(NutritionFood.KIND_EXTERNAL_MENU)
                .basis(amount, unit)
                .profile(NutritionProfile.builder()
                        .value(NutritionProfile.CALORIES_KCAL, 315.0)
                        .value(NutritionProfile.PROTEIN_GRAMS, 5.0)
                        .value(NutritionProfile.CARBS_GRAMS, 70.0)
                        .value(NutritionProfile.FAT_GRAMS, 1.5)
                        .value(NutritionProfile.SODIUM_MG, 10.0)
                        .value(NutritionProfile.SATURATED_FAT_GRAMS, 0.5)
                        .value(NutritionProfile.SUGARS_GRAMS, 0.0)
                        .build())
                .source("manual", null)
                .build();
    }

    private static ProductReadV1 product(Double amount, String unit) {
        return new ProductReadV1(
                CATALOG_ID,
                STANDARD_ID,
                "햇반",
                "CJ",
                "와마트",
                null,
                null,
                amount,
                unit,
                1
        );
    }
}
