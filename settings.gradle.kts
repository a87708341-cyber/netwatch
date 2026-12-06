pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositories { google(); mavenCentral() }
}
rootProject.name = "NetWatch"
include(":app")
plugins {
    id("com.android.application") version "8.7.3" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21" apply false
}
org.gradle.jvmargs=-Xmx2048m
android.useAndroidX=true
kotlin.code.style=officialplugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.venice.netwatch"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.venice.netwatch"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
    }
    buildTypes { release { isMinifyEnabled = false } }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.navigation:navigation-compose:2.8.5")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
}<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android">

    <uses-permission android:name="android.permission.INTERNET"/>
    <uses-permission android:name="android.permission.ACCESS_NETWORK_STATE"/>
    <uses-permission android:name="android.permission.ACCESS_WIFI_STATE"/>
    <uses-permission android:name="android.permission.CHANGE_WIFI_MULTICAST_STATE"/>
    <uses-permission android:name="android.permission.POST_NOTIFICATIONS"/>
    <uses-permission android:name="android.permission.NEARBY_WIFI_DEVICES"
        android:usesPermissionFlags="neverForLocation"/>
    <uses-permission android:name="android.permission.ACCESS_FINE_LOCATION"
        android:maxSdkVersion="32"/>

    <application
        android:label="NetWatch"
        android:icon="@android:drawable/ic_menu_compass"
        android:theme="@android:style/Theme.Material.NoActionBar"
        android:allowBackup="true">

        <activity
            android:name=".MainActivity"
            android:exported="true"
            android:configChanges="orientation|screenSize|keyboardHidden">
            <intent-filter>
                <action android:name="android.intent.action.MAIN"/>
                <category android:name="android.intent.category.LAUNCHER"/>
            </intent-filter>
        </activity>
    </application>
</manifest>name: Build APK
on:
  push:
    branches: [ main ]
  workflow_dispatch:

jobs:
  build:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: '17'
      - uses: gradle/actions/setup-gradle@v4
        with:
          gradle-version: '8.9'
      - name: Compilar APK
        run: gradle :app:assembleDebug --no-daemon
      - uses: actions/upload-artifact@v4
        with:
          name: NetWatch-APK
          path: app/build/outputs/apk/debug/app-debug.apkpackage com.venice.netwatch

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.TrafficStats
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import javax.net.ssl.HttpsURLConnection

// ---------- Modelo ----------
enum class DeviceType { ROUTER, PHONE, LAPTOP, TV, CONSOLE, CAMERA, PRINTER, IOT, UNKNOWN }
enum class BlockMode { NONE, PAUSED, BLOCKED }

data class Device(
    val mac: String,
    val ip: String,
    val hostname: String? = null,
    val vendor: String? = null,
    val type: DeviceType = DeviceType.UNKNOWN,
    val nickname: String? = null,
    val isOnline: Boolean = false,
    val blockMode: BlockMode = BlockMode.NONE,
    val isFavorite: Boolean = false,
    val firstSeen: Long = System.currentTimeMillis(),
    val lastSeen: Long = System.currentTimeMillis(),
    val openPorts: List<Int> = emptyList()
)

data class Event(val mac: String, val kind: String, val at: Long)

// ---------- Persistencia ----------
class Store(ctx: Context) {
    private val file = File(ctx.filesDir, "devices.json")
    private val _devices = MutableStateFlow<List<Device>>(emptyList())
    val devices: StateFlow<List<Device>> = _devices
    private val _events = MutableStateFlow<List<Event>>(emptyList())
    val events: StateFlow<List<Event>> = _events

    init { load() }

    private fun load() = runCatching {
        val arr = JSONArray(file.readText())
        _devices.value = (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            Device(
                mac = o.getString("mac"),
                ip = o.optString("ip"),
                hostname = o.optString("hostname").ifEmpty { null },
                vendor = o.optString("vendor").ifEmpty { null },
                type = runCatching { DeviceType.valueOf(o.optString("type", "UNKNOWN")) }
                    .getOrDefault(DeviceType.UNKNOWN),
                nickname = o.optString("nickname").ifEmpty { null },
                blockMode = runCatching { BlockMode.valueOf(o.optString("block", "NONE")) }
                    .getOrDefault(BlockMode.NONE),
                isFavorite = o.optBoolean("fav"),
                firstSeen = o.optLong("firstSeen", System.currentTimeMillis()),
                lastSeen = o.optLong("lastSeen", System.currentTimeMillis())
            )
        }
    }

