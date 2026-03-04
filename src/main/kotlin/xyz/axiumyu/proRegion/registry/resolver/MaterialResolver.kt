package xyz.axiumyu.proRegion.registry.resolver

import org.bukkit.Registry

// 2. 针对方块/物品的解析器 (支持你说的 * 通配符)
object MaterialResolver : ValueResolver {
    // 缓存所有合法名称，避免频繁遍历 Registry
    private val materials = Registry.MATERIAL.map { it.key().value().uppercase() }

    override fun validate(input: String): Boolean {
        if (input == "*") return true
        if (input.startsWith("*") || input.endsWith("*")) return true // 允许通配符验证
        return materials.contains(input.uppercase())
    }

    override fun suggest(): List<String> = materials + "*"
}