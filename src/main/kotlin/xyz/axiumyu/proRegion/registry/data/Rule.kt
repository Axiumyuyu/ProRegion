package xyz.axiumyu.proRegion.registry.data

import xyz.axiumyu.proRegion.registry.constant.MetaAction
import xyz.axiumyu.proRegion.registry.constant.RuleState
import java.util.UUID

/**
 * 规则内存实体：权限裁决的最小原子
 */
data class Rule(
    val id: UUID,
    val ruleSetId: UUID?, // 独立规则时为 null
    val regionId: UUID?,  // 非独立规则时为 null
    val action: MetaAction,
    val conditions: Map<String, String>,
    var result: RuleState, // var: 允许玩家翻转允许/拒绝状态
    var priority: Int       // var: 允许玩家调整优先级
) {
    /**
     * 判断是否为独立规则（Standalone Rule）
     */
    val isStandalone: Boolean
        get() = ruleSetId == null

    /**
     * 惰性计算（Lazy）特异性权重（类似于 CSS 选择器）。
     * 只在第一次被调用时计算，随后缓存结果，极大优化高频事件的裁决性能。
     */
    val specificity: Int by lazy {
        var score = 0
        for (value in conditions.values) {
            when {
                value == "*" -> score += 1      // 通配符，权重最低
                value.startsWith("#") -> score += 5 // Minecraft Tag，范围匹配，权重中等
                else -> score += 10             // 精确指定，权重最高
            }
        }
        score
    }

    /**
     * 核心匹配逻辑：判断传入的真实上下文是否满足本规则定义的条件
     * 注意：这里的参数 `actualContext` 是从 `RuleContext` 中解析出来的 Map<String, Any>
     */
    fun matches(actualContext: Map<String, Any>): Boolean {
        for ((key, requiredValue) in conditions) {
            val actualValue = actualContext[key] ?: return false

            // 如果规则要求通配符，直接跳过当前条件的比对
            if (requiredValue == "*") continue

            // TODO: 未来在这里接入 ActionRegistry 的 Resolver 进行智能比对（如 Tag 解析）
            // 目前使用基础的字符串比对
            if (requiredValue != actualValue.toString()) {
                return false
            }
        }
        return true
    }
}