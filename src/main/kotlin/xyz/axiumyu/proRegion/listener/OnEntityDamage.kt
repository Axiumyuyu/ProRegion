package xyz.axiumyu.proRegion.listener

import org.bukkit.entity.Player
import org.bukkit.entity.Projectile
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.entity.EntityDamageByEntityEvent
import xyz.axiumyu.proRegion.region.RegionManager
import xyz.axiumyu.proRegion.ProRegion.Companion.mm
import xyz.axiumyu.proRegion.registry.ActionRegistry
import xyz.axiumyu.proRegion.registry.constant.MetaAction
import xyz.axiumyu.proRegion.registry.constant.RuleState

object OnEntityDamage: Listener {
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onEntityDamage(event: EntityDamageByEntityEvent) {
        val target = event.entity
        val claim = RegionManager.getRegionAt(target.location) ?: return

        // 【陷阱排雷】如果是弓箭或三叉戟击中，damager 是 Arrow，我们需要回溯到射出箭的 Shooter
        var actualDamager = event.damager
        if (actualDamager is Projectile && actualDamager.shooter is org.bukkit.entity.Entity) {
            actualDamager = actualDamager.shooter as org.bukkit.entity.Entity
        }

        // 提取上下文
        val context = mutableMapOf(
            ActionRegistry.KEY_TARGET to target.type.name,
            ActionRegistry.KEY_SOURCE to actualDamager.type.name,
            ActionRegistry.KEY_CAUSE to event.cause.name
        )

        // 如果攻击者是玩家，把手里的武器也放进上下文，支持 "禁止用钻石剑砍猪" 这种规则
        if (actualDamager is Player) {
            context[ActionRegistry.KEY_ITEM] = actualDamager.inventory.itemInMainHand.type.name
        }

        // 评估规则
        // 如果攻击者是玩家，走玩家权限链；如果是僵尸互殴，走领地的 GLOBAL 全局权限链
        val uuid = (actualDamager as? Player)?.uniqueId
        val state = claim.evaluateRule(uuid, MetaAction.DAMAGE, context)

        if (state == RuleState.DENY) {
            event.isCancelled = true
            if (actualDamager is Player) {
                actualDamager.sendActionBar(mm.deserialize("<red>该区域禁止此伤害行为！</red>"))
            }
        }
    }
}