package xyz.axiumyu.proRegion.registry.constant

/**
 * 领地当前的运行状态
 */
enum class RegionState {
    NORMAL,  // 正常运行
    FROZEN,  // 被管理员冻结 (所有规则失效或处于封禁状态)
    ON_SALE  // 正在出售 (可能限制内部破坏行为)
}