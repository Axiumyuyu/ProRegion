package xyz.axiumyu.proRegion.command

import com.mojang.brigadier.arguments.IntegerArgumentType
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.ArgumentBuilder
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.mojang.brigadier.builder.RequiredArgumentBuilder
import com.mojang.brigadier.context.CommandContext
import io.papermc.paper.command.brigadier.CommandSourceStack
import io.papermc.paper.command.brigadier.Commands
import io.papermc.paper.command.brigadier.argument.ArgumentTypes
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import xyz.axiumyu.proRegion.ProRegion
import xyz.axiumyu.proRegion.Util
import xyz.axiumyu.proRegion.Util.node
import xyz.axiumyu.proRegion.Util.suggestAll
import xyz.axiumyu.proRegion.hook.database.DatabaseLoader
import xyz.axiumyu.proRegion.hook.database.RegionCacheManager
import xyz.axiumyu.proRegion.region.SpatialIndex
import xyz.axiumyu.proRegion.registry.ActionRegistry
import xyz.axiumyu.proRegion.registry.constant.MetaAction
import xyz.axiumyu.proRegion.registry.constant.RuleState
import xyz.axiumyu.proRegion.registry.data.GrantData
import xyz.axiumyu.proRegion.registry.data.Rule
import java.util.UUID
import kotlin.collections.iterator
import kotlin.runCatching


val ruleCommand: LiteralArgumentBuilder<CommandSourceStack>
    get() {
        val ruleNode = node("rule")

        val actionArg = Commands.argument("action", StringArgumentType.word())
            .suggests { _, builder ->
                builder.suggestAll(ActionRegistry.SCHEMAS.keys.map { it.name })
                builder.buildFuture()
            }

        val stateArg = Commands.argument("state", StringArgumentType.word())
            .suggests { _, builder ->
                builder.suggestAll(listOf("ALLOW", "DENY", "INHERIT"))
                builder.buildFuture()
            }

        // 3. 利用拓展方法直接挂载 [priority] 与 <conditions> 的分叉节点
        val globalScope = node("global").withConditions("global")

        val rulesetScope = node("ruleset")
            .then(
                Commands.argument("rulesetName", StringArgumentType.word())
                    .suggests { context, builder ->
                        val sender = context.source.sender
                        if (sender is Player) {
                            SpatialIndex.getRegionAt(sender.location)?.let { targetRegion ->
                                RegionCacheManager.localRuleSets[targetRegion.id]?.values?.map { it.name }
                                    ?.let { names ->
                                        builder.suggestAll(names)
                                    }
                            }
                        }
                        builder.buildFuture()
                    }
                    .withConditions("ruleset")
            )

        val playerScope = Util.node("player")
            .then(
                Commands.argument("targetPlayer", ArgumentTypes.player())
                    .withConditions("player")
            )

        // 4. 组装命令树
        stateArg.then(globalScope)
        stateArg.then(rulesetScope)
        stateArg.then(playerScope)

        actionArg.then(stateArg)
        ruleNode.then(actionArg)

        return ruleNode
    }


/**
 * 优雅的分支挂载扩展方法：
 * 向当前节点同时挂载两条路径：
 * 路径1: -> [priority(Integer)] -> <conditions(GreedyString)>
 * 路径2: -> <conditions(GreedyString)>
 */
fun <T : ArgumentBuilder<CommandSourceStack, T>> T.withConditions(scopeType: String): T {
    val priorityArg = Commands.argument("priority", IntegerArgumentType.integer())
        .suggests { _, builder ->
            // 智能提示几种常用的优先级
            builder.suggestAll(listOf("500", "100", "999"))
            builder.buildFuture()
        }
        .then(buildConditionsArgument(scopeType))

    return this.then(priorityArg).then(buildConditionsArgument(scopeType))
}


/**
 * 构建动态的 conditions 参数节点，并绑定极其复杂的智能补全和执行校验
 */
