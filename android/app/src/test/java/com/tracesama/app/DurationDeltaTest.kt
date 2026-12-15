package com.tracesama.app

import com.tracesama.app.data.remote.DynamicBaseUrlHolder
import com.tracesama.app.ui.components.formatDeltaLabel
import com.tracesama.app.ui.components.formatDurationShort
import com.tracesama.app.ui.components.formatTimestamp
import org.junit.Assert.assertEquals
import org.junit.Test

class DurationDeltaTest {
    @Test
    fun formatsDurationDeltasCorrectly() {
        assertEquals("Extended Cut +42s", formatDeltaLabel(42.3))
        assertEquals("Exact Duration Match", formatDeltaLabel(1.2))
        assertEquals("Shorter Clip -8s", formatDeltaLabel(-8.4))
        assertEquals("Duration Unknown", formatDeltaLabel(null))
    }

    @Test
    fun formatsDurationsAndTimestamps() {
        assertEquals("1:05", formatDurationShort(65.0))
        assertEquals("1:01:02", formatDurationShort(3662.0))
        assertEquals("—", formatDurationShort(null))
        assertEquals("00:14.2", formatTimestamp(14.2))
    }

    @Test
    fun normalizesMagicDnsAndPublicBaseUrls() {
        assertEquals(
            "http://sama-server:8000/",
            DynamicBaseUrlHolder.normalizeBaseUrl("sama-server:8000"),
        )
        assertEquals(
            "https://trace.example.com/",
            DynamicBaseUrlHolder.normalizeBaseUrl("https://trace.example.com///"),
        )
    }
}
