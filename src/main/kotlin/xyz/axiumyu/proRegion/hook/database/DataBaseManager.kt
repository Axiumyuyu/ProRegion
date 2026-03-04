package xyz.axiumyu.proRegion.hook.database

import org.ktorm.database.Database
import org.ktorm.dsl.*
import xyz.axiumyu.proRegion.Claim
import xyz.axiumyu.proRegion.ClaimManager
import xyz.axiumyu.proRegion.region.SpatialIndex
import xyz.axiumyu.proRegion.registry.RegionRule
import xyz.axiumyu.proRegion.registry.constant.RuleState
import xyz.axiumyu.proRegion.registry.constant.TargetScope

object DatabaseManager {
    // 初始化 Ktorm 数据库连接 (假设使用 SQLite 本地文件)
    val db = Database.connect("jdbc:sqlite:plugins/ProRegion/data.db")

    /**
     * 服务器启动时：将数据库数据全部加载到我们设计的内存引擎中
     */
    fun loadAllClaimsToMemory() {
        // 1. 读取所有领地基础信息
        val claimsQuery = db.from(ClaimsTable).select()
        val claimsMap = mutableMapOf<String, Claim>() // id -> Claim

        for (row in claimsQuery) {
            val claimId = row[ClaimsTable.claimId]!!
            val ownerUid = row[ClaimsTable.ownerUid]!!
            val worldUid = row[ClaimsTable.worldUid]!!
            // 重建 BoundingBox
            val box = org.bukkit.util.BoundingBox(
                row[ClaimsTable.minX]!!.toDouble(), row[ClaimsTable.minY]!!.toDouble(), row[ClaimsTable.minZ]!!.toDouble(),
                row[ClaimsTable.maxX]!!.toDouble(), row[ClaimsTable.maxY]!!.toDouble(), row[ClaimsTable.maxZ]!!.toDouble()
            )
            val claim = Claim(ownerUid,worldUid,claimId, row[ClaimsTable.name]!!, box)
            claimsMap[claimId] = claim

            // 将领地挂载到我们的 O(1) 空间索引上
            SpatialIndex.registerClaim(claim)
        }

        // 2. 读取所有规则，并自动装配到对应的领地内存对象中
        val rulesQuery = db.from(ClaimRulesTable).select()
        for (row in rulesQuery) {
            val claimId = row[ClaimRulesTable.claimId]!!
            val claim = claimsMap[claimId] ?: continue

            // 完美的面向对象构造，conditions 字段会被自动反序列化为 Map
            val rule = RegionRule(
                action = row[ClaimRulesTable.action]!!,
                state = RuleState.valueOf(row[ClaimRulesTable.state]!!),
                priority = row[ClaimRulesTable.priority]!!,
                scope = TargetScope.valueOf(row[ClaimRulesTable.scope]!!),
                scopeId = row[ClaimRulesTable.scopeId],
                conditions = row[ClaimRulesTable.conditions] ?: emptyMap()
            )

            ClaimManager.addRule(rule) // 添加到领地的内存规则树中
        }
    }

    /**
     * 玩家新增一条规则时：插入数据库
     */
    fun insertRule(claimId: String, rule: RegionRule) {
        // Ktorm 的 DSL 插入，极致优雅
        db.insert(ClaimRulesTable) {
            set(it.id, java.util.UUID.randomUUID().toString())
            set(it.claimId, claimId)
            set(it.action, rule.action)
            set(it.state, rule.state.name)
            set(it.priority, rule.priority)
            set(it.scope, rule.scope.name)
            set(it.scopeId, rule.scopeId)
            // 这里只需传入 Map 对象，自定义的 SqlType 会自动将其转为 JSON 字符串存入
            set(it.conditions, rule.conditions)
        }
    }
}