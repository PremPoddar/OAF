package com.prempoddar.oaf.files

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class FtpShareTest {
    @Test fun networkNamesReadLikePeopleExpect() {
        assertThat(FtpShare.networkLabel("wlan0", "wlan0")).isEqualTo("Wi-Fi")
        assertThat(FtpShare.networkLabel("swlan0", "swlan0")).isEqualTo("Hotspot")
        assertThat(FtpShare.networkLabel("softap0", "softap0")).isEqualTo("Hotspot")
        assertThat(FtpShare.networkLabel("rmnet_data0", "rmnet_data0")).isEqualTo("Mobile data")
        assertThat(FtpShare.networkLabel("eth0", "eth0")).isEqualTo("Ethernet")
        assertThat(FtpShare.networkLabel("usb0", "USB")).isEqualTo("USB")
    }
}
