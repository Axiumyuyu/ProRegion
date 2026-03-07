package xyz.axiumyu.proRegion.registry.data

import net.kyori.adventure.text.Component
import org.bukkit.Material
import xyz.axiumyu.proRegion.registry.constant.MetaAction
import java.util.UUID

data class RuleSet(
    val id: UUID,
    var displayName: Component,
    val regionId: UUID?,
    val isGlobal: Boolean,
    var iconMaterial: Material,
    var name: String
){
    // 聚合关系：在 CacheManager 组装时填充，持有该规则集下的所有规则
    val rules: MutableList<Rule> = mutableListOf()

    /**
     * 快速提取特定元行为的所有相关规则
     */
    fun getRulesForAction(metaAction: MetaAction): List<Rule> {
        return rules.filter { it.action == metaAction }
    }
}