package top.app.market.data.install.backend

import top.app.market.data.install.InstallPipelineException
import top.app.market.data.install.backend.root.RootBinderBridge
import top.app.market.domain.model.install.InstallFailureCode
import top.app.market.domain.model.installer.InstallerMode
import kotlinx.coroutines.CancellationException

internal class RootInstallerBackend(
    private val factory: PrivilegedPackageInstallerFactory,
    private val rootBridge: RootBinderBridge,
) : InstallerBackend {
    override val mode: InstallerMode = InstallerMode.ROOT

    override suspend fun open(callerPackageName: String): PackageInstallerAccess {
        val bridge = rootBridge.open()
        return try {
            factory.create(
                wrapBinder = bridge::wrap,
                callerPackageName = callerPackageName,
                closeAction = bridge::close,
            )
        } catch (error: InstallPipelineException) {
            bridge.close()
            throw error
        } catch (error: CancellationException) {
            bridge.close()
            throw error
        } catch (error: Throwable) {
            // 与 Shizuku 后端对称：工厂反射链失败说明本次 root 通道不可用，
            // 以 ROOT_UNAVAILABLE 报出，不要以 UNKNOWN 冒泡。
            bridge.close()
            throw InstallPipelineException(
                InstallFailureCode.ROOT_UNAVAILABLE,
                "Root installer is unavailable: ${error.message}",
                error,
            )
        }
    }
}
