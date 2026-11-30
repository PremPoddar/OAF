package com.prempoddar.oaf.pdf

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class PickTest {
    private fun el(kind: PdfElement.Kind, l: Float, t: Float, r: Float, b: Float, text: String = "") =
        PdfElement(kind, 0, PdfElement.Source.PARAGRAPH, Box(l, t, r, b), text)

    private val background = el(PdfElement.Kind.IMAGE, 0f, 0f, 1f, 1f)
    private val heading = el(PdfElement.Kind.TEXT, 0.1f, 0.1f, 0.9f, 0.15f, "Title")
    private val logo = el(PdfElement.Kind.IMAGE, 0.7f, 0.11f, 0.85f, 0.14f)
    private val body = el(PdfElement.Kind.TEXT, 0.1f, 0.3f, 0.9f, 0.32f, "Body")
    private val all = listOf(background, heading, logo, body)

    @Test fun picksTheSmallestBoxUnderTheFinger() {
        assertThat(PdfContent.pick(all, 0.75f, 0.12f).first()).isSameInstanceAs(logo)
        assertThat(PdfContent.pick(all, 0.3f, 0.12f).first()).isSameInstanceAs(heading)
    }

    @Test fun theBackgroundComesLast() {
        assertThat(PdfContent.pick(all, 0.3f, 0.12f).last()).isSameInstanceAs(background)
        assertThat(PdfContent.pick(all, 0.5f, 0.6f).single()).isSameInstanceAs(background)
    }

    @Test fun aNearMissStillFindsTheClosestLine() {
        val noBackground = listOf(heading, body)
        assertThat(PdfContent.pick(noBackground, 0.5f, 0.335f).first()).isSameInstanceAs(body)
        assertThat(PdfContent.pick(noBackground, 0.5f, 0.6f)).isEmpty()
    }

    @Test fun aTapPrefersTextOverAPictureBehindIt() {
        val textOverPicture = listOf(background, body)
        assertThat(PdfContent.candidates(textOverPicture, 0.5f, 0.31f).first()).isSameInstanceAs(body)
    }

    @Test fun enginePointsAndDisplayBoxesRoundTrip() {
        val box = PageGeom.boxOf(listOf(50f, 100f, 250f, 400f), 500f, 800f)
        assertThat(box).isEqualTo(Box(0.1f, 0.125f, 0.5f, 0.5f))
        assertThat(PageGeom.rect(box, 500f, 800f)).containsExactly(50f, 100f, 250f, 400f).inOrder()
    }
}
