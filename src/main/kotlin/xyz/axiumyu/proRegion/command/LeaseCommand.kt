package xyz.axiumyu.proRegion.command

import com.mojang.brigadier.arguments.IntegerArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import io.papermc.paper.command.brigadier.CommandSourceStack
import io.papermc.paper.command.brigadier.Commands
import org.bukkit.entity.Player
import xyz.axiumyu.proRegion.ProRegion.Companion.mm
import xyz.axiumyu.proRegion.ProRegion.Companion.plugin
import xyz.axiumyu.proRegion.Util.error
import xyz.axiumyu.proRegion.Util.node
import xyz.axiumyu.proRegion.hook.EconomyHook
import xyz.axiumyu.proRegion.hook.database.DatabaseLoader
import xyz.axiumyu.proRegion.hook.database.RegionCacheManager
import xyz.axiumyu.proRegion.region.SpatialIndex
import xyz.axiumyu.proRegion.registry.constant.RegionState
import java.text.SimpleDateFormat
import java.util.Date
import kotlin.math.ceil
import kotlin.math.max

private val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm")

// 硬编码配置 (未来可抽离至 Config)
private const val ONE_DAY_MS = 86_400_000L
private const val PRICE_PER_BLOCK_PER_DAY = 0.05 // 每天每格方块的租金
private const val MAX_OVERDUE_DAYS = 7 // 允许的最大逾期天数 (超过将被清理系统删除)
const val EXPIRE_PUNISH_RATE = 2

/**
 * 领地租期管理分支: /pr lease <expire|renew|list> [days]
 */
