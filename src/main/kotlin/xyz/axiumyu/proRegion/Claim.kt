package xyz.axiumyu.proRegion

import org.bukkit.Location
import org.bukkit.util.BoundingBox
import xyz.axiumyu.proRegion.registry.constant.MetaAction
import xyz.axiumyu.proRegion.registry.constant.RuleState
import java.util.UUID

class Claim(
    val owner: UUID,
    val worldUID : UUID,
    val id: String,
    var name: String,
    val boundingBox: BoundingBox
) {
    fun evaluateRule(playerId: UUID?, action: MetaAction, context: Map<String, String>): RuleState{
        TODO()
    }

    fun contains(loc: Location): Boolean {
        // BoundingBox 底层就是比较 x >= minX && x < maxX (注意是小于，因为加了1.0)
        return loc.world.uid == this.worldUID && boundingBox.contains(loc.x, loc.y, loc.z)
    }
}