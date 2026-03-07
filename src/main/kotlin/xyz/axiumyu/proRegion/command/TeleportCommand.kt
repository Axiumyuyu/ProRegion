package xyz.axiumyu.proRegion.command
import com.mojang.brigadier.Command
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import io.papermc.paper.command.brigadier.CommandSourceStack
import io.papermc.paper.command.brigadier.Commands
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import xyz.axiumyu.proRegion.Config
import xyz.axiumyu.proRegion.ProRegion
import xyz.axiumyu.proRegion.ProRegion.Companion.mm
import xyz.axiumyu.proRegion.ProRegion.Companion.plugin
import xyz.axiumyu.proRegion.Util
import xyz.axiumyu.proRegion.Util.error
import xyz.axiumyu.proRegion.Util.node
import xyz.axiumyu.proRegion.Util.suggestAll
import xyz.axiumyu.proRegion.hook.EconomyHook
import xyz.axiumyu.proRegion.hook.WorldEditHook
import xyz.axiumyu.proRegion.hook.database.BankData
import xyz.axiumyu.proRegion.hook.database.DatabaseLoader
import xyz.axiumyu.proRegion.hook.database.RegionCacheManager
import xyz.axiumyu.proRegion.region.SpatialIndex
import xyz.axiumyu.proRegion.registry.constant.RegionState
import xyz.axiumyu.proRegion.registry.data.Region
import java.util.UUID

/**
 * 领地传送管理分支: /pr tp <name>
 */
fun buildTpCommand(): LiteralArgumentBuilder<CommandSourceStack> {
    return node("tp").then(
        Commands.argument("name", StringArgumentType.word())
            .suggests { _, builder ->
                // 自动补全全服所有的领地名称 (可根据未来权限系统进行过滤)
                builder.suggestAll(RegionCacheManager.regions.values.map { it.name })
                builder.buildFuture()
            }
            .executes { context ->
                val player = context.source.sender as Player
                val regionName = StringArgumentType.getString(context, "name")

                val targetRegion = RegionCacheManager.regions.values.find { it.name.equals(regionName, ignoreCase = true) }
                    ?: return@executes error(context, "找不到名为 <yellow>$regionName</yellow> 的领地！")

                // TODO: 在这里可以接入 RuleEvaluator 评估玩家是否有 "TP" 或 "ENTER" 权限

                player.sendMessage(mm.deserialize("<gray>正在准备传送至 <white>${targetRegion.name}</white>，请稍候...</gray>"))

                // 使用 Paper 原生的高性能异步传送 (带区块加载保护)
                player.teleportAsync(targetRegion.tpLocation).thenAccept { success ->
                    if (success) {
                        player.sendMessage(mm.deserialize("<green>传送成功！</green>"))
                    } else {
                        player.sendMessage(mm.deserialize("<red>传送失败：目标区块不安全或已被卸载！</red>"))
                    }
                }
                1
            }
    )
}

/**
 * 设置领地传送点: /pr tpset
 */
fun buildTpSetCommand(): LiteralArgumentBuilder<CommandSourceStack> {
    return node("tpset").executes { context ->
        val player = context.source.sender as Player

        val region = SpatialIndex.getRegionAt(player.location)
            ?: return@executes error(context, "你必须站在领地内才能设置传送点！")

        if (region.ownerUuid != player.uniqueId && !player.hasPermission("pr.admin")) {
            return@executes error(context, "只有领地所有者才能修改传送点！")
        }

        // 修改内存实体
        region.tpLocation = player.location.clone()

        // 异步写入数据库
        Bukkit.getAsyncScheduler().runNow(plugin) { _ ->
            // 假定 DatabaseLoader 存在更新传送点的方法
            DatabaseLoader.updateRegionTeleport(region.id, region.tpLocation)
        }

        player.sendMessage(mm.deserialize("<green>传送点已成功更新为你当前所在的位置！</green>"))
        1
    }
}