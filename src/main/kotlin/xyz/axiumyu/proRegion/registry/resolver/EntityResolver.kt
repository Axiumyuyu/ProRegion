package xyz.axiumyu.proRegion.registry.resolver

import org.bukkit.Registry

// 3. 针对实体的解析器 (包含你构想的泛型集合)
object EntityResolver : ValueResolver {

    private val exactEntities = Registry.ENTITY_TYPE.map { it.key().value().uppercase() }
    // 引入宏观分类标签
    private val categories = listOf("#HOSTILE", "#PASSIVE", "#PROJECTILE", "#ANY")

    override fun validate(input: String): Boolean {
        return categories.contains(input.uppercase()) || exactEntities.contains(input.uppercase())
    }

    override fun suggest(): List<String> = categories + exactEntities
}