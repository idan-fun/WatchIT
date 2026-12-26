package com.epgtoday.tv.billing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TipCatalogTest {

    @Test
    fun `builds PayPal Me URLs with and without amounts`() {
        assertEquals("https://paypal.me/IdanDrinksTea", TipCatalog.buildPayPalUrl(null))
        assertEquals("https://paypal.me/IdanDrinksTea", TipCatalog.buildPayPalUrl(0))
        assertEquals("https://paypal.me/IdanDrinksTea", TipCatalog.buildPayPalUrl(-5))
        assertEquals("https://paypal.me/IdanDrinksTea/3", TipCatalog.buildPayPalUrl(3))
        assertEquals("https://paypal.me/IdanDrinksTea/5", TipCatalog.buildPayPalUrl(5))
        assertEquals("https://paypal.me/IdanDrinksTea/10", TipCatalog.buildPayPalUrl(10))
    }

    @Test
    fun `catalog defines expected four voluntary Buy Me a Tea tiers`() {
        assertEquals(4, TipCatalog.options.size)
        assertEquals(listOf("$3", "$5", "$10", "Open"), TipCatalog.options.map { it.amountLabel })
        assertTrue(TipCatalog.options.all { it.url.startsWith(TipCatalog.PAYPAL_BASE_URL) })
    }
}
