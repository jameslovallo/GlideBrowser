package com.example.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SitePermissionsTest {
    @Test
    fun roundTripsPaywallOverrideAndReadsOlderFormats() {
        val original =
            SitePermissions(
                notifications = false,
                camera = false,
                blockAds = true,
                cookieAutoAccept = false,
                paywallBypass = true,
            )
        val decoded = SitePermissions.decode(original.encode())
        assertEquals(original, decoded)
        assertTrue(decoded!!.paywallBypass == true)

        val olderSevenPart = SitePermissions.decode("0,1,1,1,1,0,1")
        assertEquals(false, olderSevenPart!!.blockAds)
        assertEquals(true, olderSevenPart.cookieAutoAccept)
        assertNull(olderSevenPart.paywallBypass)

        val olderFivePart = SitePermissions.decode("1,1,1,1,1")
        assertNull(olderFivePart!!.blockAds)
        assertNull(olderFivePart.cookieAutoAccept)
        assertNull(olderFivePart.paywallBypass)
    }
}
