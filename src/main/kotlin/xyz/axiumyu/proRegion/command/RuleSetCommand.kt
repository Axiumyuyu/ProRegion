package xyz.axiumyu.proRegion.command

import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.mojang.brigadier.context.CommandContext
import com.mojang.brigadier.suggestion.SuggestionsBuilder
import io.papermc.paper.command.brigadier.CommandSourceStack
import io.papermc.paper.command.brigadier.Commands
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.entity.Player
import xyz.axiumyu.proRegion.ProRegion
import xyz.axiumyu.proRegion.Util
import xyz.axiumyu.proRegion.Util.suggestAll
import xyz.axiumyu.proRegion.hook.database.DatabaseLoader
import xyz.axiumyu.proRegion.hook.database.RegionCacheManager
import xyz.axiumyu.proRegion.listener.gui.RuleSetGui
import xyz.axiumyu.proRegion.region.SpatialIndex
import xyz.axiumyu.proRegion.registry.data.RuleSet
import java.util.UUID

// ==========================================
// 规则集管理分支 /pr ruleset <create|remove|modify|list> [name]
// ==========================================
val ruleSetCommand: LiteralArgumentBuilder<CommandSourceStack>
    get() {

        val rulesetNode = Util.node("ruleset")

        // 公用的补全逻辑：提示当前领地的规则集名称
        val suggestLocalRulesets = { context: CommandContext<CommandSourceStack>, builder: SuggestionsBuilder ->
            val player = context.source.sender as? Player
            if (player != null) {
                SpatialIndex.getRegionAt(player.location)?.let { region ->
                    RegionCacheManager.localRuleSets[region.id]?.values?.map { it.name }?.let { builder.suggestAll(it) }
                }
            }
            builder.buildFuture()
        }

        val createNode = Util.node("create")
            .then(
                Commands.argument("name", StringArgumentType.word())
                    .executes { context ->
                        val player = context.source.sender as Player
                        val region = SpatialIndex.getRegionAt(player.location)
                            ?: return@executes Util.error(context, "你必须站在领地内才能管理规则集！")
                        if (region.ownerUuid != player.uniqueId && !player.hasPermission("pr.admin")) {
                            return@executes Util.error(context, "操作被拒绝：你不是当前领地的所有者！")
                        }

                        val name = StringArgumentType.getString(context, "name")
                        val localSets = RegionCacheManager.localRuleSets.computeIfAbsent(region.id) { mutableMapOf() }

                        if (localSets.values.any { it.name.equals(name, ignoreCase = true) }) {
                            return@executes Util.error(context, "该领地已存在名为 <yellow>$name</yellow> 的规则集！")
                        }

                        val newRuleSet = RuleSet(
                            id = UUID.randomUUID(),
                            name = name,
                            isGlobal = false,
                            regionId = region.id,
                            displayName = ProRegion.Companion.mm.deserialize("<white>$name</white>"), // 默认 MiniMessage 格式
                            iconMaterial = Material.PAPER
                        )

                        localSets[newRuleSet.id] = newRuleSet
                        Bukkit.getAsyncScheduler().runNow(ProRegion.Companion.plugin) { _ ->
                            DatabaseLoader.insertRuleSet(newRuleSet)
                        }

                        player.sendMessage(ProRegion.Companion.mm.deserialize("<green>规则集 <white>$name</white> 创建成功！</green>"))
                        // 创建成功后直接打开配置 GUI
                        RuleSetGui.openEditor(player, newRuleSet, region)
                        1
                    })

        val removeNode = Util.node("remove")
            .then(
                Commands.argument("name", StringArgumentType.word())
                    .suggests(suggestLocalRulesets)
                    .executes { context ->
                        val player = context.source.sender as Player
                        val region = SpatialIndex.getRegionAt(player.location) ?: return@executes Util.error(
                            context,
                            "必须在领地内！"
                        )
                        if (region.ownerUuid != player.uniqueId && !player.hasPermission("pr.admin")) return@executes Util.error(
                            context,
                            "无权操作！"
                        )

                        val name = StringArgumentType.getString(context, "name")
                        val localSets = RegionCacheManager.localRuleSets[region.id] ?: return@executes Util.error(
                            context,
                            "无任何规则集。"
                        )

                        val target = localSets.values.find { it.name.equals(name, ignoreCase = true) }
                            ?: return@executes Util.error(context, "找不到规则集 <yellow>$name</yellow>！")

                        // 从内存移除
                        localSets.remove(target.id)
                        // TODO: 这里需要级联清除相关的 GrantData 和该 RuleSet 下的 Rules
                        Bukkit.getAsyncScheduler().runNow(ProRegion.Companion.plugin) { _ ->
                            DatabaseLoader.deleteRuleSet(target.id)
                        }

                        player.sendMessage(ProRegion.Companion.mm.deserialize("<green>规则集 <yellow>$name</yellow> 已被彻底删除！</green>"))
                        1
                    })

        val modifyNode = Util.node("modify")
            .then(
                Commands.argument("name", StringArgumentType.word())
                    .suggests(suggestLocalRulesets)
                    .executes { context ->
                        val player = context.source.sender as Player
                        val region = SpatialIndex.getRegionAt(player.location) ?: return@executes Util.error(
                            context,
                            "必须在领地内！"
                        )
                        if (region.ownerUuid != player.uniqueId && !player.hasPermission("pr.admin")) return@executes Util.error(
                            context,
                            "无权操作！"
                        )

                        val name = StringArgumentType.getString(context, "name")
                        val target = RegionCacheManager.localRuleSets[region.id]?.values?.find {
                            it.name.equals(
                                name,
                                ignoreCase = true
                            )
                        }
                            ?: return@executes Util.error(context, "找不到规则集 <yellow>$name</yellow>！")

                        RuleSetGui.openEditor(player, target, region)
                        1
                    })

        val listNode = Util.node("list")
            .executes { context ->
                val player = context.source.sender as Player
                val region = SpatialIndex.getRegionAt(player.location) ?: return@executes Util.error(
                    context,
                    "必须在领地内！"
                )
                RuleSetGui.openMainList(player, region, showAllOwned = false)
                1
            }

        rulesetNode.then(createNode)
        rulesetNode.then(removeNode)
        rulesetNode.then(modifyNode)
        rulesetNode.then(listNode)

        return rulesetNode
    }