    private fun save() = runCatching {
        val arr = JSONArray()
        _devices.value.forEach { d ->
            arr.put(JSONObject().apply {
                put("mac", d.mac); put("ip", d.ip)
                put("hostname", d.hostname ?: ""); put("vendor", d.vendor ?: "")
                put("type", d.type.name); put("nickname", d.nickname ?: "")
                put("block", d.blockMode.name); put("fav", d.isFavorite)
                put("firstSeen", d.firstSeen); put("lastSeen", d.lastSeen)
            })
        }
        file.writeText(arr.toString())
    }

    fun upsert(d: Device) {
        val old = _devices.value.firstOrNull { it.mac == d.mac }
        val merged = if (old == null) d else d.copy(
            firstSeen = old.firstSeen,
            blockMode = old.blockMode,
            nickname = d.nickname ?: old.nickname,
            isFavorite = old.isFavorite
        )
        _devices.value = (_devices.value.filterNot { it.mac == d.mac } + merged)
            .sortedWith(compareByDescending<Device> { it.isOnline }.thenByDescending { it.lastSeen })
        save()
    }

    fun setBlock(mac: String, mode: BlockMode) {
        _devices.value = _devices.value.map { if (it.mac == mac) it.copy(blockMode = mode) else it }
        save()
    }

    fun rename(mac: String, name: String?) {
        _devices.value = _devices.value.map { if (it.mac == mac) it.copy(nickname = name) else it }
        save()
    }

    fun toggleFav(mac: String) {
        _devices.value = _devices.value.map { if (it.mac == mac) it.copy(isFavorite = !it.isFavorite) else it }
        save()
    }

    fun markOffline(except: Set<String>) {
        _devices.value = _devices.value.map {
            if (it.mac !in except && it.isOnline) it.copy(isOnline = false) else it
        }
        save()
    }

    fun addEvent(mac: String, kind: String) {
        _events.value = (listOf(Event(mac, kind, System.currentTimeMillis())) + _events.value).take(300)
    }

    fun device(mac: String): Device? = _devices.value.firstOrNull { it.mac == mac }
}

// ---------- Utilidades de red ----------
object Net {
    fun localIp(): String? = runCatching {
        java.net.NetworkInterface.getNetworkInterfaces().toList()
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
            ?.hostAddress
    }.getOrNull()

    fun gateway(): String? = runCatching {
        val line = File("/proc/net/route").readLines().drop(1)
            .firstOrNull { it.split("\t").getOrNull(1) == "00000000" } ?: return null
        val hex = line.split("\t").getOrNull(2) ?: return null
        hex.chunked(2).reversed().joinToString("")
            .chunked(2).map { it.toInt(16) }.joinToString(".")
    }.getOrNull()

