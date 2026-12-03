import java.net.Inet4Address
import java.net.NetworkInterface

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.jetbrains.kotlin.android)
}

android {
    namespace = "com.eglepaw.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.eglepaw.app"
        minSdk = 26
        targetSdk = 34
        versionCode = (project.findProperty("versionCode") as String).toInt()
        versionName = project.findProperty("versionName") as String

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        setProperty("archivesBaseName", "$applicationId-$versionName")

        val updateFeedUrl =
            (project.findProperty("updateFeedUrl") as String?)
                ?: ""
        buildConfigField(
            "String",
            "UPDATE_FEED_URL",
            "\"${updateFeedUrl.replace("\\", "\\\\").replace("\"", "\\\"")}\"",
        )
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
    }

    signingConfigs {
        create("release") {
            storeFile = file(System.getenv("EGLEPAW_KEYSTORE_PATH") ?: "/dev/null")
            storePassword = System.getenv("EGLEPAW_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("EGLEPAW_KEYSTORE_KEY_ALIAS")
            keyPassword = System.getenv("EGLEPAW_KEYSTORE_KEY_PASSWORD")
        }
    }

    // 常见虚拟/隧道网卡前缀，探测局域网 IP 时跳过。
    val VIRTUAL_IFACE_PREFIXES =
        listOf("utun", "tun", "tap", "vnic", "bridge", "awdl", "llw", "ap", "vmenet", "vmnet")

    // 自动探测当前机器的局域网 IPv4。扫描物理网卡（排除 loopback、点对点 VPN 隧道
    // 及常见虚拟网卡），优先 en0/eth0/wlan0，其次按网段 192.168 > 10 > 172.16-31。
    // 探测失败回退 127.0.0.1。
    fun detectLanIp(): String {
        data class Candidate(val name: String, val address: String)

        val candidates = mutableListOf<Candidate>()
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return "127.0.0.1"
            for (nif in interfaces) {
                try {
                    if (!nif.isUp || nif.isLoopback || nif.isPointToPoint()) continue
                    val name = nif.name
                    if (VIRTUAL_IFACE_PREFIXES.any { name.startsWith(it) }) continue
                    for (addr in nif.inetAddresses) {
                        val v4 = addr as? Inet4Address ?: continue
                        if (v4.isLoopbackAddress || !v4.isSiteLocalAddress) continue
                        candidates.add(Candidate(name, v4.hostAddress))
                        break
                    }
                } catch (_: Exception) {
                }
            }
        } catch (_: Exception) {
        }
        if (candidates.isEmpty()) return "127.0.0.1"
        fun nameRank(name: String): Int = when {
            name == "en0" -> 0
            name.startsWith("en") || name.startsWith("eth") || name.startsWith("wlan") -> 1
            else -> 2
        }
        fun addrRank(address: String): Int = when {
            address.startsWith("192.168.") -> 0
            address.startsWith("10.") -> 1
            else -> 2
        }
        return candidates.sortedWith(compareBy({ nameRank(it.name) }, { addrRank(it.address) }))
            .first().address
    }

    // 立即登录（反向连接）网关地址与内置 API 密钥：debug 打测试值，release 打生产值，
    // 均来自 gradle.properties，可用 -P 覆盖。地址支持 {lanIp} 占位符。
    fun builtinEscaped(propertyKey: String, requireWsScheme: Boolean): String {
        val value = (project.findProperty(propertyKey) as String?).orEmpty().trim()
            .replace("{lanIp}", detectLanIp())
        require(
            value.isEmpty() || !requireWsScheme ||
                value.startsWith("ws://") || value.startsWith("wss://")
        ) {
            "$propertyKey must start with ws:// or wss://"
        }
        return value.replace("\\", "\\\\").replace("\"", "\\\"")
    }

    buildTypes {
        debug {
            buildConfigField("String", "EGLEPAW_WS_URL", "\"${builtinEscaped("eglepawWsUrlTest", requireWsScheme = true)}\"")
            buildConfigField("String", "EGLEPAW_API_KEY", "\"${builtinEscaped("eglepawApiKeyTest", requireWsScheme = false)}\"")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            buildConfigField(
                "String",
                "EGLEPAW_WS_URL",
                "\"${builtinEscaped("eglepawWsUrlProduction", requireWsScheme = true)}\"",
            )
            buildConfigField(
                "String",
                "EGLEPAW_API_KEY",
                "\"${builtinEscaped("eglepawApiKeyProduction", requireWsScheme = false)}\"",
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }
    kotlinOptions {
        jvmTarget = "1.8"
    }
}

dependencies {

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation(libs.androidx.recyclerview)
    implementation(libs.androidx.swiperefreshlayout)
    implementation(libs.java.websocket)
    implementation(libs.webrtc)
    implementation(libs.okhttp)
    implementation(libs.zxing.core)
    testImplementation(libs.junit)
    testImplementation(libs.json)
    testImplementation(libs.mockk)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
}
