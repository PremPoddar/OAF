package com.prempoddar.oaf.ui.design

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class AppearanceTest {
    @Test fun lookSettingsRoundTrip() {
        val a = Appearance(
            dusk = true, font = Appearance.Font.GROTESK, palette = Appearance.Palette.VIBRANT, contrast = Appearance.Contrast.HIGH,
            corners = Appearance.Corners.SHARP, compact = true, textSize = Appearance.TextSize.LARGE, haptics = false,
            scrollNames = false,
        )
        assertThat(Appearance().withExtras(a.extras())).isEqualTo(a)
    }

    @Test fun missingOrUnknownValuesKeepDefaults() {
        assertThat(Appearance().withExtras(null)).isEqualTo(Appearance())
        assertThat(Appearance().withExtras("font=COMIC;haptics=0;junk")).isEqualTo(Appearance(haptics = false))
    }

    @Test fun freshLookScrollsLongNames() {
        assertThat(Appearance().scrollNames).isTrue()
    }

    @Test fun spacingIsKeptSeparatelyForGridAndList() {
        val a = Appearance().withSpacing(grid = true, 14)
        assertThat(a.spacingFor(true)).isEqualTo(14)
        assertThat(a.spacingFor(false)).isEqualTo(Appearance.DEFAULT_LIST_SPACING)
        val b = a.withSpacing(grid = false, 7)
        assertThat(b.spacingFor(true)).isEqualTo(14)
        assertThat(b.spacingFor(false)).isEqualTo(7)
        val read = Appearance().withExtras(b.extras())
        assertThat(read.spacingFor(true)).isEqualTo(14)
        assertThat(read.spacingFor(false)).isEqualTo(7)
    }

    @Test fun spacingStaysInRange() {
        assertThat(Appearance().withSpacing(true, -5).spacingFor(true)).isEqualTo(Appearance.MIN_SPACING)
        assertThat(Appearance().withSpacing(false, 999).spacingFor(false)).isEqualTo(Appearance.MAX_SPACING)
        assertThat(Appearance().withExtras("gridGap=999;listGap=-3").spacingFor(true)).isEqualTo(Appearance.MAX_SPACING)
        assertThat(Appearance().withExtras("gridGap=999;listGap=-3").spacingFor(false)).isEqualTo(Appearance.MIN_SPACING)
    }

    @Test fun everyAccentChoiceHasAName() {
        assertThat(ACCENT_OPTIONS.map { it.name }).containsExactly(
            "Ember", "Tangerine", "Amber", "Leaf", "Forest", "Teal",
            "Lagoon", "Ocean", "Indigo", "Violet", "Plum", "Rose",
        )
        assertThat(ACCENTS).containsExactlyElementsIn(ACCENT_OPTIONS.map { it.rgb })
        assertThat(accentName(ACCENT_OPTIONS.first().rgb)).isEqualTo("Ember")
        assertThat(accentName(0x123456)).isEqualTo("Custom")
    }
}
