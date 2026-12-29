package com.yeonsik.fitnessapp.integration.pricetrace

import com.yeonsik.fitnessapp.feature.nutrition.model.PricOffer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PricCatalogClientTest {
    private val project = "x".repeat(20)
    private val base = "https://$project.supabase.co/functions/v1/soma-pric/v1/catalog/"
    private val id = "11111111-1111-4111-8111-111111111111"
    private val source = "korean-military-px:welfare.mil.kr:shop:p_code:1234"
    private fun row() = JSONObject().put("sourceLabel", PricOffer.SOURCE_LABEL)
        .put("sourceProductId", source).put("name", "라면").put("brand", JSONObject.NULL)
        .put("priceKrw", 1350).put("observedAt", "2026-12-18T10:00:00Z").put("packageLabel", "130 g")
    private fun page(vararg rows: JSONObject) = JSONObject().put("offers", JSONArray(rows.toList())).toString()

    @Test fun productAndSellerRequestsUseSeparateAnonymousContracts() {
        val seen = mutableListOf<String>()
        val client = ProductReadV1Client(PricCatalogClient(project) { request ->
            assertEquals(setOf("Accept", "Content-Type"), request.headers.keys)
            val args = JSONObject(request.body)
            assertEquals("라면", args.getString("p_query"))
            seen += request.url
            when (request.url) {
                base + "products" -> {
                    assertEquals(setOf("p_query", "p_limit", "p_catalog_product_id"), args.keys().asSequence().toSet())
                    assertTrue(args.isNull("p_catalog_product_id"))
                    assertEquals(50, args.getInt("p_limit"))
                    """{"schemaVersion":"product-read.v1","namespace":"pricetrace","products":[]}"""
                }
                base + "offers" -> {
                    assertEquals(setOf("p_query", "p_limit"), args.keys().asSequence().toSet())
                    assertEquals(30, args.getInt("p_limit"))
                    page(row(), row())
                }
                else -> error("Unexpected endpoint")
            }
        })
        assertTrue(client.searchProducts(" 라면 ").isEmpty())
        val offer = client.searchOffers(" 라면 ").single()
        assertEquals(source, offer.sourceProductId)
        assertEquals("130 g", offer.packageLabel)
        assertEquals(1350L, offer.priceKrw)
        assertNull(offer.brand)
        assertFalse(offer.snapshot().has("catalogProductId"))
        assertEquals(listOf(base + "products", base + "offers"), seen)
    }

    @Test fun malformedOrOversizedOffersNeverBecomeProducts() {
        val invalid = listOf(page(row().put("sourceProductId", id)), page(row().put("priceKrw", -1)),
            page(row().put("name", " ")), page(row().put("sourceLabel", "another source")),
            page(row().put("observedAt", "not a date")), page(*Array(31) { row() }), "{}")
        for (body in invalid) {
            val client = ProductReadV1Client(PricCatalogClient(project) { body })
            assertThrows(Exception::class.java) { client.searchOffers("라면") }
        }
    }

    @Test fun restaurantDirectoryAndDetailRemainReadOnlyAndValidateTheRequestedRestaurant() {
        val restaurant = """{"id":"$id","brand":"식당"}"""
        val client = RestaurantMenuReadV1Client(PricCatalogClient(project) { request ->
            assertEquals(setOf("Accept", "Content-Type"), request.headers.keys)
            val args = JSONObject(request.body)
            when (request.url) {
                base + "restaurants" -> {
                    assertEquals("식당", args.getString("p_query"))
                    assertEquals(50, args.getInt("p_limit"))
                    """{"schemaVersion":"restaurant-directory.v1","namespace":"pricetrace",
                        "restaurants":[{"restaurant":$restaurant,"locations":[]}]}"""
                }
                base + "restaurant" -> {
                    assertEquals(setOf("p_restaurant_id"), args.keys().asSequence().toSet())
                    """{"schemaVersion":"restaurant-detail.v1","namespace":"pricetrace",
                        "restaurant":$restaurant,"menus":[],"locations":[]}"""
                }
                else -> error("Unexpected endpoint")
            }
        })
        assertEquals(id, client.searchRestaurants("식당").single().restaurantId)
        assertEquals(id, client.loadRestaurant(id).restaurantId)
        assertThrows(java.io.IOException::class.java) {
            client.loadRestaurant("22222222-2222-4222-8222-222222222222")
        }
    }
}