    suspend fun ping(ip: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            ProcessBuilder("ping", "-c", "1", "-W", "1", ip)
                .redirectErrorStream(true).start().waitFor() == 0
        }.getOrDefault(false)
    }

    suspend fun tcp(ip: String, port: Int, timeout: Int = 700): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                Socket().use { it.connect(InetSocketAddress(ip, port), timeout) }
                true
            }.getOrDefault(false)
        }

    fun arpTable(): Map<String, String> = runCatching {
        File("/proc/net/arp").readLines().drop(1)
            .map { it.trim().split(Regex("\\s+")) }
            .filter { it.size > 3 && it[3] != "00:00:00:00:00:00" }
            .associate { it[0] to it[3] }
    }.getOrDefault(emptyMap())

    fun vendor(mac: String): String? {
        val p = mac.uppercase().replace(":", "").take(6)
        return VENDORS[p]
    }

    suspend fun reverseDns(ip: String): String? = withContext(Dispatchers.IO) {
        runCatching { InetAddress.getByName(ip).canonicalHostName }
            .getOrNull()?.takeIf { it != ip }
    }

    suspend fun ssdp(ms: Int = 1800): Map<String, String> = withContext(Dispatchers.IO) {
        val found = mutableMapOf<String, String>()
        runCatching {
            val msg = ("M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\n" +
                "MAN: \"ssdp:discover\"\r\nMX: 2\r\nST: ssdp:all\r\n\r\n").toByteArray()
            DatagramSocket().use { s ->
                s.soTimeout = 400
                repeat(2) {
                    s.send(DatagramPacket(msg, msg.size, InetAddress.getByName("239.255.255.250"), 1900))
                }
                val deadline = System.currentTimeMillis() + ms
                val buf = ByteArray(2048)
                while (System.currentTimeMillis() < deadline) {
                    val p = DatagramPacket(buf, buf.size)
                    runCatching { s.receive(p) }.onSuccess {
                        val text = String(p.data, 0, p.length)
                        val server = text.lineSequence()
                            .firstOrNull { it.startsWith("SERVER:", true) }?.substringAfter(":")?.trim()
                        val ip = p.address.hostAddress
                        if (server != null) found[ip] = server
                    }
                }
            }
        }
        found
    }

    suspend fun scanPorts(ip: String): List<Int> = withContext(Dispatchers.IO) {
        PORTS.filter { (port, _) -> runCatching {
            Socket().use { it.connect(InetSocketAddress(ip, port), 500) }; true
        }.getOrDefault(false) }.map { it.first }
    }

    fun wol(mac: String): Boolean = runCatching {
        val hw = mac.split(":").map { it.toInt(16).toByte() }.toByteArray()
        val pkt = ByteArray(6 + 16 * 6)
        for (i in 0 until 6) pkt[i] = 0xFF.toByte()
        for (i in 0 until 16) System.arraycopy(hw, 0, pkt, 6 + i * 6, 6)
        DatagramSocket().use {
            it.broadcast = true
            it.send(DatagramPacket(pkt, pkt.size, InetAddress.getByName("255.255.255.255"), 9))
        }
        true
    }.getOrDefault(false)

    suspend fun traceroute(host: String): List<String> = withContext(Dispatchers.IO) {
        (1..15).map { ttl ->
            val out = runCatching {
                val p = ProcessBuilder("ping", "-c", "1", "-W", "1", "-t", ttl.toString(), host)
                    .redirectErrorStream(true).start()
                p.inputStream.bufferedReader().readText()
            }.getOrDefault("")
            val from = Regex("From ([0-9.]+)").find(out)?.groupValues?.get(1)
            from ?: host
        }
    }

    suspend fun speedTest(): Double = withContext(Dispatchers.IO) {
        runCatching {
            val start = System.currentTimeMillis()
            var bytes = 0L
            val url = URL("https://speed.cloudflare.com/__down?bytes=8000000")
            (url.openConnection() as HttpsURLConnection).apply {
                connectTimeout = 8000; readTimeout = 15000
            }.inputStream.use { s ->
                val b = ByteArray(64 * 1024)
                while (true) { val n = s.read(b); if (n < 0) break; bytes += n }
            }
            val secs = ((System.currentTimeMillis() - start) / 1000.0).coerceAtLeast(0.5)
            (bytes * 8 / 1_000_000.0) / secs
        }.getOrDefault(0.0)
    }

    val PORTS = listOf(
        21 to "FTP", 22 to "SSH", 23 to "Telnet", 53 to "DNS", 80 to "HTTP",
        443 to "HTTPS", 445 to "SMB", 554 to "RTSP", 1883 to "MQTT",
        5000 to "UPnP", 8009 to "Cast", 8080 to "HTTP-alt", 8443 to "HTTPS-alt",
        9100 to "Impresora"
    )

    val VENDORS = mapOf(
        "001A11" to "Google", "3C5AB4" to "Google", "F4F5D8" to "Google",
        "001B63" to "Apple", "3C0754" to "Apple", "F0DBF8" to "Apple",
        "001E58" to "D-Link", "0024B2" to "Netgear", "C03F0E" to "Netgear",
        "001839" to "Cisco", "0026BB" to "Apple", "B827EB" to "Raspberry Pi",
        "001DD8" to "Microsoft", "7CBB8A" to "Nintendo", "98B6E9" to "Nintendo",
        "0019FD" to "Sony", "FC0FE6" to "Samsung", "8C7712" to "Samsung",
        "001E75" to "LG", "C8A6EF" to "Samsung", "00A0F8" to "Zebra",
        "001CF0" to "D-Link", "44D9E7" to "Ubiquiti", "F09FC2" to "Ubiquiti",
        "D8F15B" to "Espressif", "246F28" to "Espressif", "AC67B2" to "Espressif",
        "001A79" to "TP-Link", "50C7BF" to "TP-Link", "A42BB0" to "TP-Link",
        "001CC4" to "HP", "3C4A92" to "HP", "002673" to "Brother",
        "0000F0" to "Samsung", "001DBA" to "Sony"
    )
}