fun buildConditionsArgument(scopeType: String): RequiredArgumentBuilder<CommandSourceStack, String> {
    return Commands.argument("conditions", StringArgumentType.greedyString())
        // --- [智能补全阶段] ---
        .suggests { context, builder ->
            val actionStr = context.getArgument("action", String::class.java).uppercase()
            val metaAction = runCatching { MetaAction.valueOf(actionStr) }.getOrNull()
                ?: return@suggests builder.buildFuture()

            val schema = ActionRegistry.SCHEMAS[metaAction] ?: return@suggests builder.buildFuture()

            val rawInput = builder.remaining
            val lastSpaceIndex = rawInput.lastIndexOf(' ')
            val currentWord = if (lastSpaceIndex == -1) rawInput else rawInput.substring(lastSpaceIndex + 1)

            val offsetBuilder = builder.createOffset(builder.start + lastSpaceIndex + 1)

            val typedParts = rawInput.split(" ")
            val typedKeys = typedParts.dropLast(1)
                .mapNotNull { if (it.contains("=")) it.substringBefore("=") else null }
                .toSet()

            if (currentWord.contains("=")) {
                // 场景A: 正在输入 Value
                val key = currentWord.substringBefore("=")
                val partialValue = currentWord.substringAfter("=")

                val resolver = schema.required[key] ?: schema.optional[key]
                resolver?.suggest()?.filter { it.startsWith(partialValue, ignoreCase = true) }?.let {
                    offsetBuilder.suggestAll(it.map { suggestion -> "$key=$suggestion" })
                }
            } else {
                // 场景B: 正在输入 Key
                val availableKeys = (schema.required.keys + schema.optional.keys) - typedKeys

                availableKeys.filter { it.startsWith(currentWord, ignoreCase = true) }.let {
                    offsetBuilder.suggestAll(it.map { key -> "$key=" })
                }
            }

            offsetBuilder.buildFuture()
        }
        // --- [执行验证阶段] ---
        .executes { context ->
            executeRuleCommand(context, scopeType)
        }
}


/**
 * 解析输入、进行严格的合法性校验，最终组装规则的逻辑
 */
