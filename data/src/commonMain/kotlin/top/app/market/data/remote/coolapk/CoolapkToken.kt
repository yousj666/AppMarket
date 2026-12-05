package top.app.market.data.remote.coolapk

import top.app.market.data.platform.md5
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.random.Random
import kotlin.time.Clock

/**
 * 酷安 V2 `X-App-Token` 生成。
 *
 * 算法来源：Coolapk-UWP / XiaoMengXinX FuckCoolapkTokenV2（经 Obtainium
 * `lib/app_sources/coolapk.dart` 交叉验证），沙箱实测：同一算法生成的 token
 * 调 `GET /v6/search?type=apk` 返回 200（见 CoolapkApi 注释）。
 *
 * 设备码每次请求随机生成（与 Obtainium 一致，无需落盘）；服务端只校验 token
 * 本身，不校验设备码是否注册。注意：V2 盐钥 `dcf01e56…` 是酷安客户端内置常量，
 * 若酷安强制最低客户端版本高于 12.4.2，需同步升级 [ClientVersion]/[ClientCode]。
 */
internal object CoolapkToken {
    const val ClientVersion = "12.4.2"
    const val ClientCode = 2208241
    private const val SaltKey = "dcf01e569c1e3db93a3d0fcf191a622c"
    private const val PackageName = "com.coolapk.market"

    /** 生成一次请求用的 (deviceCode, token)。 */
    fun generate(nowSeconds: Long = Clock.System.now().epochSeconds): Pair<String, String> {
        val deviceCode = randomDeviceCode()
        return deviceCode to generateToken(deviceCode, nowSeconds)
    }

    /** 确定性版本（便于测试）：固定设备码与时间戳。 */
    fun generateToken(deviceCode: String, timestampSeconds: Long): String {
        val timeStamp = timestampSeconds.toString()
        val base64Ts = base64NoPadding(timeStamp.encodeToByteArray())
        val md5Ts = md5Hex(timeStamp.encodeToByteArray())
        val md5Dev = md5Hex(deviceCode.encodeToByteArray())
        val tokenStr =
            "token://$PackageName/$SaltKey?$md5Ts\$$md5Dev&$PackageName"
        val base64Token = base64NoPadding(tokenStr.encodeToByteArray())
        val md5Base64Token = md5Hex(base64Token.encodeToByteArray())
        val md5Token = md5Hex(tokenStr.encodeToByteArray())
        // C# BCrypt.Net 风格盐：取前 24 字符 + "u"，解出 16 字节盐再按 bcrypt
        // base64 重编码，与 Python/BCrypt.Net 两边用完全相同的盐字节。
        val saltChars = "$base64Ts/$md5Token".take(24) + "u"
        val saltBytes = CoolapkBcrypt.decodeBase64(saltChars, 16)
        val salt = "\$2a\$10\$" + CoolapkBcrypt.encodeBase64ForSalt(saltBytes)
        val hash = CoolapkBcrypt.hashpw(md5Base64Token, salt).replace("\$2a\$", "\$2y\$")
        return "v2" + base64NoPadding(hash.encodeToByteArray())
    }

    private fun randomDeviceCode(random: Random = Random.Default): String {
        fun randHex(n: Int): String = buildString {
            repeat(n) { append(random.nextInt(256).toString(16).padStart(2, '0')) }
        }.uppercase()
        fun randMac(): String = List(6) {
            random.nextInt(256).toString(16).padStart(2, '0')
        }.joinToString(":").uppercase()
        val raw = "${randHex(16)}; ; ; ${randMac()}; Google; Google; Pixel 5a; SQ1D.220105.007"
        return base64NoPadding(raw.encodeToByteArray())
    }

    @OptIn(ExperimentalEncodingApi::class)
    private fun base64NoPadding(bytes: ByteArray): String =
        Base64.Default.withPadding(Base64.PaddingOption.ABSENT).encode(bytes)

    private fun md5Hex(bytes: ByteArray): String =
        md5(bytes).joinToString("") { it.toInt().and(0xff).toString(16).padStart(2, '0') }
}