// ---------- Escáner ----------
class Scanner(private val store: Store) {
    private val sem = Semaphore(64)

    suspend fun scan(): Int {
        val ip = Net.localIp() ?: return 0
        val base = ip.substringBeforeLast('.')
        val ssdp = Net.ssdp()
        val found = mutableSetOf<String>()

        val results = mutableListOf<Device>()
        (1..254).map { host ->
            viewModelScopeHelper {
                sem.withPermit {
                    val target = "$base.$host"
                    val alive = Net.ping(target) || Net.tcp(target, 80) || Net.tcp(target, 443) ||
                        Net.tcp(target, 22) || Net.tcp(target, 445)
                    if (!alive) return@withPermit
                    val mac = Net.arpTable()[target] ?: "ip:$target"
                    val hostName = Net.reverseDns(target)
                    val v = Net.vendor(mac) ?: ssdp[target]?.let { Net.vendor(mac) }
                    results += Device(
                        mac = mac, ip = target, hostname = hostName, vendor = v,
                        type = classify(v, hostName, target), isOnline = true
                    )
                    synchronized(found) { found += mac }
                }
            }
        }.joinAll()

        val existing = store.devices.value.associateBy { it.mac }
        results.forEach { d ->
            store.upsert(d)
            if (existing[d.mac] == null) store.addEvent(d.mac, "SE UNIÓ")
        }
        store.markOffline(found)
        return results.size
    }

    private fun classify(vendor: String?, host: String?, ip: String): DeviceType {
        val v = vendor?.lowercase() ?: ""
        val h = host?.lowercase() ?: ""
        return when {
            ip.endsWith(".1") || "cisco" in v || "ubiquiti" in v -> DeviceType.ROUTER
            "samsung" in v && "tv" in h || "sony" in v || "lg" in v && "tv" in h -> DeviceType.TV
            "nintendo" in v || "sony interactive" in v -> DeviceType.CONSOLE
            "brother" in v || "hp" in v || "epson" in v -> DeviceType.PRINTER
            "espressif" in v || "raspberry" in v -> DeviceType.IOT
            "apple" in v && "iphone" in h -> DeviceType.PHONE
            "laptop" in h || "pc" in h -> DeviceType.LAPTOP
            else -> DeviceType.UNKNOWN
        }
    }
}

private fun viewModelScopeHelper(block: suspend () -> Unit) =
    kotlinx.coroutines.GlobalScope.launch(Dispatchers.IO) { block() }

// ---------- Control de dispositivos ----------
class Controller {
    private var root = false
    suspend fun init() {
        root = withContext(Dispatchers.IO) {
            runCatching { ProcessBuilder("su", "-c", "id").start().waitFor() == 0 }.getOrDefault(false)
        }
    }

    fun hasRoot() = root

    private suspend fun sh(cmd: String): Boolean = withContext(Dispatchers.IO) {
        runCatching { ProcessBuilder("su", "-c", cmd).start().waitFor() == 0 }.getOrDefault(false)
    }

