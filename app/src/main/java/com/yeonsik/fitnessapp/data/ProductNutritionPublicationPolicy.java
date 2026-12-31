package com.yeonsik.fitnessapp.data;

/** Fail-closed checks performed before an owner can publish Nutrition to PriceTrace. */
public final class ProductNutritionPublicationPolicy {
    private ProductNutritionPublicationPolicy() {
    }

    public static String blockReason(NutritionFood food, ProductReadV1 exactProduct) {
        if (food == null) {
            return "공개할 영양정보를 찾지 못했습니다.";
        }
        if (exactProduct == null) {
            return "정확한 판매 규격 정보를 새로고침한 뒤 공개하세요.";
        }
        if (exactProduct.contentAmount == null || exactProduct.contentUnit == null) {
            return "선택한 PriceTrace 상품의 내용량이 확인되지 않아 공개할 수 없습니다.";
        }
        if (!NutritionUnit.areCompatible(food.basisUnit, exactProduct.contentUnit)) {
            return mismatchMessage(food, exactProduct);
        }

        double productAmount;
        try {
            productAmount = NutritionUnit.convert(
                    exactProduct.contentAmount,
                    exactProduct.contentUnit,
                    food.basisUnit
            );
        } catch (IllegalArgumentException error) {
            return mismatchMessage(food, exactProduct);
        }
        double tolerance = Math.max(0.001, Math.abs(food.basisAmount) * 0.0001);
        if (Math.abs(food.basisAmount - productAmount) > tolerance) {
            return mismatchMessage(food, exactProduct);
        }
        return null;
    }

    private static String mismatchMessage(NutritionFood food, ProductReadV1 exactProduct) {
        return "영양 기준량 " + NutritionCalculator.trim(food.basisAmount)
                + NutritionUnit.display(food.basisUnit)
                + "과 선택 규격 " + exactProduct.specificationLabel()
                + "이 일치하지 않습니다. 정확한 규격으로 연결을 바꾼 뒤 공개하세요.";
    }
}
