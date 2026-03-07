package xyz.axiumyu.proRegion.registry.data

import java.util.UUID

/**
 * 授予关系内存实体：连接玩家、空间与规则的纽带
 */
data class GrantData(
    val id: UUID,
    val playerUuid: UUID,
    val targetRegionId: UUID,
    val ruleSetId: UUID?,
    val standaloneRuleId: UUID?,
    val grantedAt: Long
) {
    init {
        // 防御性编程：在实例化瞬间进行逻辑互斥校验
        // xor 异或操作：必须且只能有一个不为 null。
        // 如果数据库出现脏数据，这里会直接阻断并抛出异常，防止污染内存模型。
        require((ruleSetId != null) xor (standaloneRuleId != null)) {
            "数据完整性错误: GrantData [$id] 必须且只能关联 RuleSet 或 StandaloneRule 其中之一！"
        }
    }

    /**
     * 快捷属性：判断这是否是一条独立规则的授予记录
     */
    val isStandaloneGrant: Boolean
        get() = standaloneRuleId != null
}