package xyz.axiumyu.proRegion.registry.constant

/**
 * 领地创建时的空间校验结果
 */
data class OverlapResult(
    val isOverlap: Boolean,
    val isSubzone: Boolean,
    val parentName: String?
)