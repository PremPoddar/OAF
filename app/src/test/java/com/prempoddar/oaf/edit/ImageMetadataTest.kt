package com.prempoddar.oaf.edit

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class ImageMetadataTest {
    @Test fun exifDateParsesAndFormats() {
        val dt = LocalDateTime.of(2026, 12, 15, 10, 30, 45)
        assertThat(parseExifDate("2026:12:15 10:30:45")).isEqualTo(dt)
        assertThat(formatExifDate(dt)).isEqualTo("2026:12:15 10:30:45")
        assertThat(parseExifDate(null)).isNull()
        assertThat(parseExifDate("not a date")).isNull()
    }

    @Test fun videoUtcDateTurnsIntoLocalTime() {
        val kolkata = ZoneId.of("Asia/Kolkata")
        assertThat(parseVideoDate("20261215T103000.000Z", kolkata)).isEqualTo(LocalDateTime.of(2026, 12, 15, 16, 0, 0))
        assertThat(parseVideoDate("20261215T103000Z", kolkata)).isEqualTo(LocalDateTime.of(2026, 12, 15, 16, 0, 0))
        assertThat(parseVideoDate("2026-12-15 10:30:00", kolkata)).isEqualTo(LocalDateTime.of(2026, 12, 15, 10, 30, 0))
        assertThat(parseVideoDate(null, kolkata)).isNull()
    }

    @Test fun videoLocationReadsIso6709AndCoordinates() {
        assertThat(parseVideoLocation("+28.6139+077.2090+216.0/")).isEqualTo(28.6139 to 77.2090)
        assertThat(parseVideoLocation("28.6139, 77.2090")).isEqualTo(28.6139 to 77.2090)
        assertThat(parseVideoLocation("-33.8688+151.2093/")).isEqualTo(-33.8688 to 151.2093)
        assertThat(parseVideoLocation("95.0, 10.0")).isNull()
        assertThat(parseVideoLocation("not a place")).isNull()
        assertThat(parseVideoLocation(null)).isNull()
    }

    @Test fun locationInputAcceptsBothOrNeither() {
        assertThat(parseLocationInput("", " ")).isEqualTo(LocationInput.Empty)
        assertThat(parseLocationInput("28.6139", "77.2090")).isEqualTo(LocationInput.Valid(28.6139, 77.2090))
        assertThat(parseLocationInput("28,6139", "77,2090")).isEqualTo(LocationInput.Valid(28.6139, 77.2090))
        assertThat(parseLocationInput("28.6139", "")).isEqualTo(LocationInput.Invalid)
        assertThat(parseLocationInput("91", "77")).isEqualTo(LocationInput.Invalid)
        assertThat(parseLocationInput("0", "181")).isEqualTo(LocationInput.Invalid)
        assertThat(parseLocationInput("abc", "77")).isEqualTo(LocationInput.Invalid)
    }

    @Test fun coordinatesFormatWithHemispheres() {
        assertThat(formatCoordinate(28.6139, latitude = true)).isEqualTo("28.613900° N")
        assertThat(formatCoordinate(-33.8688, latitude = true)).isEqualTo("33.868800° S")
        assertThat(formatCoordinate(77.2090, latitude = false)).isEqualTo("77.209000° E")
        assertThat(formatCoordinate(-70.6693, latitude = false)).isEqualTo("70.669300° W")
        assertThat(formatCoordinateInput(28.6139)).isEqualTo("28.6139")
        assertThat(formatCoordinateInput(0.0)).isEqualTo("0")
    }

    @Test fun exifOffsetUsesHoursAndMinutes() {
        assertThat(formatOffset(19800)).isEqualTo("+05:30")
        assertThat(formatOffset(0)).isEqualTo("+00:00")
        assertThat(formatOffset(-18000)).isEqualTo("-05:00")
    }
}