    suspend fun pause(mac: String): Boolean {
        if (!root) return false
        val m = mac.uppercase()
        if (sh("arptables -A FORWARD -m mac --mac-source $m -j DROP")) return true
        return sh("iptables -A FORWARD -m mac --mac-source $m -j DROP")
    }

    suspend fun resume(mac: String): Boolean {
        if (!root) return false
        val m = mac.uppercase()
        if (sh("arptables -D FORWARD -m mac --mac-source $m -j DROP")) return true
        return sh("iptables -D FORWARD -m mac --mac-source $m -j DROP")
    }

    suspend fun block(mac: String): Boolean = pause(mac)
    suspend fun unblock(mac: String): Boolean = resume(mac)
}

// ---------- ViewModel ----------
class NetVm(private val store: Store) : ViewModel() {
    val scanner = Scanner(store)
    val controller = Controller()
    val devices = store.devices
    val events = store.events
    val scanning = MutableStateFlow(false)
    val message = MutableStateFlow<String?>(null)
    val networkName = MutableStateFlow("Red local")
    val speed = MutableStateFlow(0.0)

    init { viewModelScope.launch { controller.init() } }

    fun scan() = viewModelScope.launch {
        if (scanning.value) return@launch
        scanning.value = true
        message.value = null
        val n = runCatching { scanner.scan() }.getOrDefault(0)
        scanning.value = false
        message.value = "$n dispositivos encontrados"
    }

    fun pause(mac: String) = viewModelScope.launch {
        val d = store.device(mac) ?: return@launch
        val wantPause = d.blockMode == BlockMode.NONE
        val ok = if (wantPause) controller.pause(mac) else controller.resume(mac)
        store.setBlock(mac, if (wantPause) BlockMode.PAUSED else BlockMode.NONE)
        store.addEvent(mac, if (wantPause) "PAUSADO" else "REANUDADO")
        message.value = if (ok) "Internet ${if (wantPause) "pausado" else "restaurado"}"
        else "Cambio local (sin root ni router compatible)"
    }

    fun block(mac: String) = viewModelScope.launch {
        val d = store.device(mac) ?: return@launch
        val wantBlock = d.blockMode != BlockMode.BLOCKED
        val ok = if (wantBlock) controller.block(mac) else controller.unblock(mac)
        store.setBlock(mac, if (wantBlock) BlockMode.BLOCKED else BlockMode.NONE)
        store.addEvent(mac, if (wantBlock) "BLOQUEADO" else "DESBLOQUEADO")
        message.value = if (ok) "Dispositivo ${if (wantBlock) "bloqueado" else "liberado"}"
        else "Cambio local (sin root ni router compatible)"
    }

    fun rename(mac: String, name: String?) = store.rename(mac, name)
    fun fav(mac: String) = store.toggleFav(mac)
    fun wake(mac: String) = viewModelScope.launch {
        val ok = Net.wol(mac)
        message.value = if (ok) "Paquete WoL enviado" else "No se pudo enviar"
    }
    fun ports(mac: String) = viewModelScope.launch {
        val d = store.device(mac) ?: return@launch
        val p = Net.scanPorts(d.ip)
        store.upsert(d.copy(openPorts = p))
    }
    fun runSpeed() = viewModelScope.launch {
        message.value = "Midiendo..."
        speed.value = Net.speedTest()
        message.value = "%.1f Mbps".format(speed.value)
    }
}

// ---------- UI ----------
private val Navy = Color(0xFF0A1622)
private val CardColor = Color(0xFF162834)
private val Teal = Color(0xFF2EE6A8)
private val Amber = Color(0xFFFFB300)

@Composable
fun NetTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Teal, background = Navy, surface = Navy,
            surfaceVariant = CardColor, onPrimary = Color(0xFF00281B),
            onBackground = Color(0xFFE6EDF3), onSurface = Color(0xFFE6EDF3)
        ),
        content = content
    )
}

