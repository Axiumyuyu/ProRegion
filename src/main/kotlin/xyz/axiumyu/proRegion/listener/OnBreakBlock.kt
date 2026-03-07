package xyz.axiumyu.proRegion.listener

import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockBreakEvent
import xyz.axiumyu.proRegion.region.RegionManager
import xyz.axiumyu.proRegion.ProRegion.Companion.mm
import xyz.axiumyu.proRegion.registry.ActionRegistry
import xyz.axiumyu.proRegion.registry.constant.MetaAction
import xyz.axiumyu.proRegion.registry.constant.RuleState

object OnBreakBlock : Listener {
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onBlockBreak(event: BlockBreakEvent) {
        val block = event.block
        val player = event.player

        // 1. O(1) 命中领地缓存
        val claim = RegionManager.getRegionAt(block.location) ?: return

        // 2. 提取上下文 (Context Extraction)
        val context = mapOf(
            ActionRegistry.KEY_BLOCK to block.type.name,
            ActionRegistry.KEY_ITEM to player.inventory.itemInMainHand.type.name
        )

        // 3. 引擎评估：向领地请求玩家在当前上下文中的最终裁决
        // evaluate 内部会合并玩家特权、角色组权限和全局权限，返回 ALLOW, DENY 或 INHERIT
        val state = claim.evaluateRule(player.uniqueId, MetaAction.BREAK, context)

        if (state == RuleState.DENY) {
            event.isCancelled = true
            player.sendActionBar(mm.deserialize("<red>该区域禁止破坏 ${block.type}！</red>"))
        }
    }
}