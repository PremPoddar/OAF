package com.prempoddar.oaf.edit

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import com.prempoddar.oaf.io.DocSource
import java.io.File
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.temporal.ChronoField
import java.util.Locale

/** The picture details the editor lets people change. All fields are optional. */
data class ImageMetadata(
    val taken: LocalDateTime? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val caption: String? = null,
) {
    val hasLocation: Boolean get() = latitude != null && longitude != null
    val isEmpty: Boolean get() = taken == null && !hasLocation && caption.isNullOrBlank()
}

/** What a pair of latitude and longitude text fields means. */
sealed interface LocationInput {
    data object Empty : LocationInput
    data class Valid(val latitude: Double, val longitude: Double) : LocationInput
    data object Invalid : LocationInput
}

private val EXIF_DATE = DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss", Locale.US)
private val MP4_UTC = DateTimeFormatterBuilder()
    .appendPattern("yyyyMMdd'T'HHmmss")
    .optionalStart().appendFraction(ChronoField.NANO_OF_SECOND, 0, 9, true).optionalEnd()
    .appendLiteral('Z')
    .toFormatter(Locale.US).withZone(ZoneOffset.UTC)
private val MP4_LOCAL = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss", Locale.US)
private val SPACE_LOCAL = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US)
private val ISO6709 = Regex("^([+-]\\d+(?:\\.\\d+)?)([+-]\\d+(?:\\.\\d+)?)(?:[+-]\\d+(?:\\.\\d+)?)?/?$")

fun parseExifDate(raw: String?): LocalDateTime? {
    val s = raw?.trim().orEmpty()
    if (s.isEmpty()) return null
    return runCatching { LocalDateTime.parse(s, EXIF_DATE) }.getOrNull()
}

fun formatExifDate(dt: LocalDateTime): String = dt.format(EXIF_DATE)

/** MP4 dates are usually UTC; older files use local time. */
fun parseVideoDate(raw: String?, zone: ZoneId = ZoneId.systemDefault()): LocalDateTime? {
    val s = raw?.trim().orEmpty()
    if (s.isEmpty()) return null
    parseExifDate(s)?.let { return it }
    runCatching { return LocalDateTime.ofInstant(Instant.from(MP4_UTC.parse(s)), zone) }
    runCatching { return LocalDateTime.ofInstant(Instant.parse(s), zone) }
    runCatching { return LocalDateTime.parse(s, MP4_LOCAL) }
    runCatching { return LocalDateTime.parse(s, SPACE_LOCAL) }
    runCatching { return LocalDateTime.parse(s, DateTimeFormatter.ISO_LOCAL_DATE_TIME) }
    return null
}

fun parseVideoLocation(raw: String?): Pair<Double, Double>? {
    val s = raw?.trim().orEmpty()
    if (s.isEmpty()) return null
    val cleaned = s.removeSuffix("/")
    ISO6709.matchEntire(cleaned)?.let { m ->
        val lat = m.groupValues[1].toDoubleOrNull()
        val lon = m.groupValues[2].toDoubleOrNull()
        if (lat != null && lon != null && validCoordinates(lat, lon)) return lat to lon
    }
    val parts = cleaned.split(',', ' ', '/').filter { it.isNotBlank() }
    if (parts.size == 2) {
        val lat = parts[0].replace(',', '.').toDoubleOrNull()
        val lon = parts[1].replace(',', '.').toDoubleOrNull()
        if (lat != null && lon != null && validCoordinates(lat, lon)) return lat to lon
    }
    return null
}

private fun validCoordinates(lat: Double, lon: Double): Boolean =
    lat.isFinite() && lon.isFinite() && lat in -90.0..90.0 && lon in -180.0..180.0

/** Both fields empty means no location; one missing or out of range is invalid. */
fun parseLocationInput(lat: String, lon: String): LocationInput {
    val a = lat.trim().replace(',', '.')
    val b = lon.trim().replace(',', '.')
    if (a.isEmpty() && b.isEmpty()) return LocationInput.Empty
    val la = a.toDoubleOrNull()
    val lo = b.toDoubleOrNull()
    return if (la != null && lo != null && validCoordinates(la, lo)) LocationInput.Valid(la, lo) else LocationInput.Invalid
}

fun formatCoordinate(value: Double, latitude: Boolean): String {
    val dir = when {
        latitude && value >= 0 -> "N"
        latitude -> "S"
        value >= 0 -> "E"
        else -> "W"
    }
    return String.format(Locale.US, "%.6f° %s", kotlin.math.abs(value), dir)
}

/** A plain decimal for editing in a text field. */
fun formatCoordinateInput(value: Double): String =
    if (value == 0.0) "0" else BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()

