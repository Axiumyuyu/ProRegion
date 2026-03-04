package xyz.axiumyu.proRegion.registry

import xyz.axiumyu.proRegion.registry.resolver.ValueResolver

data class SchemaDefinition(
    // 键名 -> 对应的类型解析器
    val required: Map<String, ValueResolver>,
    val optional: Map<String, ValueResolver>
) {
    // 一键验证整个参数 Map 的合法性与值的正确性！
    fun validateAll(inputs: Map<String, String>): Result<Unit> {
        // 1. 检查必选键是否都在
        val missing = required.keys - inputs.keys
        if (missing.isNotEmpty()) return Result.failure(IllegalArgumentException("缺少必选参数: $missing"))

        // 2. 检查所有的键和值是否合法
        val allResolvers = required + optional
        for ((key, value) in inputs) {
            val resolver = allResolvers[key]
                ?: return Result.failure(IllegalArgumentException("不支持的参数键: $key"))

            if (!resolver.validate(value)) {
                return Result.failure(IllegalArgumentException("参数 $key 的值 '$value' 不合法！"))
            }
        }
        return Result.success(Unit)
    }
}