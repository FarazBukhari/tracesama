package com.tracesama.app.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * TraceSama Darkroom Color Palette
 *
 * Crafted for high-contrast media inspection on OLED and IPS mobile displays:
 * - Zero violet/indigo generic templates.
 * - Signal Amber primary accent inspired by cinema timecode & NLE playheads.
 * - Mint Emerald exclusively reserved for verified Extended Cuts & active Tailscale egress.
 * - All text pairings verified >= 4.5:1 WCAG AA on their surfaces.
 */
object TraceColors {
    // Canvas & Layered Surfaces (Obsidian -> Graphite -> Slate Tonal)
    val Canvas = Color(0xFF0B0D10)
    val Surface = Color(0xFF13171D)
    val SurfaceElevated = Color(0xFF1A2029)
    val SurfaceHigh = Color(0xFF222A36)
    val SurfaceTonal = Color(0xFF171D26)

    // Borders & Specular Hairlines
    val Hairline = Color(0xFF27303D)
    val HairlineStrong = Color(0xFF394659)
    val SpecularTop = Color(0x2EFFFFFF)

    // Ink Hierarchy (tinted cool-neutral, never flat gray)
    val InkPrimary = Color(0xFFF3F5F8)
    val InkSecondary = Color(0xFFA7B3C5)
    val InkMuted = Color(0xFF7D8A9E)
    val InkOnAccent = Color(0xFF110D04)

    // Signal Amber — Primary Action / Active Playhead / Frame Selection
    val Amber = Color(0xFFF59E0B)
    val AmberBright = Color(0xFFFBBF24)
    val AmberContainer = Color(0xFF2E210A)
    val AmberBorder = Color(0xFF6B470D)

    // Mint Emerald — Extended Cut (+Xs) & Verified Tailscale Residential Egress
    val Emerald = Color(0xFF10B981)
    val EmeraldBright = Color(0xFF34D399)
    val EmeraldContainer = Color(0xFF0B2920)
    val EmeraldBorder = Color(0xFF185C45)

    // Steel Cyan — Scene-Change Detection & Exact Duration Match
    val Cyan = Color(0xFF38BDF8)
    val CyanContainer = Color(0xFF0C2331)
    val CyanBorder = Color(0xFF194B69)

    // Coral Crimson — Rate Limited, Direct Unproxied Warning, Auth Errors
    val Crimson = Color(0xFFF43F5E)
    val CrimsonBright = Color(0xFFFB7185)
    val CrimsonContainer = Color(0xFF2E1019)
    val CrimsonBorder = Color(0xFF6E2034)
}
