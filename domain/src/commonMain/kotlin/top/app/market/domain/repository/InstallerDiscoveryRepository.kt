package top.app.market.domain.repository

import top.app.market.domain.model.installer.InstallerCandidate

interface InstallerDiscoveryRepository {
    suspend fun listCandidates(): List<InstallerCandidate>

    /**
     * Shizuku 服务是否连通（Shizuku 应用已安装并在运行）。
     * 只判断服务连通性；授权在安装时由 Shizuku 后端按需申请。
     * 桌面端恒为 false。
     */
    suspend fun isShizukuAvailable(): Boolean
}
