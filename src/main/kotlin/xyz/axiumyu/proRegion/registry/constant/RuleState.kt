package xyz.axiumyu.proRegion.registry.constant

/* /proregion BLOCK ALLOW
 * /proregion INTERACT DENY
 * /proregion DAMAGE INHERIT(相当于从规则集中移除)
 * ...
 */
enum class RuleState {
    ALLOW, // 允许事件发生
    DENY, // 拒绝事件发生
    INHERIT // 默认行为或交由其他插件处理
}