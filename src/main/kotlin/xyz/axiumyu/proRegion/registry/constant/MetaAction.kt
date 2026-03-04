package xyz.axiumyu.proRegion.registry.constant

/* /proregion BLOCK
 * /proregion ITEM
 * /proregion INTERACT
 * ...
 */
enum class MetaAction(val id: String) {
    BLOCK("block"),
    INTERACT("interact"),
    DAMAGE("attack"),
    MOVE("move"),
    ITEM("item"),

    ENTITY("entity"),

    CONTAINER("container")
}