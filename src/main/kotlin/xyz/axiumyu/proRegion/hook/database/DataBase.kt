package xyz.axiumyu.proRegion.hook.database

import kotlinx.serialization.json.Json
import org.ktorm.schema.BaseTable
import org.ktorm.schema.Column
import org.ktorm.schema.SqlType
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.Types

// 1. 定义一个通用的 JSON SqlType (魔法的核心)
// 它可以把任何被 @Serializable 注解的 Kotlin 数据类/集合，透明地转换为数据库的 TEXT
inline fun <reified T : Any> BaseTable<*>.json(name: String): Column<T> {
    return registerColumn(name, object : SqlType<T>(Types.VARCHAR, "text") {
        override fun doSetParameter(ps: PreparedStatement, index: Int, parameter: T) {
            // 写入数据库时：Kotlin 对象 -> JSON 字符串
            ps.setString(index, Json.encodeToString(parameter))
        }

        override fun doGetResult(rs: ResultSet, index: Int): T? {
            // 从数据库读取时：JSON 字符串 -> Kotlin 对象
            val jsonString = rs.getString(index)
            return if (jsonString.isNullOrBlank()) null else Json.decodeFromString<T>(jsonString)
        }
    })
}