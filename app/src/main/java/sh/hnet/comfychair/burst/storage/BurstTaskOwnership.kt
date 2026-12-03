package sh.hnet.comfychair.burst.storage

import sh.hnet.comfychair.burst.model.BurstTaskSnapshot

/**
 * 一条链属于哪台服务器。
 *
 * 链是存在某一台服务器上的：控制、轮询、归档、删除都只能问那一台。换服务器之后拿本地记录
 * 去问另一台，回答只会是「没有这条链」，而界面会把它显示成任务丢了 —— 用户看到的是数据
 * 消失，实际是问错了机器。
 */
internal object BurstTaskOwnership {

    /**
     * 这条记录是不是属于 [serverId]。
     *
     * 两头任一说不清就放行：升级前的记录没有 [BurstTaskSnapshot.serverId]，未连接时也拿不到
     * 当前服务器 —— 这两种情况都不能凭空断定它属于别人，拦下来只会把正常记录变成不能操作。
     */
    fun belongsToServer(snapshot: BurstTaskSnapshot, serverId: String?): Boolean =
        snapshot.serverId.isBlank() || serverId.isNullOrBlank() || snapshot.serverId == serverId
}
