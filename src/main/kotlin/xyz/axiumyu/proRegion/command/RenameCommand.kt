package xyz.axiumyu.proRegion.command

import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import io.papermc.paper.command.brigadier.CommandSourceStack
import io.papermc.paper.command.brigadier.Commands
import org.bukkit.entity.Player
import xyz.axiumyu.proRegion.ProRegion.Companion.mm
import xyz.axiumyu.proRegion.ProRegion.Companion.plugin
import xyz.axiumyu.proRegion.Util.error
import xyz.axiumyu.proRegion.Util.node
import xyz.axiumyu.proRegion.hook.database.DatabaseLoader
import xyz.axiumyu.proRegion.hook.database.RegionCacheManager
import xyz.axiumyu.proRegion.region.SpatialIndex
import xyz.axiumyu.proRegion.registry.constant.RegionState

/**
 * 领地重命名管理分支: /pr rename <name>
 */
val renameCommand: LiteralArgumentBuilder<CommandSourceStack>
    get() {
        val renameNode = node("rename")

        val executeNode = Commands.argument("newName", StringArgumentType.word())
            .executes { context ->
                val player = context.source.sender as Player
                val targetRegion = SpatialIndex.getRegionAt(player.location)
                    ?: return@executes error(context, "你必须站在需要重命名的领地内！")

                if (targetRegion.ownerUuid != player.uniqueId && !player.hasPermission("pr.admin")) {
                    return@executes error(context, "只有领地所有者才能重命名领地！")
                }

                if (targetRegion.state != RegionState.NORMAL){
                    return@executes error(context, "你的领地当前处于${targetRegion.state}状态,不能调整尺寸!")
                }

                val inputName = StringArgumentType.getString(context, "newName")

                // 防呆校验：名字不能包含点号（点号是系统保留的层级分隔符）
                if (inputName.contains(".")) {
                    return@executes error(context, "领地名称不能包含 '.' 符号！")
                }

                val oldName = targetRegion.name

                // 解析真实的最终名称：
                // 如果旧名字是 A.B，玩家输入 C，那么最终名字应该是 A.C
                // 如果旧名字是 A，玩家输入 C，最终名字就是 C
                val lastDotIndex = oldName.lastIndexOf('.')
                val finalNewName = if (lastDotIndex != -1) {
                    oldName.substring(0, lastDotIndex + 1) + inputName
                } else {
                    inputName
                }

                // 全局查重校验：不能和现存的任何领地重名
                val isNameTaken =
                    RegionCacheManager.regions.values.any { it.name.equals(finalNewName, ignoreCase = true) }
                if (isNameTaken) {
                    return@executes error(context, "名称冲突：已存在名为 <yellow>$finalNewName</yellow> 的领地！")
                }

                // 核心级联更名算法：找出所有需要被连带更名的领地
                // 包含它自己，以及所有以 "旧名字." 开头的子子孙孙
                val regionsToUpdate = RegionCacheManager.regions.values.filter {
                    it.id == targetRegion.id || it.name.startsWith("$oldName.")
                }

                // 更新内存树
                for (region in regionsToUpdate) {
                    // 巧妙的前缀替换：
                    // 比如 oldName = A, finalNewName = C
                    // 自身 A -> C
                    // 子领地 A.B -> C.B
                    // 孙子领地 A.B.D -> C.B.D
                    val updatedName = finalNewName + region.name.substring(oldName.length)

                    // 假设 Region.name 是 var，或者替换实体
                    region.name = updatedName
                }

                // 异步批量落盘
                org.bukkit.Bukkit.getAsyncScheduler().runNow(plugin) { _ ->
                    for (region in regionsToUpdate) {
                        DatabaseLoader.updateRegionName(region.id, region.name)
                    }
                }

                player.sendMessage(mm.deserialize("<green>重命名成功！</green>"))
                player.sendMessage(mm.deserialize("<gray>原名称: <white>$oldName</white> -> 新名称: <yellow>$finalNewName</yellow></gray>"))
                if (regionsToUpdate.size > 1) {
                    player.sendMessage(mm.deserialize("<gray>(已自动级联更新了 <yellow>${regionsToUpdate.size - 1}</yellow> 个子领地的名称)</gray>"))
                }

                1
            }

        renameNode.then(executeNode)
        return renameNode
    }