fun typeIcon(t: DeviceType) = when (t) {
    DeviceType.ROUTER -> Icons.Default.Router
    DeviceType.PHONE -> Icons.Default.Smartphone
    DeviceType.LAPTOP -> Icons.Default.Laptop
    DeviceType.TV -> Icons.Default.Tv
    DeviceType.CONSOLE -> Icons.Default.SportsEsports
    DeviceType.CAMERA -> Icons.Default.Videocam
    DeviceType.PRINTER -> Icons.Default.Print
    DeviceType.IOT -> Icons.Default.Memory
    DeviceType.UNKNOWN -> Icons.Default.DevicesOther
}

class MainActivity : ComponentActivity() {
    private val perms = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val need = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= 33) {
            need += Manifest.permission.NEARBY_WIFI_DEVICES
            need += Manifest.permission.POST_NOTIFICATIONS
        } else {
            need += Manifest.permission.ACCESS_FINE_LOCATION
        }
        need.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }.takeIf { it.isNotEmpty() }?.let { perms.launch(it.toTypedArray()) }

        setContent { NetTheme { App(this) } }
    }
}

@Composable
fun App(ctx: Context) {
    val store = remember { Store(ctx.applicationContext) }
    val vm: NetVm = viewModel(factory = object : androidx.lifecycle.ViewModelProvider.Factory {
        override fun <T : ViewModel> create(modelClass: Class<T>): T = @Suppress("UNCHECKED_CAST") (NetVm(store) as T)
    })
    val nav = rememberNavController()
    val snack = remember { SnackbarHostState() }
    val msg by vm.message.collectAsStateWithLifecycle()

    LaunchedEffect(msg) { msg?.let { snack.showSnackbar(it); vm.message.value = null } }

    val route by nav.currentBackStackEntryAsState()
    val current = route?.destination?.route

    Scaffold(
        snackbarHost = { SnackbarHost(snack) },
        bottomBar = {
            if (current == "list" || current == "tools" || current == "history" || current == "settings") {
                NavigationBar(containerColor = CardColor) {
                    NavigationBarItem(current == "list", { nav.navigate("list") },
                        { Icon(Icons.Default.Devices, null) }, label = { Text("Red") })
                    NavigationBarItem(current == "tools", { nav.navigate("tools") },
                        { Icon(Icons.Default.Build, null) }, label = { Text("Herramientas") })
                    NavigationBarItem(current == "history", { nav.navigate("history") },
                        { Icon(Icons.Default.History, null) }, label = { Text("Historial") })
                    NavigationBarItem(current == "settings", { nav.navigate("settings") },
                        { Icon(Icons.Default.Settings, null) }, label = { Text("Ajustes") })
                }
            }
        }
    ) { pad ->
        NavHost(nav, "list", Modifier.padding(pad)) {
            composable("list") { ListScreen(vm, onOpen = { nav.navigate("detail/$it") }) }
            composable("detail/{mac}") { back ->
                val mac = back.arguments?.getString("mac") ?: return@composable
                DetailScreen(vm, mac, onBack = { nav.popBackStack() })
            }
            composable("tools") { ToolsScreen(vm) }
            composable("history") { HistoryScreen(vm) }
            composable("settings") { SettingsScreen(vm) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListScreen(vm: NetVm, onOpen: (String) -> Unit) {
    val devices by vm.devices.collectAsStateWithLifecycle()
    val scanning by vm.scanning.collectAsStateWithLifecycle()
    val online = devices.count { it.isOnline }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Column {
                Text("NetWatch", fontWeight = FontWeight.Bold)
                Text("$online en línea · ${devices.size} conocidos",
                    fontSize = 12.sp, color = Teal)
            } },
            actions = {
                IconButton(onClick = { vm.scan() }, enabled = !scanning) {
                    if (scanning) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    else Icon(Icons.Default.Refresh, "Escanear")
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = CardColor)
        )
        if (devices.isEmpty()) {
            Box(Modifier.fillMaxSize(), Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.WifiFind, null, Modifier.size(56.dp), tint = Teal)
                    Spacer(Modifier.height(12.dp))
                    Text("Pulsa escanear para descubrir la red")
                }
            }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(devices, key = { it.mac }) { d ->
                    ListItem(
                        modifier = Modifier.clickable { onOpen(d.mac) },
                        leadingContent = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(8.dp).background(
                                    if (d.isOnline) Teal else Color.Gray, CircleShape))
                                Spacer(Modifier.width(10.dp))
                                Icon(typeIcon(d.type), null, tint = if (d.isOnline) Teal else Color.Gray)
                            }
                        },
                        headlineContent = { Text(d.nickname ?: d.hostname ?: d.ip) },
                        supportingContent = {
                            Text("${d.vendor ?: "Desconocido"} · ${d.ip}", fontSize = 12.sp)
                        },
                        trailingContent = {
                            when (d.blockMode) {
                                BlockMode.PAUSED -> Icon(Icons.Default.PauseCircle, null, tint = Amber)
                                BlockMode.BLOCKED -> Icon(Icons.Default.Block, null, tint = Color(0xFFEF5350))
                                BlockMode.NONE -> {}
                            }
                        },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent)
                    )
                    HorizontalDivider(color = Color(0xFF1E3542))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(vm: NetVm, mac: String, onBack: () -> Unit) {
    val devices by vm.devices.collectAsStateWithLifecycle()
    val d = devices.firstOrNull { it.mac == mac }
    val history = remember { mutableStateListOf<Float>() }

    LaunchedEffect(Unit) {
        var last = TrafficStats.getTotalRxBytes()
        while (true) {
            delay(1000)
            val now = TrafficStats.getTotalRxBytes()
            history.add(((now - last) / 1024f).coerceAtLeast(0f))
            if (history.size > 40) history.removeAt(0)
            last = now
        }
    }

    if (d == null) { LaunchedEffect(Unit) { onBack() }; return }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Atrás") }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { vm.fav(mac) }) {
                Icon(Icons.Default.Star, null, tint = if (d.isFavorite) Amber else Color.Gray)
            }
        }

        Icon(typeIcon(d.type), null, Modifier.size(64.dp), tint = Teal)
        Spacer(Modifier.height(8.dp))
        Text(d.nickname ?: d.hostname ?: "Dispositivo", fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text("${d.ip} · ${d.mac}", fontSize = 13.sp, color = Color(0xFF8FA9B8))
        Text(d.vendor ?: "Fabricante desconocido", fontSize = 13.sp, color = Teal)
        Spacer(Modifier.height(20.dp))

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = { vm.pause(mac) },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = Amber, contentColor = Color.Black)
            ) {
                Icon(if (d.blockMode == BlockMode.PAUSED) Icons.Default.PlayArrow else Icons.Default.Pause, null)
                Spacer(Modifier.width(6.dp))
                Text(if (d.blockMode == BlockMode.PAUSED) "Reanudar" else "Pausar internet")
            }
            OutlinedButton(onClick = { vm.block(mac) }, modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.Block, null)
                Spacer(Modifier.width(6.dp))
                Text(if (d.blockMode == BlockMode.BLOCKED) "Liberar" else "Bloquear")
            }
        }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(onClick = { vm.wake(mac) }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.PowerSettingsNew, null); Spacer(Modifier.width(6.dp)); Text("Wake-on-LAN")
        }

        Spacer(Modifier.height(24.dp))
        Text("Tráfico del móvil", fontSize = 13.sp, color = Color(0xFF8FA9B8))
        Canvas(Modifier.fillMaxWidth().height(70.dp).background(CardColor, RoundedCornerShape(10.dp))) {
            if (history.size < 2) return@Canvas
            val max = history.max().coerceAtLeast(1f)
            for (i in 1 until history.size) {
                val x1 = size.width * (i - 1) / (history.size - 1)
                val x2 = size.width * i / (history.size - 1)
                drawLine(Teal,
                    Offset(x1, size.height - history[i - 1] / max * size.height),
                    Offset(x2, size.height - history[i] / max * size.height),
                    strokeWidth = 3f, cap = StrokeCap.Round)
            }
        }

        Spacer(Modifier.height(24.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Puertos abiertos", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { vm.ports(mac) }) { Text("Escanear") }
        }
        if (d.openPorts.isEmpty()) Text("Sin datos", fontSize = 13.sp, color = Color(0xFF8FA9B8))
        else d.openPorts.forEach { p ->
            val label = Net.PORTS.firstOrNull { it.first == p }?.second ?: ""
            Text("$p  $label", fontSize = 14.sp, color = Teal, modifier = Modifier.padding(vertical = 2.dp))
        }

        Spacer(Modifier.height(24.dp))
        Text("Primera vez: ${java.text.DateFormat.getDateTimeInstance()
            .format(java.util.Date(d.firstSeen))}", fontSize = 12.sp, color = Color(0xFF8FA9B8))
        Text("Última vez: ${java.text.DateFormat.getDateTimeInstance()
            .format(java.util.Date(d.lastSeen))}", fontSize = 12.sp, color = Color(0xFF8FA9B8))
        Spacer(Modifier.height(40.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolsScreen(vm: NetVm) {
    var result by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val speed by vm.speed.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("Herramientas", fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(16.dp))
        ToolCard("Test de velocidad", "Mide tu conexión") {
            scope.launch { vm.runSpeed() }
        }
        if (speed > 0) Text("%.1f Mbps".format(speed), color = Teal, fontSize = 20.sp,
            modifier = Modifier.padding(vertical = 8.dp))
        ToolCard("Puerta de enlace", "Ver router") {
            scope.launch { result = "Router: ${Net.gateway() ?: "no detectado"}" }
        }
        ToolCard("Mi IP local", "Ver dirección") {
            scope.launch { result = "IP: ${Net.localIp() ?: "sin red"}" }
        }
        ToolCard("Traceroute", "Ruta hasta 1.1.1.1") {
            scope.launch {
                result = "Traza...\n" + Net.traceroute("1.1.1.1").joinToString("\n")
            }
        }
        if (result.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            Card(colors = CardDefaults.cardColors(containerColor = CardColor)) {
                Text(result, Modifier.padding(12.dp), fontSize = 13.sp)
            }
        }
    }
}

@Composable
fun ToolCard(title: String, sub: String, onClick: () -> Unit) {
    Card(
        Modifier.fillMaxWidth().padding(vertical = 5.dp).clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = CardColor)
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold)
                Text(sub, fontSize = 12.sp, color = Color(0xFF8FA9B8))
            }
            Icon(Icons.Default.ChevronRight, null, tint = Teal)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(vm: NetVm) {
    val events by vm.events.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        TopAppBar(title = { Text("Historial") },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = CardColor))
        if (events.isEmpty()) Box(Modifier.fillMaxSize(), Alignment.Center) { Text("Sin eventos") }
        else LazyColumn {
            items(events) { e ->
                ListItem(
                    headlineContent = { Text(e.mac) },
                    supportingContent = {
                        Text(java.text.DateFormat.getDateTimeInstance()
                            .format(java.util.Date(e.at)), fontSize = 12.sp)
                    },
                    trailingContent = { Text(e.kind, color = Teal, fontSize = 12.sp) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent)
                )
                HorizontalDivider(color = Color(0xFF1E3542))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(vm: NetVm) {
    Column(Modifier.fillMaxSize()) {
        TopAppBar(title = { Text("Ajustes") },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = CardColor))
        Column(Modifier.padding(16.dp)) {
            Card(colors = CardDefaults.cardColors(containerColor = CardColor)) {
                Column(Modifier.padding(14.dp)) {
                    Text("Modo de bloqueo", fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (vm.controller.hasRoot())
                            "Root detectado: el bloqueo actúa en el móvil."
                        else
                            "Sin root: el bloqueo se marca localmente. Para cortar de verdad, "
                                + "hace falta root o un router compatible.",
                        fontSize = 13.sp, color = Color(0xFF8FA9B8)
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            Text("NetWatch 1.0 · clon de funciones de Fing", fontSize = 12.sp,
                color = Color(0xFF8FA9B8))
        }
    }
}
