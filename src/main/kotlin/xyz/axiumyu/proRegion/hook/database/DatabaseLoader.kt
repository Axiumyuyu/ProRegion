package xyz.axiumyu.proRegion.hook.database

import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.util.BoundingBox
import org.ktorm.database.Database
import org.ktorm.dsl.*
import xyz.axiumyu.proRegion.ProRegion.Companion.mm
import xyz.axiumyu.proRegion.registry.data.Region
import xyz.axiumyu.proRegion.region.SpatialIndex
import xyz.axiumyu.proRegion.registry.constant.MetaAction
import xyz.axiumyu.proRegion.registry.data.GrantData
import xyz.axiumyu.proRegion.registry.data.Rule
import xyz.axiumyu.proRegion.registry.data.RuleSet

/*
object DatabaseManager {
    // 初始化 Ktorm 数据库连接 (假设使用 SQLite 本地文件)
    val db = Database.connect("jdbc:sqlite:plugins/ProRegion/data.db")

    //服务器启动时：将数据库数据全部加载到我们设计的内存引擎中
    fun loadAllClaimsToMemory() {
        // 1. 读取所有领地基础信息
        val claimsQuery = db.from(Regions).select()
        val claimsMap = mutableMapOf<String, Claim>() // id -> Claim

        for (row in claimsQuery) {
            val claimId = row[Regions.claimId]!!
            val ownerUid = row[Regions.ownerUid]!!
            val worldUid = row[Regions.worldUid]!!
            // 重建 BoundingBox
            val box = org.bukkit.util.BoundingBox(
                row[Regions.minX]!!.toDouble(), row[Regions.minY]!!.toDouble(), row[Regions.minZ]!!.toDouble(),
                row[Regions.maxX]!!.toDouble(), row[Regions.maxY]!!.toDouble(), row[Regions.maxZ]!!.toDouble()
            )
            val claim = Claim(ownerUid,worldUid,claimId, row[Regions.name]!!, box)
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
                id = row[ClaimRulesTable.id]!!,
                action = MetaAction.valueOf(row[ClaimRulesTable.action]!!),
                state = RuleState.valueOf(row[ClaimRulesTable.state]!!),
                priority = row[ClaimRulesTable.priority]!!,
                scope = TargetScope.valueOf(row[ClaimRulesTable.scope]!!),
                scopeId = row[ClaimRulesTable.scopeId],
                conditions = row[ClaimRulesTable.conditions] ?: emptyMap()
            )

            ClaimManager.addRule(rule) // 添加到领地的内存规则树中
        }
    }

*
     * 玩家新增一条规则时：插入数据库


    fun insertRule(claimId: String, rule: RegionRule) {
        // Ktorm 的 DSL 插入，极致优雅
        db.insert(ClaimRulesTable) {
            set(it.id, java.util.UUID.randomUUID().toString())
            set(it.claimId, claimId)
            set(it.action, rule.action.name)
            set(it.state, rule.state.name)
            set(it.priority, rule.priority)
            set(it.scope, rule.scope.name)
            set(it.scopeId, rule.scopeId)
            // 这里只需传入 Map 对象，自定义的 SqlType 会自动将其转为 JSON 字符串存入
            set(it.conditions, rule.conditions)
        }
    }
}*/


import xyz.axiumyu.proRegion.registry.constant.RegionState
import xyz.axiumyu.proRegion.registry.constant.RuleState
import java.util.UUID

object DatabaseLoader {

    // 假设在主类中初始化时传入或通过依赖注入获取
    lateinit var database: Database

