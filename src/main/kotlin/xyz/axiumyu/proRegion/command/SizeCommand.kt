package xyz.axiumyu.proRegion.command

import com.mojang.brigadier.arguments.IntegerArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import io.papermc.paper.command.brigadier.CommandSourceStack
import io.papermc.paper.command.brigadier.Commands
import net.kyori.adventure.text.minimessage.MiniMessage
import org.bukkit.entity.Player
import xyz.axiumyu.proRegion.Config.costPerBlock
import xyz.axiumyu.proRegion.ProRegion.Companion.mm
import xyz.axiumyu.proRegion.ProRegion.Companion.plugin
import xyz.axiumyu.proRegion.Util.error
import xyz.axiumyu.proRegion.Util.node
import xyz.axiumyu.proRegion.hook.EconomyHook
import xyz.axiumyu.proRegion.hook.database.DatabaseLoader
import xyz.axiumyu.proRegion.hook.database.RegionCacheManager
import xyz.axiumyu.proRegion.region.SpatialIndex
import xyz.axiumyu.proRegion.registry.constant.RegionState

// 硬编码的尺寸限制配置 (未来可移入 Config)
private const val MIN_SIZE = 5.0
private const val MAX_SIZE = 100.0

/**
 * 领地尺寸管理分支: /pr size <get|contract|expand> [amount]
 */
val sizeCommand: LiteralArgumentBuilder<CommandSourceStack>
    get() {
        val sizeNode = node("size")

        // --- 子命令: get (查看当前尺寸) ---
        val getNode = node("get").executes { context ->
            val player = context.source.sender as Player
            val region = SpatialIndex.getRegionAt(player.location)
                ?: return@executes error(context, "你必须站在领地内才能查看其尺寸！")

            val box = region.boundingBox
            player.sendMessage(mm.deserialize("<green>领地 <white>${region.name}</white> 尺寸信息:</green>"))
            player.sendMessage(mm.deserialize("<gray>X轴跨度: <yellow>${box.widthX.toInt()}</yellow> 格</gray>"))
            player.sendMessage(mm.deserialize("<gray>Y轴跨度: <yellow>${box.height.toInt()}</yellow> 格</gray>"))
            player.sendMessage(mm.deserialize("<gray>Z轴跨度: <yellow>${box.widthZ.toInt()}</yellow> 格</gray>"))
            player.sendMessage(mm.deserialize("<gray>总体积: <yellow>${region.boundingBox.volume}</yellow> 立方格</gray>"))
            1
        }

        // --- 拓展与收缩的核心执行逻辑 ---
        val resizeLogic =
            executes@{ context: com.mojang.brigadier.context.CommandContext<CommandSourceStack>, isExpand: Boolean ->
                val player = context.source.sender as Player
                val amount = IntegerArgumentType.getInteger(context, "amount")

                val region = SpatialIndex.getRegionAt(player.location)
                    ?: return@executes error(context, "你必须站在领地内才能调整尺寸！")

                if (region.ownerUuid != player.uniqueId && !player.hasPermission("pr.admin")) {
                    return@executes error(context, "你不是该领地的所有者！")
                }

                if (region.state != RegionState.NORMAL){
                    return@executes error(context, "你的领地当前处于${region.state}状态,不能调整尺寸!")
                }

                // 获取玩家当前视线朝向 (BlockFace)
                val face = player.facing
                val oldVolume = region.boundingBox.volume
                val modifier = if (isExpand) amount.toDouble() else -amount.toDouble()

                // 尝试构建新的包围盒
                val newBox = region.boundingBox.clone().expand(face, modifier)

                // 1. 物理极限校验
                if (newBox.widthX < MIN_SIZE || newBox.height < MIN_SIZE || newBox.widthZ < MIN_SIZE) {
                    return@executes error(context, "操作失败：领地在任何方向上的跨度不能低于 ${MIN_SIZE.toInt()} 格！")
                }
                if (newBox.widthX > MAX_SIZE || newBox.height > MAX_SIZE || newBox.widthZ > MAX_SIZE) {
                    return@executes error(context, "操作失败：领地在任何方向上的跨度不能超过 ${MAX_SIZE.toInt()} 格！")
                }

                // 2. 空间拓扑校验 (先从网格中摘除自身，防止自我碰撞)
                SpatialIndex.unregisterRegion(region)
                val overlapResult = SpatialIndex.hasOverlap(region.worldUid, newBox, player.uniqueId)

                if (overlapResult.isOverlap) {
                    // 发生碰撞，数据回滚
                    SpatialIndex.registerRegion(region)
                    return@executes error(context, "操作失败：目标区域存在其他领地，或距离其他领地过近！")
                }

                // 子领地越界校验：如果它是子领地，拓展后 hasOverlap 如果发现它不再被完全包含，会返回 isSubzone = false
                if (region.name.contains(".") && !overlapResult.isSubzone) {
                    SpatialIndex.registerRegion(region)
                    return@executes error(context, "操作失败：子领地不能拓展到父领地的边界之外！")
                }

                // 3. 经济系统交互 (仅拓展时扣费)
                val newVolume = newBox.volume.toLong()
                if (isExpand) {
                    val cost = (newVolume - oldVolume) * costPerBlock
                    if (!EconomyHook.withdraw(player.uniqueId, cost)) {
                        SpatialIndex.registerRegion(region)
                        return@executes error(context, "余额不足！拓展该方向需要花费 <yellow>$cost</yellow> 金币。")
                    }
                }

                // 4. 应用修改并重新挂载到空间网格
                // 我们需要重新实例化或利用内部方法修改 boundingBox (如果你将 boundingBox 设为了 var)
                // 假设 region.boundingBox 可以重新赋值，或者提供一个 updateBounds 方法
                val updatedRegion = region.apply {
                    boundingBox.copy(newBox)
                }
                RegionCacheManager.regions[updatedRegion.id] = updatedRegion
                SpatialIndex.registerRegion(updatedRegion)

                // 5. 异步落盘
                org.bukkit.Bukkit.getAsyncScheduler().runNow(plugin) { _ ->
                    // 注意：因为只改了坐标，这里调用 update 语句即可
                    DatabaseLoader.updateRegionBounds(updatedRegion)
                }

                val actionName = if (isExpand) "拓展" else "收缩"
                player.sendMessage(mm.deserialize("<green>领地已成功向 <white>${face.name}</white> 方向$actionName <yellow>$amount</yellow> 格！</green>"))
                1
            }

        // --- 子命令: expand (向视线方向拓展) ---
        val expandNode = node("expand").then(
            Commands.argument("amount", IntegerArgumentType.integer(1))
                .executes { resizeLogic(it, true) }
        )

        // --- 子命令: contract (向视线方向收缩) ---
        val contractNode = node("contract").then(
            Commands.argument("amount", IntegerArgumentType.integer(1))
                .executes { resizeLogic(it, false) }
        )

        sizeNode.then(getNode)
        sizeNode.then(expandNode)
        sizeNode.then(contractNode)

        return sizeNode
    }