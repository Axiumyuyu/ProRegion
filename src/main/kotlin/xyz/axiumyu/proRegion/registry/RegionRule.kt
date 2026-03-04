package xyz.axiumyu.proRegion.registry

import xyz.axiumyu.proRegion.registry.constant.MetaAction
import xyz.axiumyu.proRegion.registry.constant.RuleState
import xyz.axiumyu.proRegion.registry.constant.TargetScope

/**
 * 区域规则的核心数据类
 * 它可以被完美序列化为 JSON 存入数据库
 */
data class RegionRule(
    val action: MetaAction,                // 高度抽象的行为，如 "BREAK", "PLACE", "EXPLODE", "INTERACT"
    val state: RuleState,              // 允许、拒绝、弃权
    val priority: Int,                 // 优先级，数字越大越优先
    val scope: TargetScope,            // 作用域：全局、身份组、特定玩家
    val scopeId: String?,              // 如果是 ROLE 则为 RoleID，如果是 PLAYER 则为 UUID 字符串，GLOBAL 为 null
    val conditions: Map<String, String> // 核心：动态条件键值对，例如 {"entity": "WITHER"} 或 {"material": "STONE"}
) {
    /**
     * 引擎核心判断逻辑：检查当前事件上下文是否满足此规则的所有条件
     */
    fun matches(context: Map<String, String>): Boolean {
        // 规则中定义的所有条件，都必须在当前事件上下文中找到完全相等的对应值
        return conditions.all { (key, expectedValue) ->
            val actualValue = context[key]
            // 支持通配符 "*" 增强灵活性
            expectedValue == "*" || actualValue == expectedValue
        }
    }
}
