package xyz.axiumyu.proRegion.registry.resolver

// 4. 利用泛型 + 反射打造通用的枚举解析器 (完美解决 CAUSE 和 STATE 的多变性)
class EnumResolver<T : Enum<T>>(private val enumClass: Class<T>) : ValueResolver {
    private val enumNames = enumClass.enumConstants.map { it.name.uppercase() }

    override fun validate(input: String): Boolean = enumNames.contains(input.uppercase())
    override fun suggest(): List<String> = enumNames
}