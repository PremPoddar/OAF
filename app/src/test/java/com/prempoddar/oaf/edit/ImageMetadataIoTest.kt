package com.prempoddar.oaf.edit

import android.app.Application
import android.graphics.Bitmap
import androidx.exifinterface.media.ExifInterface
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDateTime

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ImageMetadataIoTest {
    private fun blank(name: String, format: ImageOps.Format): File {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val file = File(context.cacheDir, name)
        val b = Bitmap.createBitmap(32, 24, Bitmap.Config.ARGB_8888)
        file.outputStream().use { ImageOps.encode(b, format, 90, it) }
        return file
    }

    @Test fun writesAndReadsMetadataInJpegPngAndWebp() {
        val want = ImageMetadata(LocalDateTime.of(2026, 12, 16, 9, 45, 30), 28.6139, 77.2090, "Evening walk")
        for ((name, format) in listOf(
            "meta.jpg" to ImageOps.Format.JPEG,
            "meta.png" to ImageOps.Format.PNG,
            "meta.webp" to ImageOps.Format.WEBP,
        )) {
            val file = blank(name, format)
            applyMetadata(file, want)
            val exif = ExifInterface(file)
            assertThat(parseExifDate(exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL))).isEqualTo(want.taken)
            assertThat(exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL)).isNotNull()
            val latLong = exif.getLatLong()
            assertThat(latLong).isNotNull()
            assertThat(latLong!![0]).isWithin(1e-4).of(28.6139)
            assertThat(latLong[1]).isWithin(1e-4).of(77.2090)
            assertThat(exif.getAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION)).isEqualTo("Evening walk")
        }
    }

    @Test fun readsMetadataThroughInputStreamForEveryFormat() {
        val want = ImageMetadata(LocalDateTime.of(2026, 12, 16, 9, 45, 30), 28.6139, 77.2090, "Stream")
        for ((name, format) in listOf(
            "stream.jpg" to ImageOps.Format.JPEG,
            "stream.png" to ImageOps.Format.PNG,
            "stream.webp" to ImageOps.Format.WEBP,
        )) {
            val file = blank(name, format)
            applyMetadata(file, want)
            val exif = file.inputStream().use { ExifInterface(it) }
            assertThat(parseExifDate(exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL))).isEqualTo(want.taken)
            assertThat(exif.getLatLong()).isNotNull()
        }
    }

    @Test fun clearingMetadataRemovesTheFields() {
        val file = blank("clear.jpg", ImageOps.Format.JPEG)
        applyMetadata(file, ImageMetadata(LocalDateTime.of(2026, 12, 16, 9, 45, 30), 28.6139, 77.2090, "Caption"))
        applyMetadata(file, ImageMetadata())
        val exif = ExifInterface(file)
        assertThat(exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)).isNull()
        assertThat(exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL)).isNull()
        assertThat(exif.getLatLong()).isNull()
        assertThat(exif.getAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION)).isNull()
    }
}
