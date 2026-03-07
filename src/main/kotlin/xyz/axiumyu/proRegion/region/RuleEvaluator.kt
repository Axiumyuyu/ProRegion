package xyz.axiumyu.proRegion.region

import xyz.axiumyu.proRegion.registry.constant.MetaAction
import xyz.axiumyu.proRegion.registry.constant.RuleState
import xyz.axiumyu.proRegion.registry.data.Rule

/**
 * 评估器专用的轻量级数据载体，用于将规则与玩家的授予时间戳绑定
 */
data class ActiveRule(
    val rule: Rule,
    val grantedAt: Long
)

/**
 * 核心权限裁决引擎：纯净、无状态的单例管线
 */
object RuleEvaluator {

    /**
     * 评估上下文并得出最终权限结果
     * 这是一个无状态的纯函数，对输入数据进行只读的 O(N) 遍历，线程安全且性能极高。
     *
     * @param action 当前触发的元行为 (例如 "BLOCK")
     * @param actualContext 触发时的真实动态上下文 (例如 mapOf("BLOCK_KEY" to Material.STONE))
     * @param availableRules 玩家在该领地内拥有的所有活跃规则及其授予时间
     * @return 最终的裁决结果：ALLOW, DENY, 或 INHERIT
     */
    fun evaluate(
        action: MetaAction,
        actualContext: Map<String, Any>,
        availableRules: List<ActiveRule>
    ): RuleState {
        // 1. 初筛 (Filter)
        // 过滤出元行为匹配，且动态上下文完全满足规则条件的记录
        val validRules = availableRules.filter { active ->
            active.rule.action == action && active.rule.matches(actualContext)
        }

        // 没找到任何相关规则，说明领地没有定义该行为，交由全局兜底（返回默认的 INHERIT）
        if (validRules.isEmpty()) {
            return RuleState.INHERIT
        }

        // 2. 裁决与提取胜出者 (O(N) 遍历寻找最大值)
        // 这里的比较器链完美映射了我们设计的裁决层级：
        //   第一层：优先级 (Priority) 更大者胜出
        //   第二层：特异性 (Specificity) 更大者胜出
        //   第三层：同等冲突下，最新拥有者 (GrantedAt) 胜出
        val winningRule = validRules.maxWithOrNull(
            compareBy<ActiveRule> { it.rule.priority }
                .thenBy { it.rule.specificity }
                .thenBy { it.grantedAt }
        )

        // 3. 输出决断
        return winningRule?.rule?.result ?: RuleState.INHERIT
    }
}