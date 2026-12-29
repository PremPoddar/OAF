package com.prempoddar.oaf.files

import android.content.Context
import android.content.Intent
import androidx.annotation.StringRes
import com.prempoddar.oaf.R
import com.prempoddar.oaf.files.remote.Secrets
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface
import java.security.SecureRandom

/** How this phone's files are shared over FTP. The password is kept encrypted. */
@Serializable
data class FtpSettings(
    /** The folder shared; empty for the whole of the phone's storage. */
    val folder: String = "",
    val port: Int = FtpServer.DEFAULT_PORT,
    /** Let anyone on the network in without a password. */
    val anonymous: Boolean = false,
    val user: String = "oaf",
    val secret: String = "",
    val readOnly: Boolean = false,
    /** Keep the CPU and Wi-Fi awake so transfers carry on with the screen off. */
    val keepAwake: Boolean = true,
)

/** Starting and stopping the share, and what it's doing, for the screen and the service. */
object FtpShare {
    /** One address others can use, with the network it belongs to ("Wi-Fi", "Hotspot", "Mobile data"). */
    /** [label] is the English network name; [labelRes] is its string resource, or 0 for a raw interface name. */
    data class Address(val url: String, val label: String, @StringRes val labelRes: Int = 0)

    data class State(
        val running: Boolean = false,
        val starting: Boolean = false,
        /** ftp:// addresses others can use, one per network this phone is on, local networks first. */
        val addresses: List<Address> = emptyList(),
        val clients: Int = 0,
        val log: List<String> = emptyList(),
        val error: String? = null,
    )

    const val NOTIFICATION_REQUIRED = "Android keeps sharing visible with a notification. Allow it to start."
    /** Localized form of [NOTIFICATION_REQUIRED]; prefer this at display sites. */
    @StringRes val NOTIFICATION_REQUIRED_RES: Int = R.string.sys_ftp_notification_required

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private val _settings = MutableStateFlow<FtpSettings?>(null)
    /** Set when the notification is tapped, so the app opens on the share screen. */
    val openScreen = MutableStateFlow(false)

    private fun file(context: Context) = File(context.filesDir, "ftp.json")

    fun settings(context: Context): StateFlow<FtpSettings?> {
        if (_settings.value == null) {
            val f = file(context)
            var s = runCatching { json.decodeFromString(FtpSettings.serializer(), f.readText()) }.getOrElse {
                // Keep an unparsable file aside instead of silently wiping it.
                if (f.exists()) runCatching { f.copyTo(File(context.filesDir, "ftp.json.bad"), overwrite = false) }
                FtpSettings()
            }
            // A password from the start, so the share is never open by accident.
            if (s.secret.isEmpty()) s = s.copy(secret = Secrets.encrypt(newPassword())).also { save(context, it) }
            _settings.value = s
        }
        return _settings
    }

    fun save(context: Context, s: FtpSettings) {
        _settings.value = s
        val target = file(context)
        val tmp = File(context.filesDir, "ftp.json.part-" + System.nanoTime())
        try {
            tmp.writeText(json.encodeToString(FtpSettings.serializer(), s))
            if (!tmp.renameTo(target)) { target.delete(); if (!tmp.renameTo(target)) tmp.copyTo(target, overwrite = true) }
        } finally { tmp.delete() }
    }

    fun password(s: FtpSettings): String = runCatching { Secrets.decrypt(s.secret) }.getOrDefault("")

    fun newPassword(): String {
        val r = SecureRandom()
        return (1..10).map { ALPHABET[r.nextInt(ALPHABET.length)] }.joinToString("")
    }

    /** The shared folder: the chosen one, or all of the phone's storage. */
    fun root(s: FtpSettings): File = s.folder.takeIf { it.isNotEmpty() }?.let(::File) ?: android.os.Environment.getExternalStorageDirectory()

    fun start(context: Context) {
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            update { it.copy(error = context.getString(NOTIFICATION_REQUIRED_RES), starting = false) }
            return
        }
        update { it.copy(error = null, starting = true) }
        runCatching { context.startForegroundService(Intent(context, FtpService::class.java)) }
            .onFailure { update { s -> s.copy(starting = false, error = it.message) } }
    }

    fun stop(context: Context) {
        context.startService(Intent(context, FtpService::class.java).setAction(FtpService.STOP))
    }

    internal fun update(f: (State) -> State) { _state.value = f(_state.value) }

    internal fun log(line: String) {
        val time = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date())
        update { it.copy(log = (listOf("$time  $line") + it.log).take(40)) }
    }

    /** This phone's addresses on local networks (Wi-Fi, its own hotspot, Ethernet), each labelled. */
    fun addresses(port: Int): List<Address> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { ni ->
                val label = networkLabel(ni.name, ni.displayName)
                val labelRes = networkLabelRes(ni.name, ni.displayName)
                ni.inetAddresses.toList().filterIsInstance<Inet4Address>()
                    .filter { it.isSiteLocalAddress }
                    .map { Address("ftp://${it.hostAddress}:$port", label, labelRes) }
            }
            .distinctBy { it.url }
            .sortedBy { priority(it.label) }
    }.getOrDefault(emptyList())

    /** The friendly network name for an interface such as wlan0, swlan0 or rmnet0. */
    fun networkLabel(name: String, display: String?): String {
        val n = name.lowercase()
        val d = display.orEmpty().lowercase()
        return when {
            n.startsWith("swlan") || n.contains("softap") || d.contains("hotspot") || d.contains("tether") -> "Hotspot"
            n.startsWith("wlan") || n.contains("wifi") || n.contains("wi-fi") || d.contains("wi-fi") || d.contains("wifi") -> "Wi-Fi"
            n.startsWith("rmnet") || n.startsWith("ccmni") || n.startsWith("pdp") || d.contains("mobile") || d.contains("cellular") -> "Mobile data"
            n.startsWith("eth") || d.contains("ethernet") -> "Ethernet"
            else -> display?.takeIf { it.isNotBlank() } ?: name
        }
    }

    /** String resource for the friendly network name, or 0 when [networkLabel] falls back to the raw name. */
    @StringRes
    fun networkLabelRes(name: String, display: String?): Int {
        val n = name.lowercase()
        val d = display.orEmpty().lowercase()
        return when {
            n.startsWith("swlan") || n.contains("softap") || d.contains("hotspot") || d.contains("tether") -> R.string.sys_network_hotspot
            n.startsWith("wlan") || n.contains("wifi") || n.contains("wi-fi") || d.contains("wi-fi") || d.contains("wifi") -> R.string.sys_network_wifi
            n.startsWith("rmnet") || n.startsWith("ccmni") || n.startsWith("pdp") || d.contains("mobile") || d.contains("cellular") -> R.string.sys_network_mobile_data
            n.startsWith("eth") || d.contains("ethernet") -> R.string.sys_network_ethernet
            else -> 0
        }
    }

    private fun priority(label: String) = when (label) {
        "Wi-Fi" -> 0; "Hotspot" -> 1; "Ethernet" -> 2; "Mobile data" -> 3; else -> 4
    }

    // No look-alikes (0/O, 1/l/I), so it can be read off the screen and typed on a computer.
    private const val ALPHABET = "abcdefghjkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789"
}
