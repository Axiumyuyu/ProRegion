package xyz.axiumyu.proRegion.registry.constant

/* /proregion scope=GLOBAL (此时忽略scopeId的值)
 * /proregion scope=ROLE scopeId=visitor
 * /proregion scope=PLAYER scopeId=Axium_yu
 * ...
 */
enum class TargetScope {
    GLOBAL, // 全局生效或者对于非玩家生效
    ROLE, // 对于特定的角色生效
    PLAYER // 对于特定玩家生效
}