package xyz.axiumyu.proRegion.hook.database

import xyz.axiumyu.proRegion.registry.data.GrantData
import xyz.axiumyu.proRegion.registry.data.Region
import xyz.axiumyu.proRegion.registry.data.Rule
import xyz.axiumyu.proRegion.registry.data.RuleSet
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.collections.mutableListOf

object RegionCacheManager {
    // 领地缓存 (ID -> 领地)
    val regions = ConcurrentHashMap<UUID, Region>()

    // 全局规则集缓存 (ID -> 规则集)
    val globalRuleSets = ConcurrentHashMap<UUID, RuleSet>()

    // 领地规则集缓存 (领地ID -> (规则集ID -> 规则集))
    val localRuleSets = ConcurrentHashMap<UUID, MutableMap<UUID, RuleSet>>()

    // 独立规则缓存 (领地ID -> (规则ID -> 规则))
    val standaloneRules = ConcurrentHashMap<UUID, MutableMap<UUID, Rule>>()

    // 玩家授予关系缓存 (玩家UUID -> (领地ID -> 该玩家在该领地的所有授予))
    val playerGrants = ConcurrentHashMap<UUID, MutableMap<UUID, MutableList<GrantData>>>()

    /**
     * 在插件启动时调用，一次性加载并组装关系树
     */
    @JvmStatic
    fun loadAndAssembleAll() {
        // 1. 清空当前缓存
        regions.clear()
        globalRuleSets.clear()
        localRuleSets.clear()
        standaloneRules.clear()
        playerGrants.clear()

        // 2. 加载基础数据
        val allRegions = DatabaseLoader.loadAllRegions()
        val allRuleSets = DatabaseLoader.loadAllRuleSets()
        val allRules = DatabaseLoader.loadAllRules()
        val allGrants = DatabaseLoader.loadAllGrants()

        // 3. 填充领地
        allRegions.forEach { regions[it.id] = it }

        // 4. 将规则分类挂载到规则集或独立规则容器中
        val ruleSetMap = allRuleSets.associateBy { it.id }
        allRules.forEach { rule ->
            if (rule.ruleSetId != null) {
                // 属于某个规则集
                ruleSetMap[rule.ruleSetId]?.rules?.add(rule)
            } else if (rule.regionId != null) {
                // 是独立规则，挂载到对应领地
                standaloneRules.computeIfAbsent(rule.regionId) { mutableMapOf() }[rule.id] = rule
            }
        }

        // 5. 将组装好的规则集存入缓存
        ruleSetMap.values.forEach { ruleSet ->
            if (ruleSet.isGlobal) {
                globalRuleSets[ruleSet.id] = ruleSet
            } else if (ruleSet.regionId != null) {
                localRuleSets.computeIfAbsent(ruleSet.regionId) { mutableMapOf() }[ruleSet.id] = ruleSet
            }
        }

        // 6. 组装玩家授予关系
        allGrants.forEach { grant ->
            playerGrants
                .computeIfAbsent(grant.playerUuid) { mutableMapOf() }
                .computeIfAbsent(grant.targetRegionId) { mutableListOf() }
                .add(grant)
        }

        // 可选：你可以在这里添加一些日志，例如 "成功加载了 X 个领地，Y 条规则..."
    }
}