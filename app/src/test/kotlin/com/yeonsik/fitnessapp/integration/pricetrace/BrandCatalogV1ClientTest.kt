package com.yeonsik.fitnessapp.integration.pricetrace

import com.yeonsik.fitnessapp.feature.nutrition.model.PriceTraceBrandSelection
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class BrandCatalogV1ClientTest {
    private val id = "11111111-1111-4111-8111-111111111111"
    private val parent = "22222222-2222-4222-8222-222222222222"
    private fun row() = JSONObject().put("brand_id", id).put("canonical_name", "구체 브랜드")
        .put("parent_brand_id", parent).put("parent_canonical_name", JSONObject.NULL)
        .put("matched_name", "별칭").put("match_kind", "alias")
        .put("logo_url", JSONObject.NULL).put("official_site_url", JSONObject.NULL)
    private fun body(row: JSONObject) = JSONArray().put(row).toString()
    private val project = "x".repeat(20)

    @Test fun strictRowsPreserveOrderAliasAndUnknownParentLabel() {
        val first = row()
        val root = row().put("brand_id", parent).put("canonical_name", "상위 브랜드")
            .put("parent_brand_id", JSONObject.NULL).put("match_kind", "canonical")
        val rows = BrandCatalogV1Client.parse(JSONArray().put(first).put(root).toString())
        assertEquals(listOf(id, parent), rows.map { it.selection.brandId })
        assertEquals("alias", rows.first().matchKind)
        assertEquals(parent, rows.first().selection.parentBrandId)
        assertNull(rows.first().selection.parentCanonicalName)
        assertNull(rows.last().selection.parentBrandId)
    }

    @Test fun rejectsUnknownMissingMalformedOrInconsistentFields() {
        val malformed = listOf(row().put("extra", true), row().apply { remove("matched_name") },
            row().put("brand_id", "1-1-1-1-1"), row().put("canonical_name", 7),
            row().put("canonical_name", "  "), row().put("match_kind", "fuzzy"),
            row().put("parent_brand_id", "bad"), row().put("parent_brand_id", JSONObject.NULL).put("parent_canonical_name", "부모"))
        malformed.forEach { invalid -> assertThrows(Exception::class.java) { BrandCatalogV1Client.parse(body(invalid)) } }
        assertNull(PriceTraceBrandSelection.fromSnapshot(null, null, null, null))
        assertThrows(IllegalArgumentException::class.java) { PriceTraceBrandSelection.fromSnapshot(id, null, null, null) }
    }

    @Test fun sendsOnlyPublicArgumentsAndBoundedPage() {
        val requests = mutableListOf<PricCatalogClient.Request>()
        val client = BrandCatalogV1Client(PricCatalogClient(project) { request -> requests += request; body(row()) })
        client.search("  별칭  ", 25, 50)
        val sent = requests.single()
        assertEquals("https://$project.supabase.co/functions/v1/soma-pric/v1/catalog/brands", sent.url)
        val args = JSONObject(sent.body)
        assertEquals(setOf("p_query", "p_limit", "p_offset"), args.keys().asSequence().toSet())
        assertEquals("별칭", args.getString("p_query"))
        assertEquals(25, args.getInt("p_limit")); assertEquals(50, args.getInt("p_offset"))
        assertEquals(setOf("Accept", "Content-Type"), sent.headers.keys)
        client.search(" ", 20, 0)
        assertTrue(JSONObject(requests.last().body).isNull("p_query"))
        assertThrows(IllegalArgumentException::class.java) { client.search("", 51, 0) }
        assertThrows(IllegalArgumentException::class.java) { client.search("", 25, -1) }
        assertEquals(2, requests.size)
    }

    @Test fun rejectsUnconfiguredProjectsAndNonHostInput() {
        for (project in listOf("", "fixture.supabase.co", "https://fixture.invalid", "foo@host", "abc/def")) {
            val catalog = PricCatalogClient(project) { throw AssertionError("Unexpected network request") }
            assertFalse(catalog.isAvailable)
            assertThrows(IllegalStateException::class.java) { catalog.post(PricCatalogClient.Route.PRODUCTS, JSONObject()) }
        }
    }

    @Test fun transportErrorsAreRecoverableAndDoNotBecomeEmptySuccess() {
        val client = BrandCatalogV1Client(PricCatalogClient(project) { throw IOException("offline") })
        assertThrows(IOException::class.java) { client.search("", 25, 0) }
        val malformed = BrandCatalogV1Client(PricCatalogClient(project) { """[{"brand_id":3}]""" })
        assertThrows(IOException::class.java) { malformed.search("", 25, 0) }
    }
}