fun executeRuleCommand(context: CommandContext<CommandSourceStack>, scopeType: String): Int {
    val player = context.source.sender as Player

    // 1. 获取基础参数
    val actionStr = StringArgumentType.getString(context, "action").uppercase()
    val metaAction = runCatching { MetaAction.valueOf(actionStr) }.getOrNull()
        ?: return Util.error(context, "未知的元行为: $actionStr")

    val stateStr = StringArgumentType.getString(context, "state").uppercase()
    val ruleResult = runCatching { RuleState.valueOf(stateStr) }.getOrNull()
        ?: return Util.error(context, "未知的规则状态: $stateStr")

    // 尝试从路径中抓取 priority，如果玩家没有输入，捕获异常并回退到默认值 500
    val priority = runCatching { IntegerArgumentType.getInteger(context, "priority") }.getOrDefault(500)

    // 对优先级的硬性越权校验
    if (priority !in 100..999) {
        return Util.error(context, "权限不足：非管理员只能设置 100~999 之间的优先级！")
    }

    // 2. 空间验证与权限验证
    val targetRegion = SpatialIndex.getRegionAt(player.location)
        ?: return Util.error(context, "你必须站在领地内才能管理规则！")

    if (targetRegion.ownerUuid != player.uniqueId) {
        return Util.error(context, "操作被拒绝：你不是当前领地的所有者！")
    }

    // 3. 提取并解析 conditions
    val rawConditions = StringArgumentType.getString(context, "conditions")
    val conditionsMap = mutableMapOf<String, String>()

    rawConditions.split(" ").filter { it.isNotBlank() }.forEach { part ->
        if (!part.contains("=")) return Util.error(context, "语法错误: 条件 [$part] 缺少 '=' 号。")
        val (k, v) = part.split("=", limit = 2)
        if (v.isBlank()) return Util.error(context, "语法错误: 键 [$k] 的值不能为空。")
        conditionsMap[k] = v
    }

    // 4. Schema 深度校验
    val schema = ActionRegistry.SCHEMAS[metaAction]!!
    val missingRequired = schema.required.keys - conditionsMap.keys
    if (missingRequired.isNotEmpty()) {
        return Util.error(
            context,
            "参数缺失！对于行为 <yellow>$actionStr</yellow>，必须提供以下条件: <white>${missingRequired.joinToString()}</white>"
        )
    }

    for ((key, value) in conditionsMap) {
        val resolver = schema.required[key] ?: schema.optional[key]
        ?: return Util.error(
            context,
            "无效的键: <yellow>$key</yellow>，行为 <yellow>$actionStr</yellow> 不支持该条件。"
        )

        if (value != "*" && !resolver.validate(value)) {
            return Util.error(
                context,
                "值验证失败: <yellow>$value</yellow> 对于 <yellow>$key</yellow> 而言不是合法的输入。"
            )
        }
    }

    // ==========================================
    // 5. 内存组装与持久化管线 (含 INHERIT 删除逻辑)
    // ==========================================
    val isDeletion = ruleResult == RuleState.INHERIT

    when (scopeType) {
        "global" -> {
            // 环境/默认规则：直接挂载到领地
            val standaloneMap =
                RegionCacheManager.standaloneRules.computeIfAbsent(targetRegion.id) { mutableMapOf() }

            // 寻找元行为与上下文完全匹配的已存规则
            val existingRule = standaloneMap.values.find {
                it.ruleSetId == null && it.action == metaAction && it.conditions == conditionsMap
            }

            if (isDeletion) {
                if (existingRule == null) return Util.error(context, "找不到匹配的环境规则供移除。")

                // 1. 从内存移除
                standaloneMap.remove(existingRule.id)
                // 2. 异步从数据库删除
                Bukkit.getAsyncScheduler().runNow(ProRegion.Companion.plugin) { _ ->
                    DatabaseLoader.deleteRule(existingRule.id)
                }
                player.sendMessage(ProRegion.Companion.mm.deserialize("<green>环境规则已移除 (恢复默认): <white>$actionStr</white></green>"))

            } else {
                // 如果存在相同的旧规则，先将其覆盖删除以防冗余
                existingRule?.let {
                    standaloneMap.remove(it.id)
                    Bukkit.getAsyncScheduler()
                        .runNow(ProRegion.Companion.plugin) { _ -> DatabaseLoader.deleteRule(it.id) }
                }

                val newRule = Rule(
                    id = UUID.randomUUID(),
                    ruleSetId = null,
                    regionId = targetRegion.id,
                    action = MetaAction.valueOf(metaAction.name),
                    conditions = conditionsMap,
                    result = ruleResult,
                    priority = priority
                )

                standaloneMap[newRule.id] = newRule

                Bukkit.getAsyncScheduler().runNow(ProRegion.Companion.plugin) { _ ->
                    DatabaseLoader.insertRule(newRule)
                }

                player.sendMessage(ProRegion.Companion.mm.deserialize("<green>环境规则更新成功: <white>$actionStr</white> -> <yellow>$stateStr</yellow> [优先级: $priority]</green>"))
            }
        }

        "ruleset" -> {
            val rulesetName = StringArgumentType.getString(context, "rulesetName")
            val localRuleSets = RegionCacheManager.localRuleSets[targetRegion.id]
            val targetRuleSet = localRuleSets?.values?.find { it.name.equals(rulesetName, ignoreCase = true) }
                ?: return Util.error(context, "找不到名为 <yellow>$rulesetName</yellow> 的领地规则集！")

            val existingRule = targetRuleSet.rules.find {
                it.action == metaAction && it.conditions == conditionsMap
            }

            if (isDeletion) {
                if (existingRule == null) return Util.error(context, "规则集中找不到匹配的规则供移除。")

                targetRuleSet.rules.remove(existingRule)
                Bukkit.getAsyncScheduler().runNow(ProRegion.Companion.plugin) { _ ->
                    DatabaseLoader.deleteRule(existingRule.id)
                }
                player.sendMessage(ProRegion.Companion.mm.deserialize("<green>规则集 <yellow>$rulesetName</yellow> 中的指定规则已移除！</green>"))

            } else {
                existingRule?.let {
                    targetRuleSet.rules.remove(it)
                    Bukkit.getAsyncScheduler()
                        .runNow(ProRegion.Companion.plugin) { _ -> DatabaseLoader.deleteRule(it.id) }
                }

                val newRule = Rule(
                    id = UUID.randomUUID(),
                    ruleSetId = targetRuleSet.id,
                    regionId = null,
                    action = MetaAction.valueOf(metaAction.name),
                    conditions = conditionsMap,
                    result = ruleResult,
                    priority = priority
                )

                targetRuleSet.rules.add(newRule)

                Bukkit.getAsyncScheduler().runNow(ProRegion.Companion.plugin) { _ ->
                    DatabaseLoader.insertRule(newRule)
                }

                player.sendMessage(ProRegion.Companion.mm.deserialize("<green>规则集 <yellow>$rulesetName</yellow> 更新成功！[优先级: $priority]</green>"))
            }
        }

        "player" -> {
            val target = runCatching { Util.chooseSelectedEntity(context, "targetPlayer") as? Player }.getOrNull()
                ?: return Util.error(context, "找不到目标玩家。")

            val playerGrants = RegionCacheManager.playerGrants.computeIfAbsent(target.uniqueId) { mutableMapOf() }
                .computeIfAbsent(targetRegion.id) { mutableListOf() }

            val standaloneMap =
                RegionCacheManager.standaloneRules.computeIfAbsent(targetRegion.id) { mutableMapOf() }

            // 寻找该玩家拥有的，且上下文完全一致的独立规则授权
            val existingGrant = playerGrants.find { grant ->
                if (grant.standaloneRuleId != null) {
                    val rule = standaloneMap[grant.standaloneRuleId]
                    rule?.action == metaAction && rule.conditions == conditionsMap
                } else false
            }

            if (isDeletion) {
                if (existingGrant == null) return Util.error(context, "找不到匹配的玩家独立规则供移除。")
                val ruleId = existingGrant.standaloneRuleId!!

                playerGrants.remove(existingGrant)
                standaloneMap.remove(ruleId)

                Bukkit.getAsyncScheduler().runNow(ProRegion.Companion.plugin) { _ ->
                    DatabaseLoader.deleteGrant(existingGrant.id)
                    DatabaseLoader.deleteRule(ruleId)
                }
                player.sendMessage(ProRegion.Companion.mm.deserialize("<green>玩家 <white>${target.name}</white> 的独立规则已移除 (恢复继承)！</green>"))

            } else {
                // 覆盖更新：先删旧规则与旧授予记录
                existingGrant?.let { grant ->
                    val ruleId = grant.standaloneRuleId!!
                    playerGrants.remove(grant)
                    standaloneMap.remove(ruleId)
                    Bukkit.getAsyncScheduler().runNow(ProRegion.Companion.plugin) { _ ->
                        DatabaseLoader.deleteGrant(grant.id)
                        DatabaseLoader.deleteRule(ruleId)
                    }
                }

                val newRule = Rule(
                    id = UUID.randomUUID(),
                    ruleSetId = null,
                    regionId = targetRegion.id,
                    action = MetaAction.valueOf(metaAction.name),
                    conditions = conditionsMap,
                    result = ruleResult,
                    priority = priority
                )

                val newGrant = GrantData(
                    id = UUID.randomUUID(),
                    playerUuid = target.uniqueId,
                    targetRegionId = targetRegion.id,
                    ruleSetId = null,
                    standaloneRuleId = newRule.id,
                    grantedAt = System.currentTimeMillis()
                )

                standaloneMap[newRule.id] = newRule
                playerGrants.add(newGrant)

                Bukkit.getAsyncScheduler().runNow(ProRegion.Companion.plugin) { _ ->
                    DatabaseLoader.insertRule(newRule)
                    DatabaseLoader.insertGrant(newGrant)
                }

                player.sendMessage(ProRegion.Companion.mm.deserialize("<green>已向玩家 <white>${target.name}</white> 授予/更新独立规则！[优先级: $priority]</green>"))
            }
        }
    }

    return 1
}
