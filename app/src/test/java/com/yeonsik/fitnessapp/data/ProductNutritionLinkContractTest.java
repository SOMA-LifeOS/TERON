package com.yeonsik.fitnessapp.data;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class ProductNutritionLinkContractTest {
    @Test
    public void nutritionSyncAllowsLinkMetadataButNeverMealRecords() {
        assertTrue(NutritionCatalogRepository.CATALOG_TABLES.contains("product_nutrition_links"));
        assertFalse(NutritionCatalogRepository.CATALOG_TABLES.contains("meal_records"));
        assertFalse(NutritionCatalogRepository.CATALOG_TABLES.contains("meal_record_items"));
        assertTrue(Arrays.asList(NutritionCatalogRepository.PRODUCT_LINK_SYNC_COLUMNS)
                .contains("catalog_product_id"));
        assertTrue(Arrays.asList(NutritionCatalogRepository.PRODUCT_LINK_SYNC_COLUMNS)
                .contains("standard_product_id"));
        assertTrue(Arrays.asList(NutritionCatalogRepository.PRODUCT_LINK_SYNC_COLUMNS)
                .contains("product_contract_version"));
        assertFalse(Arrays.asList(NutritionCatalogRepository.PRODUCT_LINK_SYNC_COLUMNS)
                .contains("latest_price_krw"));
    }

    @Test
    public void migrationContainsRlsApprovalAndReadContractBoundaries() throws Exception {
        String sql = new String(Files.readAllBytes(findMigration()), StandardCharsets.UTF_8);

        assertTrue(sql.contains("create table if not exists public.product_nutrition_links"));
        assertTrue(sql.contains("catalog_product_id uuid not null"));
        assertTrue(sql.contains("status in ('suggested', 'approved', 'rejected')"));
        assertTrue(sql.contains("enable row level security"));
        assertTrue(sql.contains("product_nutrition_links_select"));
        assertTrue(sql.contains("owner_id = ((select auth.uid())::text)"));
        assertTrue(sql.contains("source_type = 'manual_selection'"));
        assertTrue(sql.contains("guard_product_nutrition_link_update"));
        assertTrue(sql.contains("link identity and provenance are immutable"));
        assertTrue(sql.contains("get_nutrition_read_v1"));
        assertTrue(sql.contains("'nutrition-read.v1'::text"));
        assertTrue(sql.contains("'sodium_mg', food.sodium_mg"));
        assertTrue(sql.contains("micronutrients jsonb"));
        assertTrue(sql.contains("food.revision"));
        assertTrue(sql.contains("bump_parent_nutrition_food_revision"));
        assertTrue(sql.contains("is not distinct from"));
        assertFalse(sql.contains("alter table public.meal_record_items"));
    }

    @Test
    public void identityMigrationAddsBrandAndVersionedReadProjection() throws Exception {
        String sql = new String(Files.readAllBytes(findIdentityMigration()), StandardCharsets.UTF_8);

        assertTrue(sql.contains("add column if not exists brand text"));
        assertTrue(sql.contains("add column if not exists standard_product_id uuid"));
        assertTrue(sql.contains("new.brand"));
        assertTrue(sql.contains("get_nutrition_read_v2"));
        assertTrue(sql.contains("'nutrition-read.v2'::text"));
        assertTrue(sql.contains("food.brand"));
        assertTrue(sql.contains("approved.standard_product_id"));
    }

    @Test
    public void publicationMigrationsRequireExplicitOwnerActionAndAppendOnlyAudit()
            throws Exception {
        String publication = readMigration(
                "20260810100000_product_nutrition_publication.sql"
        );
        String guard = readMigration("20260810110000_publication_link_guard.sql");

        assertTrue(publication.contains("nutrition_food_publication_events"));
        assertTrue(publication.contains("events are append-only"));
        assertTrue(publication.contains("set_product_nutrition_publication_v1"));
        assertTrue(publication.contains("An exact PriceTrace product link is required"));
        assertTrue(publication.contains("link.status = 'approved'"));
        assertTrue(publication.contains("food.visibility = 'public'"));
        assertTrue(guard.contains("Unpublish Nutrition before changing its product link"));
        assertTrue(guard.contains("before update or delete"));
    }

    @Test
    public void hardeningMigrationRedactsPrivateProvenanceAndRestoresIdentityGuards()
            throws Exception {
        String sql = readMigration(
                "20260810120000_harden_product_nutrition_publication.sql"
        );

        assertTrue(sql.contains("revoke select on table public.nutrition_foods from anon"));
        assertTrue(sql.contains("revoke execute on function public.get_nutrition_read_v1(text) from anon"));
        assertTrue(sql.contains("new.standard_product_id is distinct from old.standard_product_id"));
        assertTrue(sql.contains("new.sugars_grams"));
        assertTrue(sql.contains("old.sugars_grams"));
        assertTrue(sql.contains("new.fiber_grams"));
        assertTrue(sql.contains("old.fiber_grams"));
        assertTrue(sql.contains("p_publish and v_food.visibility = 'public'"));
        assertTrue(sql.contains("catalog_content_amount numeric"));
        assertTrue(sql.contains("catalog_content_unit text"));
        assertTrue(sql.contains("catalog_package_count integer"));
        assertTrue(sql.contains("catalog_product_revision text"));
        assertTrue(sql.contains("nutrition_product_basis_matches_v1"));
        assertTrue(sql.contains("Only the trusted publication service can set PriceTrace"));
        assertTrue(sql.contains("Nutrition basis does not match the server-verified PriceTrace"));
        assertTrue(sql.contains("revoke execute on function public.set_product_nutrition_publication_v1"));
        assertTrue(sql.contains("set_product_nutrition_publication_v2"));
        assertTrue(sql.contains("Trusted publication service role is required"));
        assertTrue(sql.contains("to service_role"));
        assertTrue(sql.contains("catalog_product_revision is null"));
        assertTrue(sql.contains("link.catalog_content_amount"));
        assertTrue(sql.contains("'catalog_specification', jsonb_build_object"));
        assertTrue(sql.contains("'source_reference', null"));
        assertTrue(sql.contains("null::text"));
        assertFalse(sql.contains("food.source_reference,\n+        food.source_version"));
    }

    @Test
    public void edgeFunctionVerifiesAuthAndPriceTraceBeforeCallingTheTrustedRpc()
            throws Exception {
        String source = readFunction("publish-product-nutrition", "index.ts");

        assertTrue(source.contains("/auth/v1/user"));
        assertTrue(source.contains("/rest/v1/rpc/get_product_read_v1"));
        assertTrue(source.contains("schemaVersion !== \"product-read.v1\""));
        assertTrue(source.contains("catalogRow.id !== catalogProductId"));
        assertTrue(source.contains("set_product_nutrition_publication_v2"));
        assertTrue(source.contains("SUPABASE_SERVICE_ROLE_KEY"));
        assertTrue(source.contains("PRICETRACE_SUPABASE_PUBLISHABLE_KEY"));
        assertFalse(source.contains("Authorization: `Bearer ${priceTracePublishableKey}`"));
    }

    private static Path findMigration() {
        Path fromRoot = Paths.get(
                "supabase", "nutrition", "supabase", "migrations",
                "20260809093000_product_nutrition_links.sql"
        );
        if (Files.exists(fromRoot)) {
            return fromRoot;
        }
        Path fromModule = Paths.get("..", fromRoot.toString()).normalize();
        if (Files.exists(fromModule)) {
            return fromModule;
        }
        throw new IllegalStateException("Product nutrition migration not found from "
                + Paths.get("").toAbsolutePath());
    }

    private static Path findIdentityMigration() {
        Path fromRoot = Paths.get(
                "supabase", "nutrition", "supabase", "migrations",
                "20260809100000_nutrition_external_menu_identity.sql"
        );
        if (Files.exists(fromRoot)) {
            return fromRoot;
        }
        Path fromModule = Paths.get("..", fromRoot.toString()).normalize();
        if (Files.exists(fromModule)) {
            return fromModule;
        }
        throw new IllegalStateException("Nutrition identity migration not found from "
                + Paths.get("").toAbsolutePath());
    }

    private static String readMigration(String fileName) throws Exception {
        Path fromRoot = Paths.get(
                "supabase", "nutrition", "supabase", "migrations", fileName
        );
        if (!Files.exists(fromRoot)) {
            fromRoot = Paths.get("..", fromRoot.toString()).normalize();
        }
        if (!Files.exists(fromRoot)) {
            throw new IllegalStateException("Nutrition migration not found: " + fileName);
        }
        return new String(Files.readAllBytes(fromRoot), StandardCharsets.UTF_8);
    }

    private static String readFunction(String functionName, String fileName) throws Exception {
        Path fromRoot = Paths.get(
                "supabase", "nutrition", "supabase", "functions", functionName, fileName
        );
        if (!Files.exists(fromRoot)) {
            fromRoot = Paths.get("..", fromRoot.toString()).normalize();
        }
        if (!Files.exists(fromRoot)) {
            throw new IllegalStateException("Nutrition Edge Function not found: " + functionName);
        }
        return new String(Files.readAllBytes(fromRoot), StandardCharsets.UTF_8);
    }
}