    /**
     * 读取所有的领地
     */
    fun loadAllRegions(): List<Region> {
        return database.from(Regions).select().map { row ->
            val box = BoundingBox(
                row[Regions.minX]!!.toDouble(), row[Regions.minY]!!.toDouble(), row[Regions.minZ]!!.toDouble(),
                row[Regions.maxX]!!.toDouble(), row[Regions.maxY]!!.toDouble(), row[Regions.maxZ]!!.toDouble()
            )
            val tpLocation = Location(
                Bukkit.getWorld(row[Regions.worldUid]!!),
                row[Regions.tpX]!!,
                row[Regions.tpY]!!,
                row[Regions.tpZ]!!,
                row[Regions.tpYaw]!!,
                row[Regions.tpPitch]!!
            )
            Region(
                id = row[Regions.id]!!,
                ownerUuid = row[Regions.ownerUuid]!!,
                worldUid = row[Regions.worldUid]!!,
                boundingBox = box,
                tpLocation = tpLocation,

                expireAt = row[Regions.leaseExpire]!!,
                bankData = row[Regions.bankData]!!,
                name = row[Regions.name]!!,
                state = RegionState.valueOf(row[Regions.state]!!)
            ).apply {
                SpatialIndex.registerRegion(this)
                customMsg.putAll(row[Regions.customMessages] ?: emptyMap())
            }
        }
    }

    /**
     * 读取所有的规则集
     */
    fun loadAllRuleSets(): List<RuleSet> {
        return database.from(RuleSets).select().map { row ->
            RuleSet(
                id = row[RuleSets.id]!!,
                displayName = mm.deserialize(row[RuleSets.displayName]?: row[RuleSets.name]!!),
                isGlobal = row[RuleSets.isGlobal]!!,
                regionId = row[RuleSets.regionId], // 允许为 null
                iconMaterial = Material.getMaterial(row[RuleSets.iconMaterial]?: "PAPER")?: Material.PAPER,
                name = row[RuleSets.name]!!
            )
        }
    }

    /**
     * 读取所有的规则（包含独立规则和规则集内的规则）
     */
    fun loadAllRules(): List<Rule> {
        return database.from(Rules).select().map { row ->
            Rule(
                id = row[Rules.id]!!,
                ruleSetId = row[Rules.ruleSetId], // 独立规则时为 null
                regionId = row[Rules.regionId],   // 非独立规则时为 null
                action = MetaAction.valueOf(row[Rules.metaAction]!!),
                conditions = row[Rules.conditions] ?: emptyMap(), // 健壮性处理
                result = RuleState.valueOf(row[Rules.result]!!),
                priority = row[Rules.priority]!!
            )
        }
    }

    /**
     * 读取所有的授予关系
     */
    fun loadAllGrants(): List<GrantData> {
        return database.from(Grants).select().map { row ->
            GrantData(
                id = row[Grants.id]!!,
                playerUuid = row[Grants.playerUuid]!!,
                targetRegionId = row[Grants.targetRegionId]!!,
                ruleSetId = row[Grants.ruleSetId],
                standaloneRuleId = row[Grants.standaloneRuleId],
                grantedAt = row[Grants.grantedAt]!!
            )
        }
    }

    fun insertRegion(newRegion: Region) {
        TODO("Not yet implemented")
    }

    fun deleteRegion(regionId: UUID){

    }

    fun insertRule(rule: Rule){

    }

    fun deleteRule(ruleId: UUID){

    }

    fun insertGrant(grant: GrantData){

    }

    fun deleteGrant(grantId: UUID){

    }

    fun updateRuleSet(ruleSet: RuleSet) {
        TODO("Not yet implemented")
    }

    fun insertRuleSet(newRuleSet: RuleSet) {


    }

    fun deleteRuleSet(id: UUID) {
        TODO("Not yet implemented")
    }

    fun updateRegionBounds(region: Region) {}
    fun updateRegionName(id: UUID, name: String) {
        TODO("Not yet implemented")
    }

    fun updateRegionLeaseAndState(id: UUID, expireAt: Long, state: RegionState) {
        TODO("Not yet implemented")
    }

    fun updateRegionState(id: UUID, state: RegionState) {
        TODO("Not yet implemented")
    }

    fun updateRegionOwnerAndState(id: UUID, ownerUuid: UUID, state: RegionState) {
        TODO("Not yet implemented")
    }

    fun updateRegionBank(region: Region) {
        TODO("Not yet implemented")
    }

    fun updateRegionTeleport(id: UUID, tpLocation: Location) {
        TODO("Not yet implemented")
    }

    fun updateRegionMessages(id: UUID, customMsg: MutableMap<String, String>) {
        TODO("Not yet implemented")
    }
}