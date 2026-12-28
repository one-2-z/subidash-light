package com.o2z.subidash.light

import com.o2z.subidash.light.data.BrandLogos
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrandLogoUrlTest {
    @Test fun remoteBrandLogosMustComeFromPinnedHttpsSource() {
        assertTrue(BrandLogos.isSafeRemoteLogoUrl(
            "https://raw.githubusercontent.com/filippofilip95/car-logos-dataset/bb2d661f28ce617dba8a51bdfc2069a3381a23b0/logos/thumb/subaru.png"
        ))
        assertFalse(BrandLogos.isSafeRemoteLogoUrl(
            "http://raw.githubusercontent.com/filippofilip95/car-logos-dataset/main/logos/thumb/subaru.png"
        ))
        assertFalse(BrandLogos.isSafeRemoteLogoUrl(
            "https://example.com/filippofilip95/car-logos-dataset/logos/thumb/subaru.png"
        ))
        assertFalse(BrandLogos.isSafeRemoteLogoUrl(
            "https://user@raw.githubusercontent.com/filippofilip95/car-logos-dataset/main/logo.png"
        ))
        assertFalse(BrandLogos.isSafeRemoteLogoUrl(
            "https://raw.githubusercontent.com:8443/filippofilip95/car-logos-dataset/main/logo.png"
        ))
    }
}
