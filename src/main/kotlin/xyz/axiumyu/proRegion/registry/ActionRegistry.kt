package xyz.axiumyu.proRegion.registry

import org.bukkit.event.entity.EntityDamageEvent
import org.bukkit.event.player.PlayerTeleportEvent
import xyz.axiumyu.proRegion.registry.constant.BlockChangeCause
import xyz.axiumyu.proRegion.registry.constant.BreakPlaceState
import xyz.axiumyu.proRegion.registry.constant.EntityState
import xyz.axiumyu.proRegion.registry.constant.InteractState
import xyz.axiumyu.proRegion.registry.constant.ItemActionState
import xyz.axiumyu.proRegion.registry.constant.MetaAction
import xyz.axiumyu.proRegion.registry.constant.MoveState
import xyz.axiumyu.proRegion.registry.resolver.ActionKeys.BLOCK_KEY
import xyz.axiumyu.proRegion.registry.resolver.ActionKeys.CAUSE_KEY
import xyz.axiumyu.proRegion.registry.resolver.ActionKeys.ITEM_KEY
import xyz.axiumyu.proRegion.registry.resolver.ActionKeys.SOURCE_KEY
import xyz.axiumyu.proRegion.registry.resolver.ActionKeys.STATE_KEY
import xyz.axiumyu.proRegion.registry.resolver.ActionKeys.TARGET_KEY
import xyz.axiumyu.proRegion.registry.resolver.EntityResolver
import xyz.axiumyu.proRegion.registry.resolver.EnumResolver
import xyz.axiumyu.proRegion.registry.resolver.MaterialResolver

/*
object ActionRegistry {

    // 1. 定义标准的上下文键，消除魔法字符串带来的拼写隐患

    // 方块种类
    const val KEY_BLOCK = "block"

    // 物品种类
    const val KEY_ITEM = "item"

    // 来源
    const val KEY_SOURCE = "source"

    // 受击实体/被右键的实体/事件中的唯一非玩家实体
    const val KEY_TARGET = "target"

    // 伤害/破坏/产生/移动原因
    const val KEY_CAUSE = "cause"

    // 产生/消失/进/出/破坏/放置
    const val KEY_STATE = "state"

    // 2. 核心注册表：根行为 -> 允许输入的参数键集合
    val SCHEMAS: Map<MetaAction, Set<String>> = mapOf(

        // 破坏/放置方块:<方块类型>,[手持物品], <放置/破坏>, [来源]
        BLOCK to setOf(KEY_BLOCK, KEY_ITEM, KEY_STATE, KEY_SOURCE),

        // 右键交互: [目标方块], [目标实体], [手持物品], [交互方式]
        INTERACT to setOf(KEY_BLOCK, KEY_ITEM, KEY_TARGET, KEY_STATE),

        // 伤害:[伤害来源], [伤害对象], [伤害原因]
        DAMAGE to setOf(KEY_SOURCE, KEY_TARGET, KEY_CAUSE),


        // 移动/传送: [原因], [手持物品], [移动的对象(仅实体,若设置玩家移动则使用scope)]
        MOVE to setOf(KEY_CAUSE, KEY_ITEM, KEY_TARGET),

        // 物品捡起/丢出: [物品来源], [原因], <物品类型>, <丢出/捡起>
        ITEM to setOf(KEY_SOURCE, KEY_CAUSE, KEY_ITEM, KEY_STATE),

        // 实体生成/消失: <实体类型>, 原因
        ENTITY to setOf(KEY_TARGET, KEY_CAUSE)
    )

    // 3. 命令处理器调用此方法，秒级校验玩家输入的参数是否合法
    fun validateCommandContext(action: MetaAction, inputKeys: Set<String>): Result<Unit> {
        val allowedKeys = SCHEMAS[action]
            ?: return Result.failure(IllegalArgumentException("未知的根行为: $action"))

        val invalidKeys = inputKeys.filterNot { allowedKeys.contains(it) }

        return if (invalidKeys.isEmpty()) {
            Result.success(Unit)
        } else {
            Result.failure(IllegalArgumentException("行为 $action 不支持参数: $invalidKeys。允许的参数有: $allowedKeys"))
        }
    }

}
*/

object ActionRegistry {

    @JvmField
    val SCHEMAS: Map<MetaAction, SchemaDefinition> = mapOf(

        // 破坏/放置方块:<方块类型>,[手持物品], <放置/破坏>, [来源], [原因]
        MetaAction.BLOCK to SchemaDefinition(
            // BLOCK 的 state 只能是 BREAK/PLACE
            required = mapOf(BLOCK_KEY to MaterialResolver, STATE_KEY to EnumResolver(BreakPlaceState::class.java)),
            optional = mapOf(
                ITEM_KEY to MaterialResolver,
                SOURCE_KEY to EntityResolver,
                CAUSE_KEY to EnumResolver(BlockChangeCause::class.java)
            )
        ),

        // 伤害:[伤害来源], <伤害对象>, [伤害原因]
        MetaAction.DAMAGE to SchemaDefinition(
            required = mapOf(TARGET_KEY to EntityResolver),
            // DAMAGE 的 cause 绑定了 Bukkit 原生的 DamageCause 枚举！
            optional = mapOf(
                SOURCE_KEY to EntityResolver,
                CAUSE_KEY to EnumResolver(EntityDamageEvent.DamageCause::class.java),
                ITEM_KEY to MaterialResolver
            )
        ),

        // 移动/传送: [原因], [手持物品], [移动的对象(仅实体,若设置玩家移动则使用scope)], <状态(走出去/领地内移动/走进领地)>
        MetaAction.MOVE to SchemaDefinition(
            required = mapOf(STATE_KEY to EnumResolver(MoveState::class.java)),
            // MOVE 的 cause 绑定了 Bukkit 原生的 TeleportCause 枚举！
            optional = mapOf(
                TARGET_KEY to EntityResolver,
                CAUSE_KEY to EnumResolver(PlayerTeleportEvent.TeleportCause::class.java),
                ITEM_KEY to MaterialResolver
            )

        ),

        // 实体: <实体类型>, <原因>, [生成/消失原因]
        MetaAction.ENTITY to SchemaDefinition(
            required = mapOf(TARGET_KEY to EntityResolver, STATE_KEY to EnumResolver(EntityState::class.java)),
            optional = mapOf(CAUSE_KEY to EntityResolver)
        ),

        // 物品: <丢出/捡起>, <物品类型>, [来源],
        MetaAction.ITEM to SchemaDefinition(
            required = mapOf(STATE_KEY to EnumResolver(ItemActionState::class.java), ITEM_KEY to MaterialResolver),
            optional = mapOf(SOURCE_KEY to EntityResolver)
        ),

        // 右键交互: [目标方块], [目标实体], [手持物品], <交互方式>
        MetaAction.INTERACT to SchemaDefinition(
            required = mapOf(STATE_KEY to EnumResolver(InteractState::class.java)),
            optional = mapOf(TARGET_KEY to EntityResolver, ITEM_KEY to MaterialResolver, BLOCK_KEY to MaterialResolver)
        ),

        // 容器: <来源方块> <目标方块> [物品类型] [状态(进入/离开)]
        MetaAction.CONTAINER to SchemaDefinition(
            required = mapOf(SOURCE_KEY to MaterialResolver, TARGET_KEY to MaterialResolver),
            optional = mapOf(ITEM_KEY to MaterialResolver, STATE_KEY to EnumResolver(ItemActionState::class.java))
        )
    )
}