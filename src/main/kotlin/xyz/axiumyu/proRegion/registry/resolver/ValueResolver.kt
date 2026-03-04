package xyz.axiumyu.proRegion.registry.resolver

// 1. 核心解析器接口：同时负责验证和补全
interface ValueResolver {
    // 验证用户输入的字符串是否合法
    fun validate(input: String): Boolean

    // 为玩家提供 Tab 补全列表
    fun suggest(): List<String>
}