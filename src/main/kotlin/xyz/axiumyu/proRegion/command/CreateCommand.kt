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
import xyz.axiumyu.proRegion.Util.node
import xyz.axiumyu.proRegion.hook.EconomyHook
import xyz.axiumyu.proRegion.hook.WorldEditHook
import xyz.axiumyu.proRegion.hook.database.BankData
import xyz.axiumyu.proRegion.hook.database.DatabaseLoader
import xyz.axiumyu.proRegion.hook.database.RegionCacheManager
import xyz.axiumyu.proRegion.region.SpatialIndex
import xyz.axiumyu.proRegion.registry.constant.RegionState
import xyz.axiumyu.proRegion.registry.data.Region
import java.util.UUID

val createCommand: LiteralArgumentBuilder<CommandSourceStack>
    get() = node("create")
        .then(
            Commands.argument("name", StringArgumentType.word())
                .executes { context ->
                    val player = context.source.sender as Player
                    val regionName = StringArgumentType.getString(context, "name")

                    // 1. 获取玩家的物理选区
                    val selection = WorldEditHook.getSelection(player).getOrNull()
                        ?: return@executes Util.error(context, "请先使用圈地工具选定对角线的两点！")

                    val worldUid = player.world.uid

                    // 2. 空间防冲突检查与子领地判定
                    val overlapResult = SpatialIndex.hasOverlap(worldUid, selection, player.uniqueId)
                    if (overlapResult.isOverlap) {
                        return@executes Util.error(context, "创建失败：你的选区与现有的领地发生冲突或安全间距不足！")
                    }

                    // 智能处理子领地命名逻辑
                    var finalRegionName = regionName
                    if (overlapResult.isSubzone && overlapResult.parentName != null) {
                        finalRegionName = "${overlapResult.parentName}.$regionName"
                        player.sendMessage(mm.deserialize("<yellow>检测到你的选区完全包含在你的领地 <white>${overlapResult.parentName}</white> 内，将自动作为子领地创建。</yellow>"))
                    }

                    // 3. 经济系统交互
                    val volume = selection.volume.toLong()
                    val cost = volume * Config.costPerBlock
                    if (!EconomyHook.withdraw(player.uniqueId, cost)) {
                        return@executes Util.error(
                            context,
                            "创建失败：余额不足！该领地需要 <yellow>$cost</yellow> 金币。"
                        )
                    }

                    // 4. 智能传送点结算 (坐标 Clamp)
                    val tpLocation = player.location.clone()
                    if (!selection.contains(tpLocation.x, tpLocation.y, tpLocation.z)) {
                        tpLocation.x = tpLocation.x.coerceIn(selection.minX, selection.maxX)
                        tpLocation.y = tpLocation.y.coerceIn(selection.minY, selection.maxY)
                        tpLocation.z = tpLocation.z.coerceIn(selection.minZ, selection.maxZ)
                    }

                    // 5. 构建领地实体
                    val newRegion = Region(
                        id = UUID.randomUUID(),
                        name = finalRegionName,
                        ownerUuid = player.uniqueId,
                        worldUid = worldUid,
                        boundingBox = selection,
                        tpLocation = tpLocation,
                        state = RegionState.NORMAL,
                        expireAt = 0L,
                        bankData = BankData()
                    )

                    // 6. O(1) 更新内存树与空间引擎
                    RegionCacheManager.regions[newRegion.id] = newRegion
                    SpatialIndex.registerRegion(newRegion)

                    // 7. 异步持久化
                    Bukkit.getAsyncScheduler().runNow(plugin) { _ ->
                        DatabaseLoader.insertRegion(newRegion)
                    }

                    // 8. 反馈
                    player.sendMessage(mm.deserialize("<green>领地 <white>$finalRegionName</white> 创建成功！</green>"))
                    player.sendMessage(mm.deserialize("<gray>体积: <yellow>$volume</yellow> 格 | 扣除费用: <yellow>$cost</yellow></gray>"))
                    Command.SINGLE_SUCCESS
                }
        )
