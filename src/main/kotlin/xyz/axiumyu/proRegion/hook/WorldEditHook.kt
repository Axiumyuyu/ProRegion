package xyz.axiumyu.proRegion.hook

import com.sk89q.worldedit.IncompleteRegionException
import com.sk89q.worldedit.WorldEdit
import com.sk89q.worldedit.bukkit.BukkitAdapter
import com.sk89q.worldedit.regions.CuboidRegion
import org.bukkit.entity.Player
import org.bukkit.util.BoundingBox

object WorldEditHook {

    /**
     * 获取玩家当前的 WE 选区，并直接转化为原生的 BoundingBox。
     * 巧妙利用 Kotlin 的 Result 封装，避免抛出恶心的异常污染主逻辑。
     */
    fun getPlayerSelection(player: Player): Result<BoundingBox> {
        return try {
            // 1. 将 Bukkit Player 适配为 WE 的 LocalPlayer
            val wePlayer = BukkitAdapter.adapt(player)
            val weWorld = BukkitAdapter.adapt(player.world)

            // 2. 获取玩家的 Session 和选区
            val session = WorldEdit.getInstance().sessionManager.get(wePlayer)
            val region = session.getSelection(weWorld)

            // 3. 我们目前只支持长方体选区 (CuboidRegion)，拒绝多边形或球体选区以保证性能
            if (region !is CuboidRegion) {
                return Result.failure(IllegalArgumentException("请使用木斧创建一个规则的长方体选区！"))
            }

            // 4. 将 WE 的 BlockVector3 转换为 Bukkit 的 Location，并生成 BoundingBox
            // 注意：BoundingBox.of(loc1, loc2) 会自动处理 min/max 并将 max 边界 +1.0
            val minLoc = BukkitAdapter.adapt(player.world, region.minimumPoint)
            val maxLoc = BukkitAdapter.adapt(player.world, region.maximumPoint)

            val box = BoundingBox.of(minLoc, maxLoc)
            Result.success(box)

        } catch (e: IncompleteRegionException) {
            // 玩家只点了一个点，或者还没选区
            Result.failure(IllegalStateException("你的选区不完整！请使用木斧分别左键和右键选择两个对角点。"))
        } catch (e: Exception) {
            Result.failure(RuntimeException("获取选区时发生未知错误，请检查 WorldEdit 状态。"))
        }
    }
}