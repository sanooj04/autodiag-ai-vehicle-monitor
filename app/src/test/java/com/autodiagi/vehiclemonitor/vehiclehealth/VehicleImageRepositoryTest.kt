package com.autodiagi.vehiclemonitor.vehiclehealth

import com.autodiagi.vehiclemonitor.vehiclehealth.data.VehicleImageRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VehicleImageRepositoryTest {

    @Test
    fun buildCacheKeyNormalizesVehicleFields() {
        val key = VehicleImageRepository.buildCacheKey(2012, "HONDA", "ACCORD", "2.4L")
        assertEquals("2012_honda_accord_2_4l", key)
    }

    @Test
    fun extractWikipediaThumbnailUrlPicksLowestSearchIndex() {
        val json = """
            {
              "query": {
                "pages": {
                  "100": { "index": 2, "thumbnail": { "source": "https://upload.wikimedia.org/second.jpg" } },
                  "200": { "index": 1, "thumbnail": { "source": "https://upload.wikimedia.org/first.jpg" } }
                }
              }
            }
        """.trimIndent()
        assertEquals(
            "https://upload.wikimedia.org/first.jpg",
            VehicleImageRepository.extractWikipediaThumbnailUrl(json)
        )
    }

    @Test
    fun extractCommonsImageUrlSkipsMismatchedTitleAndSvg() {
        val json = """
            {
              "query": {
                "pages": {
                  "1": {
                    "index": 1,
                    "title": "File:Toyota Camry engine.jpg",
                    "imageinfo": [{ "mime": "image/jpeg", "thumburl": "https://upload.wikimedia.org/wrong_make.jpg" }]
                  },
                  "2": {
                    "index": 2,
                    "title": "File:Honda K24 engine.svg",
                    "imageinfo": [{ "mime": "image/svg+xml", "url": "https://upload.wikimedia.org/diagram.svg" }]
                  },
                  "3": {
                    "index": 3,
                    "title": "File:Honda K24A 2.4L engine.jpg",
                    "imageinfo": [{ "mime": "image/jpeg", "thumburl": "https://upload.wikimedia.org/honda_engine.jpg" }]
                  }
                }
              }
            }
        """.trimIndent()
        assertEquals(
            "https://upload.wikimedia.org/honda_engine.jpg",
            VehicleImageRepository.extractCommonsImageUrl(
                json = json,
                requiredTokens = listOf("Honda"),
                anyTokens = listOf("engine", "motor", "2.4")
            )
        )
    }

    @Test
    fun extractThumbnailReturnsNullWhenMissing() {
        assertNull(VehicleImageRepository.extractWikipediaThumbnailUrl("{}"))
        assertNull(VehicleImageRepository.extractCommonsImageUrl("{}"))
    }
}
