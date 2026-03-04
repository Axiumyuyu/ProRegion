package xyz.axiumyu.proRegion.hook.database

import org.ktorm.schema.Table
import org.ktorm.schema.int
import org.ktorm.schema.varchar
import org.ktorm.schema.uuid

// --- 表 1：领地基础信息表 ---
object ClaimsTable : Table<Nothing>("proregion_claims") {
    // 基础元数据
    val id = varchar("id").primaryKey() // UUID string
    val claimId = varchar("claim_id")
    val name = varchar("name")
    val ownerUid = uuid("owner_uid")
    val worldUid = uuid("world_uid")

    // 物理边界 (用于服务器启动时重建 BoundingBox)
    val minX = int("min_x")
    val minY = int("min_y")
    val minZ = int("min_z")
    val maxX = int("max_x")
    val maxY = int("max_y")
    val maxZ = int("max_z")

    // 进阶：你甚至可以把领地金库的余额也作为 JSON 存进来
    // val bankBalance = json<Map<String, Double>>("bank_balance")
}

// --- 表 2：领地规则表 ---
object ClaimRulesTable : Table<Nothing>("proregion_claim_rules") {
    val id = varchar("id").primaryKey() // 规则的唯一 ID
    val claimId = varchar("claim_id")   // 关联的领地 ID

    val action = varchar("action")      // 如 "BREAK", "DAMAGE"
    val state = varchar("state")        // 如 "ALLOW", "DENY" (数据库存字符串，Kotlin 层转枚举)
    val priority = int("priority")

    val scope = varchar("scope")        // "GLOBAL", "ROLE", "PLAYER"
    val scopeId = varchar("scope_id")   // null 或者具体的 RoleID/PlayerUUID

    // 终极武器：将复杂的条件 Map 直接映射为 JSON TEXT 字段
    val conditions = json<Map<String, String>>("conditions")
}