val leaseCommand: LiteralArgumentBuilder<CommandSourceStack>
    get() {
        val leaseNode = node("lease")

        // --- 子命令: expire (查看租期状态) ---
        val expireNode = node("expire").executes { context ->
            val player = context.source.sender as Player
            val region = SpatialIndex.getRegionAt(player.location)
                ?: return@executes error(context, "你必须站在领地内才能查看租期！")

            if (region.expireAt == 0L) {
                player.sendMessage(mm.deserialize("<green>领地 <white>${region.name}</white> 为永久领地，无需续租。</green>"))
                return@executes 1
            }

            val now = System.currentTimeMillis()
            player.sendMessage(mm.deserialize("<green>=== 领地 <white>${region.name}</white> 租期状态 ===</green>"))

            if (region.expireAt > now) {
                val remainStr = formatDuration(region.expireAt - now)
                player.sendMessage(mm.deserialize("<gray>当前状态: <green>正常 (NORMAL)</green></gray>"))
                player.sendMessage(mm.deserialize("<gray>到期时间: <yellow>${dateFormat.format(Date(region.expireAt))}</yellow></gray>"))
                player.sendMessage(mm.deserialize("<gray>剩余时间: <aqua>$remainStr</aqua></gray>"))
            } else {
                val overdueMs = now - region.expireAt
                val overdueDays = ceil(overdueMs.toDouble() / ONE_DAY_MS).toInt()
                val debtCost = overdueDays * region.boundingBox.volume * PRICE_PER_BLOCK_PER_DAY

                player.sendMessage(mm.deserialize("<gray>当前状态: <red>已冻结 (FROZEN)</red></gray>"))
                player.sendMessage(mm.deserialize("<gray>逾期时间: <red>${formatDuration(overdueMs)}</red></gray>"))
                player.sendMessage(mm.deserialize("<gray>累计欠款: <red>${debtCost}</red> 金币</gray>"))

                val daysLeftToPurge = MAX_OVERDUE_DAYS - overdueDays
                if (daysLeftToPurge > 0) {
                    player.sendMessage(mm.deserialize("<red>警告: 领地将在 <yellow>$daysLeftToPurge</yellow> 天后被系统强制回收！</red>"))
                } else {
                    player.sendMessage(mm.deserialize("<dark_red><b>极度危险: 领地已进入强制回收队列，随时可能被删除！</b></dark_red>"))
                }
            }
            1
        }

        // --- 子命令: renew [days] (续租) ---
        val renewNode = node("renew").then(
            Commands.argument("days", IntegerArgumentType.integer(1))
                .executes { context ->
                    val player = context.source.sender as Player
                    val days = IntegerArgumentType.getInteger(context, "days")

                    val region = SpatialIndex.getRegionAt(player.location)
                        ?: return@executes error(context, "你必须站在领地内才能续租！")

                    if (region.expireAt == 0L) {
                        return@executes error(context, "该领地为永久领地，无需续租。")
                    }

                    val now = System.currentTimeMillis()
                    var debtCost = 0.0
                    var newExpire = region.expireAt

                    // 处理逾期/冻结逻辑
                    if (region.expireAt < now) {
                        val overdueMs = now - region.expireAt
                        val overdueDays = ceil(overdueMs.toDouble() / ONE_DAY_MS).toInt()

                        // 计算欠款
                        debtCost = overdueDays * region.boundingBox.volume * PRICE_PER_BLOCK_PER_DAY * EXPIRE_PUNISH_RATE
                        // 如果已经逾期，从“现在”开始重新计算租期
                        newExpire = now + (days * ONE_DAY_MS)
                    } else {
                        // 正常续租，在原有到期时间上累加
                        newExpire = region.expireAt + (days * ONE_DAY_MS)
                    }

                    // 正常续期费用
                    val renewCost = days * region.boundingBox.volume * PRICE_PER_BLOCK_PER_DAY
                    val totalCost = debtCost + renewCost

                    // 扣费
                    if (!EconomyHook.withdraw(player.uniqueId, totalCost)) {
                        if (debtCost > 0) {
                            return@executes error(
                                context,
                                "余额不足！续租失败。需要支付欠款 <red>$debtCost</red> + 续期费 <yellow>$renewCost</yellow>，共计 <gold>$totalCost</gold> 金币。"
                            )
                        } else {
                            return@executes error(
                                context,
                                "余额不足！续租 <yellow>$days</yellow> 天需要 <gold>$totalCost</gold> 金币。"
                            )
                        }
                    }

                    // 更新内存状态
                    region.expireAt = newExpire
                    if (region.state == RegionState.FROZEN) {
                        region.state = RegionState.NORMAL
                    }

                    // 异步落盘
                    org.bukkit.Bukkit.getAsyncScheduler().runNow(plugin) { _ ->
                        // 假设 DatabaseLoader 有对应方法更新租期和状态
                        DatabaseLoader.updateRegionLeaseAndState(region.id, region.expireAt, region.state)
                    }

                    player.sendMessage(mm.deserialize("<green>续租成功！</green>"))
                    if (debtCost > 0) {
                        player.sendMessage(mm.deserialize("<gray>已自动结清历史欠款: <red>$debtCost</red> 金币</gray>"))
                        player.sendMessage(mm.deserialize("<gray>领地状态已从 <red>FROZEN</red> 恢复为 <green>NORMAL</green>！</gray>"))
                    }
                    player.sendMessage(mm.deserialize("<gray>扣除续期费: <yellow>$renewCost</yellow> 金币</gray>"))
                    player.sendMessage(mm.deserialize("<gray>新的到期时间: <yellow>${dateFormat.format(Date(newExpire))}</yellow></gray>"))

                    1
                }
        )

        // --- 子命令: list (列出名下所有领地) ---
        val listNode = node("list").executes { context ->
            val player = context.source.sender as Player
            val now = System.currentTimeMillis()

            // 查找属于该玩家的所有领地
            val ownedRegions = RegionCacheManager.regions.values
                .filter { it.ownerUuid == player.uniqueId }
                .sortedBy { it.name } // 按名称排序，使得 A 和 A.B 能排在一起

            if (ownedRegions.isEmpty()) {
                player.sendMessage(mm.deserialize("<gray>你当前没有拥有任何领地。</gray>"))
                return@executes 1
            }

            player.sendMessage(mm.deserialize("<green>=== 你名下的所有领地 ===</green>"))
            for (region in ownedRegions) {
                val isSubzone = region.name.contains(".")
                val prefix = if (isSubzone) "  <gray>├─</gray> " else "■ "

                val statusStr = when {
                    region.expireAt == 0L -> "<aqua>永久</aqua>"
                    region.expireAt > now -> {
                        val days = (region.expireAt - now) / ONE_DAY_MS
                        if (days < 3) "<yellow>剩 $days 天</yellow>" else "<green>剩 $days 天</green>"
                    }

                    else -> {
                        val overdueDays = ceil((now - region.expireAt).toDouble() / ONE_DAY_MS).toInt()
                        "<red>冻结 (逾期 $overdueDays 天)</red>"
                    }
                }

                // 可点击组件：点击名称直接传送到该领地
                player.sendMessage(mm.deserialize("$prefix<click:run_command:'/pr tp ${region.name}'><hover:show_text:'点击传送到该领地'><white><b>${region.name}</b></white></hover></click> - $statusStr"))
            }

            1
        }

        leaseNode.then(expireNode)
        leaseNode.then(renewNode)
        leaseNode.then(listNode)

        return leaseNode
    }

/**
 * 辅助方法：将毫秒转换为易读的时间格式
 */
private fun formatDuration(ms: Long): String {
    val totalHours = ms / 3_600_000
    val days = totalHours / 24
    val hours = totalHours % 24

    return if (days > 0) {
        "${days}天 ${hours}小时"
    } else {
        "${max(1, hours)}小时"
    }
}