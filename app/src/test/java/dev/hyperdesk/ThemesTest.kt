package dev.hyperdesk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemesTest {
    @Test fun everyOmarchyThemeIsThere() {
        assertEquals(24, Themes.all.size)
        assertEquals(Themes.all.size, Themes.all.map { it.id }.distinct().size)
        assertEquals(Themes.all.size, Themes.all.map { it.name }.distinct().size)
        assertTrue(Themes.all.none { it.id == Themes.DYNAMIC })
    }

    @Test fun theDefaultThemeExists() {
        assertTrue(Themes.all.any { it.id == Themes.DEFAULT })
    }

    @Test fun palettesAreCompleteAndOpaqueWhereTheyShouldBe() {
        for (t in Themes.all) {
            assertTrue("${t.id} bg", t.bg ushr 24 == 0xFFL)
            assertTrue("${t.id} text", t.text ushr 24 == 0xFFL)
            assertTrue("${t.id} accent", t.accent ushr 24 == 0xFFL)
            // Text and background must not be the same colour, or the theme is unreadable.
            assertTrue("${t.id} contrast", t.bg and 0xFFFFFF != t.text and 0xFFFFFF)
        }
    }

    @Test fun thereIsALightAndADarkTheme() {
        assertTrue(Themes.all.any { it.dark })
        assertTrue(Themes.all.any { !it.dark })
    }

    @Test fun layoutsCycleThroughAllKindsAndWrap() {
        assertEquals(LayoutKind.Grid, LayoutKind.next(LayoutKind.MasterStack))
        assertEquals(LayoutKind.MasterStack, LayoutKind.next(LayoutKind.Floating))
        assertEquals(LayoutKind.Floating, LayoutKind.next(LayoutKind.MasterStack, back = true))
        assertEquals(LayoutKind.Monocle, LayoutKind.of(2))
        assertEquals(LayoutKind.Floating, LayoutKind.of(99))
        assertEquals(LayoutKind.MasterStack, LayoutKind.of(-5))
    }
}
