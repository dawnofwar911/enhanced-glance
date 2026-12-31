package dev.dawnofwar911.enhancedglance.widget

import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWide
import org.junit.Assert.assertEquals
import org.junit.Test

class GlanceTextRoomTest {

    private val layout = GlanceWide.LAYOUT_TILES

    @Test
    fun widgetWidthIsTheNarrowestSizeDrawnAsThatKind() {
        // A cover-screen size and an inner-screen size, both 2-row height
        val sizes = listOf(360f to 120f, 380f to 130f, 820f to 200f)
        assertEquals(360f, GlanceTextRoom.widgetWidthDp(GlanceWide.Kind.BOLD, sizes, layout, 999f), 0.01f)
        assertEquals(820f, GlanceTextRoom.widgetWidthDp(GlanceWide.Kind.WIDE_TILES, sizes, layout, 999f), 0.01f)
        // No size drawn as 1-row: the fallback
        assertEquals(999f, GlanceTextRoom.widgetWidthDp(GlanceWide.Kind.ONE_ROW, sizes, layout, 999f), 0.01f)
        assertEquals(999f, GlanceTextRoom.widgetWidthDp(GlanceWide.Kind.BOLD, emptyList(), layout, 999f), 0.01f)
    }

    @Test
    fun cardWidthFollowsHeroShareAndPanel() {
        assertEquals(360f, GlanceTextRoom.cardWidthDp(GlanceWide.Kind.BOLD, 360f, 8f, panel = true), 0.01f)
        val hero = (820f - 8f) * GlanceWide.TILES_HERO_SHARE
        assertEquals(hero, GlanceTextRoom.cardWidthDp(GlanceWide.Kind.WIDE_TILES, 820f, 8f, panel = false), 0.01f)
        // Origami's card shares beside the panel (GlanceWideModel.cardShare): 55% in B, half in A and C
        assertEquals(hero * 0.55f, GlanceTextRoom.cardWidthDp(GlanceWide.Kind.WIDE_TILES, 820f, 8f, panel = true), 0.1f)
        assertEquals(820f / 2f, GlanceTextRoom.cardWidthDp(GlanceWide.Kind.WIDE_CARD, 820f, 8f, panel = true), 0.01f)
        assertEquals(820f / 2f, GlanceTextRoom.cardWidthDp(GlanceWide.Kind.DASHBOARD, 820f, 12f, panel = true), 0.01f)
    }

    @Test
    fun roomsTakeOffPaddingIconsButtonsAndVisuals() {
        assertEquals(360f - 32f, GlanceTextRoom.subtitleRoomDp(360f, icon = false, buttonsDp = 0f), 0.01f)
        assertEquals(360f - 32f - 22f - 70f, GlanceTextRoom.subtitleRoomDp(360f, icon = true, buttonsDp = 70f), 0.01f)
        assertEquals(360f - 40f, GlanceTextRoom.supportRoomDp(360f, icon = false, visuals = 0, tonal = false), 0.01f)
        assertEquals(360f - 40f - 16f - 52f * 2 - 8f, GlanceTextRoom.supportRoomDp(360f, icon = false, visuals = 2, tonal = false), 0.01f)
        assertEquals(360f - 40f - 26f - 80f, GlanceTextRoom.supportRoomDp(360f, icon = true, visuals = 1, tonal = true), 0.01f)
        assertEquals(GlanceTextRoom.MIN_ROOM_DP, GlanceTextRoom.subtitleRoomDp(40f, icon = true, buttonsDp = 100f), 0.01f)
    }

    @Test
    fun tileWidthIsBsColumnOrCsQuarter() {
        // B: the 40% column beside the card (Origami's 0.6 hero share), after the gap
        assertEquals((820f - 12f) * 0.4f, GlanceTextRoom.tileWidthDp(GlanceWide.Kind.WIDE_TILES, 820f, 12f), 0.01f)
        // C: four tiles and three gaps across the width
        assertEquals((820f - 36f) / 4f, GlanceTextRoom.tileWidthDp(GlanceWide.Kind.DASHBOARD, 820f, 12f), 0.01f)
        assertEquals(0f, GlanceTextRoom.tileWidthDp(GlanceWide.Kind.WIDE_CARD, 820f, 12f), 0.01f)
        assertEquals(0f, GlanceTextRoom.tileWidthDp(GlanceWide.Kind.BOLD, 360f, 12f), 0.01f)
    }

    @Test
    fun tileTextRoomTakesOffPaddingAndIcon() {
        assertEquals(323.2f - 28f - 30f, GlanceTextRoom.tileTextRoomDp(323.2f, icon = true), 0.01f)
        assertEquals(196f - 28f, GlanceTextRoom.tileTextRoomDp(196f, icon = false), 0.01f)
        // Never narrower than the floor (a tile too small or not known yet)
        assertEquals(GlanceTextRoom.MIN_ROOM_DP, GlanceTextRoom.tileTextRoomDp(0f, icon = true), 0.01f)
    }
}
