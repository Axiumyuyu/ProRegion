package xyz.axiumyu.proRegion.hook.database

import org.ktorm.schema.*
import xyz.axiumyu.proRegion.hook.database.BankData

object Regions : Table<Nothing>("regions") {
    val id = uuid("id").primaryKey()

    val name = varchar("name")

    val ownerUuid = uuid("owner_uuid")
    // 这里省略了关于领地物理坐标(AABB/Polygon)等其他字段，专注于权限关联

    val worldUid = uuid("world_uid")
    // 物理边界 (用于服务器启动时重建 BoundingBox)
    val minX = int("min_x")
    val minY = int("min_y")
    val minZ = int("min_z")
    val maxX = int("max_x")
    val maxY = int("max_y")
    val maxZ = int("max_z")

    // --- 新增业务字段 ---
    // 传送点 (使用原生 float 存储 Yaw/Pitch)
    val tpX = double("tp_x")
    val tpY = double("tp_y")
    val tpZ = double("tp_z")
    val tpYaw = float("tp_yaw")
    val tpPitch = float("tp_pitch")

    // 租期 (Long 类型的时间戳，0 代表永久)
    val leaseExpire = long("lease_expire")

    // 银行与消息 (利用自定义 JSON SqlType)
    val bankData = json<BankData>("bank_data")
    val customMessages = json<Map<String, String>>("custom_messages")

    val state = varchar("state")
}

object RuleSets : Table<Nothing>("rule_sets") {
    val id = uuid("id").primaryKey()

    val name = varchar("name")

    // 是否为全局规则集。如果为 true，下面的 regionId 必须为 null。
    val isGlobal = boolean("is_global")

    // 绑定的领地。如果为全局规则集则为 null；如果是领地规则集，级联随领地删除。
    val regionId = uuid("region_id")

    // GUI 和聊天框展示用的富文本名称 (MiniMessage)
    val displayName = varchar("display_name") // 例如: "<green><b>建筑师</b></green>"

    // GUI 面板中显示的物品图标 (Material 名字)
    val iconMaterial = varchar("icon_material")
}

object Rules : Table<Nothing>("rules") {
    val id = uuid("id").primaryKey()

    // 所属规则集。如果为 null，说明这是一条“独立规则”。
    val ruleSetId = uuid("rule_set_id")

    // 所属领地。仅当 ruleSetId 为 null（即独立规则）时，此字段才不为 null，用于绑定独立规则与领地的生命周期。
    val regionId = uuid("region_id")

    val metaAction = varchar("meta_action") // 例如 "BLOCK", "MOVE"

    // 动态上下文，存储为 JSON 字符串。在读取时由你的 SchemaDefinition 进行反序列化和校验。
    val conditions = json<Map<String, String>>("conditions")

    val result = varchar("result") // "ALLOW", "DENY", "INHERIT"
    val priority = int("priority") // 优先级，[100,999] 或极值
}

object Grants : Table<Nothing>("grants") {
    val id = uuid("id").primaryKey()

    // 权限的承受者
    val playerUuid = uuid("player_uuid")

    // 授予生效的领地范围（绝对必要，因为即使是全局规则集，也是在特定领地内授予给玩家的）
    val targetRegionId = uuid("target_region_id")

    // 授予的具体对象：规则集 或 独立规则。这两者在同一行记录中必须且只能有一个为非 null。
    val ruleSetId = uuid("rule_set_id")
    val standaloneRuleId = uuid("standalone_rule_id")

    // 核心字段：授予时间戳。用于在同优先级、同特异性冲突时，执行“最新授予优先”的裁决。
    val grantedAt = long("granted_at")
}
