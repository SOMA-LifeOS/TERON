package com.yeonsik.fitnessapp.integration.pricetrace

import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Opt-in, anonymous, read-only check through the exact production transport and strict parser. */
class BrandCatalogLiveSmokeTest {
    @Test fun publicCatalogUsesProductionClientWithoutAnyUserSession() {
        assumeTrue(System.getenv("PRICETRACE_LIVE_SMOKE") == "1")
        val client = BrandCatalogV1Client()
        val page = client.search(null, 25, 0)
        if (page.isNotEmpty()) {
            val found = client.search(page.first().selection.canonicalName, 25, 0)
            assertTrue(found.any { it.selection.brandId == page.first().selection.brandId })
        }
        val offers = ProductReadV1Client().searchOffers("라면")
        assertTrue("No public retail offers returned", offers.isNotEmpty())
    }
}
