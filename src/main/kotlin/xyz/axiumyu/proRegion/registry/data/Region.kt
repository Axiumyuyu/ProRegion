package xyz.axiumyu.proRegion.registry.data

import org.bukkit.Location
import org.bukkit.util.BoundingBox
import xyz.axiumyu.proRegion.hook.database.BankData
import xyz.axiumyu.proRegion.registry.constant.MetaAction
import xyz.axiumyu.proRegion.registry.constant.RegionState
import xyz.axiumyu.proRegion.registry.constant.RuleState
import java.util.UUID

class Region(
    var ownerUuid: UUID,
    val worldUid : UUID,
    val id: UUID,
    var name: String,
    val boundingBox: BoundingBox,
    var state: RegionState = RegionState.NORMAL,
    var tpLocation: Location,
    val bankData: BankData,
    var expireAt: Long
) {

    /**
     * 业务状态：领地是否已过期
     */
    fun isExpired(): Boolean {
        return expireAt > 0 && System.currentTimeMillis() > expireAt
    }

    /**
     * 业务状态：领地是否处于可被正常使用的状态
     */
    fun isOperational(): Boolean {
        return state == RegionState.NORMAL && !isExpired()
    }

    val customMsg = mutableMapOf<String, String>()

    fun evaluateRule(playerId: UUID?, action: MetaAction, context: Map<String, String>): RuleState {
        TODO()
    }

    fun contains(loc: Location): Boolean {
        // BoundingBox 底层就是比较 x >= minX && x < maxX (注意是小于，因为加了1.0)
        return loc.world.uid == this.worldUid && boundingBox.contains(loc.x, loc.y, loc.z)
    }
}