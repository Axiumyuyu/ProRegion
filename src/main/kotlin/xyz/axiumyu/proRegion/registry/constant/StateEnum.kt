package xyz.axiumyu.proRegion.registry.constant

// State
enum class BreakPlaceState { BREAK, PLACE }

enum class InteractState { LEFT_CLICK, RIGHT_CLICK, PHYSICAL }
enum class ItemActionState { DROP, PICKUP }

enum class EntityState { SPAWN, DESPAWN }

enum class MoveState { IN, OUT, MOVE }

// Cause
enum class BlockChangeCause { EXPLODE, FLUID, NATURAL, PISTON, DISPENSER }