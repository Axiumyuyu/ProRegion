package xyz.axiumyu.proRegion.region

import org.bukkit.Bukkit
import xyz.axiumyu.proRegion.registry.data.Region
import xyz.axiumyu.proRegion.ProRegion.Companion.plugin
import xyz.axiumyu.proRegion.registry.constant.RegionState
import java.util.UUID
import java.util.concurrent.PriorityBlockingQueue

object ExpirationScheduler {

    // 数据载体：只存 ID 和 过期时间戳，内存开销极小
    data class ExpirationRecord(val claimId: UUID, val expireTimestamp: Long) : Comparable<ExpirationRecord> {
        // 按照时间戳从小到大排序，最先过期的永远在队列头部
        override fun compareTo(other: ExpirationRecord) = this.expireTimestamp.compareTo(other.expireTimestamp)
    }

    // 线程安全的优先队列
    private var queue = PriorityBlockingQueue<ExpirationRecord>()
    private var currentTask: Int? = null // 当前正在运行的 Paper 延时任务 ID

    /**
     * 服务器启动时调用
     */
    fun locaQueue(regionList: List<Region>){
        queue = PriorityBlockingQueue(regionList.map { ExpirationRecord(it.id, it.expireAt) })
    }

    /**
     * 玩家手动续租或创建领地/删除领地时调用
     */
    fun scheduleOrUpdate(claimId: UUID, newExpireTimestamp: Long) {
        // 移除旧记录并插入新记录
        queue.removeIf { it.claimId == claimId }
        if (newExpireTimestamp > 0){
            queue.add(ExpirationRecord(claimId, newExpireTimestamp))
        }

        // 重新评估下一次唤醒时间
        reevaluateNextWakeup()
    }

    private fun reevaluateNextWakeup() {
        val nextExpiring = queue.peek() ?: return // 如果队列为空，什么都不做

        val now = System.currentTimeMillis()
        val delayMillis = nextExpiring.expireTimestamp - now

        // 取消旧的延时任务
        currentTask?.let { Bukkit.getScheduler().cancelTask(it) }

        if (delayMillis <= 0) {
            // 已经过期了，立刻执行冻结
            executeExpiration()
        } else {
            // Paper 原生调度器：只在精确的 delayTick 之后唤醒主线程执行一次
            val delayTicks = (delayMillis / 50L).coerceAtLeast(1L)
            currentTask = Bukkit.getScheduler().runTaskLater(plugin, Runnable {
                executeExpiration()
            }, delayTicks).taskId
        }
    }

    private fun executeExpiration() {
        val now = System.currentTimeMillis()

        // 把所有已经到期的（可能同一秒有多个）全部出队并处理
        while (queue.isNotEmpty() && queue.peek().expireTimestamp <= now) {
            val expiredRecord = queue.poll()

            // 1. 获取内存中的 Claim
            val claim = RegionManager.getRegionById(expiredRecord.claimId) ?: continue

            // 2. 将领地标记为 FROZEN (冻结)
            // 在你的规则引擎中，FROZEN 状态会触发最高优先级的 DENY 拦截
            claim.state = RegionState.FROZEN

            // TODO: 这里可以发送一封离线邮件给玩家，提示其领地已冻结
        }

        // 处理完这一波后，安排下一次唤醒
        reevaluateNextWakeup()
    }
}