package top.app.market.data.install.backend

import android.content.pm.PackageManager
import top.app.market.data.install.InstallPipelineException
import top.app.market.domain.model.install.InstallFailureCode
import top.app.market.domain.model.installer.InstallerMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuBinderWrapper
import kotlin.random.Random
import kotlin.time.Duration.Companion.milliseconds

internal class ShizukuInstallerBackend(
    private val factory: PrivilegedPackageInstallerFactory,
) : InstallerBackend {
    override val mode: InstallerMode = InstallerMode.SHIZUKU

    override suspend fun open(callerPackageName: String): PackageInstallerAccess {
        try {
            requirePermission()
            return factory.create(
                wrapBinder = { binder -> ShizukuBinderWrapper(binder) },
                callerPackageName = callerPackageName,
            )
        } catch (error: InstallPipelineException) {
            throw error
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            // 工厂反射链（取 package 服务、IPackageInstaller、构造 PackageInstaller、
            // 替换会话 binder）任一环失败都说明本次 Shizuku 通道不可用，不要让它以
            // UNKNOWN 错误码冒泡到安装失败提示里。
            throw InstallPipelineException(
                InstallFailureCode.SHIZUKU_UNAVAILABLE,
                "Shizuku installer is unavailable: ${error.message}",
                error,
            )
        }
    }

    private suspend fun requirePermission() {
        if (!Shizuku.pingBinder()) {
            throw InstallPipelineException(
                InstallFailureCode.SHIZUKU_UNAVAILABLE,
                "Shizuku service is not running",
            )
        }
        if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) return

        // Shizuku 透传 requestCode 回调；负数/零在部分实现里会被当作无效码，
        // 只用正数区间，避免回调永远等不到。
        val requestCode = Random.nextInt(1, Int.MAX_VALUE)
        val result = CompletableDeferred<Int>()
        val listener = Shizuku.OnRequestPermissionResultListener { code, grantResult ->
            if (code == requestCode) result.complete(grantResult)
        }
        Shizuku.addRequestPermissionResultListener(listener)
        try {
            Shizuku.requestPermission(requestCode)
            val grantResult = try {
                withTimeout(60_000L.milliseconds) { result.await() }
            } catch (error: TimeoutCancellationException) {
                // 60 秒无回调有两种可能：用户一直没点授权弹窗，或 Shizuku 服务
                // 中途挂了。重 ping 一次再定错误码，别把服务挂了也报成“拒绝授权”。
                if (!Shizuku.pingBinder()) {
                    throw InstallPipelineException(
                        InstallFailureCode.SHIZUKU_UNAVAILABLE,
                        "Shizuku service stopped while waiting for permission",
                        error,
                    )
                }
                throw InstallPipelineException(
                    InstallFailureCode.SHIZUKU_PERMISSION_DENIED,
                    "Shizuku permission request timed out",
                    error,
                )
            }
            if (grantResult != PackageManager.PERMISSION_GRANTED) {
                throw InstallPipelineException(
                    InstallFailureCode.SHIZUKU_PERMISSION_DENIED,
                    "Shizuku permission was denied",
                )
            }
        } finally {
            Shizuku.removeRequestPermissionResultListener(listener)
        }
    }
}