internal fun formatOffset(seconds: Int): String {
    val sign = if (seconds < 0) "-" else "+"
    val abs = kotlin.math.abs(seconds)
    return String.format(Locale.US, "%s%02d:%02d", sign, abs / 3600, (abs % 3600) / 60)
}

private fun readExif(exif: ExifInterface): ImageMetadata {
    val taken = parseExifDate(exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL))
        ?: parseExifDate(exif.getAttribute(ExifInterface.TAG_DATETIME_DIGITIZED))
        ?: parseExifDate(exif.getAttribute(ExifInterface.TAG_DATETIME))
    val latLong = runCatching { exif.getLatLong() }.getOrNull()
    val location = latLong?.takeIf { it.size >= 2 && validCoordinates(it[0], it[1]) }
    val caption = exif.getAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION)?.trim()?.takeIf { it.isNotEmpty() }
    return ImageMetadata(taken, location?.get(0), location?.get(1), caption)
}

fun readImageMetadata(context: Context, source: DocSource): ImageMetadata =
    runCatching { source.open(context).use { readExif(ExifInterface(it)) } }.getOrDefault(ImageMetadata())

/** Date and location from a picture or video picked through the system file picker. */
fun readPickedMetadata(context: Context, uri: Uri): ImageMetadata {
    val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull()
    if (mime?.startsWith("video/") == true) return runCatching { readVideoMetadata(context, uri) }.getOrDefault(ImageMetadata())
    val fromImage = runCatching {
        context.contentResolver.openInputStream(uri)?.use { readExif(ExifInterface(it)) }
    }.getOrNull()
    if (fromImage != null) return fromImage
    return runCatching { readVideoMetadata(context, uri) }.getOrDefault(ImageMetadata())
}

private fun readVideoMetadata(context: Context, uri: Uri): ImageMetadata {
    val retriever = MediaMetadataRetriever()
    try {
        retriever.setDataSource(context, uri)
        val taken = parseVideoDate(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE))
        val location = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            parseVideoLocation(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION))
        } else null
        return ImageMetadata(taken, location?.first, location?.second)
    } finally {
        runCatching { retriever.release() }
    }
}

/** Writes the edited date, location and caption into [out]. Supports JPEG, PNG and WebP. */
fun applyMetadata(out: File, metadata: ImageMetadata) {
    val exif = ExifInterface(out)
    val taken = metadata.taken
    if (taken != null) {
        val text = formatExifDate(taken)
        exif.setAttribute(ExifInterface.TAG_DATETIME, text)
        exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, text)
        exif.setAttribute(ExifInterface.TAG_DATETIME_DIGITIZED, text)
        val offset = ZoneId.systemDefault().rules.getOffset(taken).totalSeconds
        exif.setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL, formatOffset(offset))
    } else {
        listOf(
            ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL,
            ExifInterface.TAG_DATETIME_DIGITIZED, ExifInterface.TAG_OFFSET_TIME_ORIGINAL,
        ).forEach { exif.setAttribute(it, null) }
    }
    val lat = metadata.latitude
    val lon = metadata.longitude
    // Clear old GPS extras before writing new coordinates so a moved photo keeps no stale altitude.
    listOf(
        ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_ALTITUDE_REF,
        ExifInterface.TAG_GPS_TIMESTAMP, ExifInterface.TAG_GPS_DATESTAMP,
        ExifInterface.TAG_GPS_PROCESSING_METHOD,
    ).forEach { exif.setAttribute(it, null) }
    if (lat != null && lon != null && validCoordinates(lat, lon)) {
        exif.setLatLong(lat, lon)
    } else {
        listOf(
            ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF,
            ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_LONGITUDE_REF,
        ).forEach { exif.setAttribute(it, null) }
    }
    val caption = metadata.caption?.trim()?.takeIf { it.isNotEmpty() }
    exif.setAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION, caption)
    exif.saveAttributes()
}

/** Copies the date, camera and location from the original picture's EXIF into [out]. */
fun copyDetails(context: Context, source: DocSource, out: File) {
    val from = source.open(context).use { ExifInterface(it) }
    val to = ExifInterface(out)
    listOf(
        ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL,
        ExifInterface.TAG_DATETIME_DIGITIZED, ExifInterface.TAG_OFFSET_TIME_ORIGINAL,
        ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL,
        ExifInterface.TAG_F_NUMBER, ExifInterface.TAG_EXPOSURE_TIME,
        ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, ExifInterface.TAG_FOCAL_LENGTH,
        ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF,
        ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_LONGITUDE_REF,
        ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_ALTITUDE_REF,
        ExifInterface.TAG_IMAGE_DESCRIPTION, ExifInterface.TAG_ARTIST, ExifInterface.TAG_COPYRIGHT,
    ).forEach { tag -> from.getAttribute(tag)?.let { to.setAttribute(tag, it) } }
    to.saveAttributes()
}
