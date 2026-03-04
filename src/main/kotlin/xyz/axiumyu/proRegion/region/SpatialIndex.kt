package xyz.axiumyu.proRegion.region

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap
import org.bukkit.Location
import xyz.axiumyu.proRegion.Claim
import java.util.UUID
import kotlin.math.floor

/**
 * 空间索引引擎：掌控全服领地的物理位置
 */
object SpatialIndex {

    // 结构：World UUID -> (Chunk Key -> 这个区块内涉及的所有领地列表)
    // 使用 FastUtil 的 Long2ObjectMap 消除 Long 对象的内存装箱开销
    private val worldIndexes = mutableMapOf<UUID, Long2ObjectOpenHashMap<MutableList<Claim>>>()

    /**
     * 将一个领地“挂载”到空间网格上 (只在创建领地或服务器启动时调用)
     */
    fun registerClaim(claim: Claim) {
        val chunkMap = worldIndexes.computeIfAbsent(claim.worldUID) { Long2ObjectOpenHashMap() }

        // 1. 计算这个领地横跨了哪些区块
        val minChunkX = floor(claim.boundingBox.minX).toInt() shr 4
        val maxChunkX = floor(claim.boundingBox.maxX).toInt() shr 4
        val minChunkZ = floor(claim.boundingBox.minZ).toInt() shr 4
        val maxChunkZ = floor(claim.boundingBox.maxZ).toInt() shr 4

        // 2. 遍历所有被该领地覆盖的区块
        for (cx in minChunkX..maxChunkX) {
            for (cz in minChunkZ..maxChunkZ) {
                // Paper API 提供的原生安全方法，直接拼合 Key，不加载区块
                val chunkKey = org.bukkit.Chunk.getChunkKey(cx, cz)

                // 将领地扔进该区块的候选列表中
                val claimsInChunk = chunkMap.computeIfAbsent(chunkKey) { ArrayList() }
                if (!claimsInChunk.contains(claim)) {
                    claimsInChunk.add(claim)
                }
            }
        }
    }

    /**
     * O(1) 极速查询：找出某个坐标所属的领地 (事件监听器中的热路径)
     */
    fun getClaimAt(location: Location): Claim? {
        val chunkMap = worldIndexes[location.world.uid] ?: return null

        // 1. O(1) 数学运算：算出当前坐标的 Chunk Key
        val cx = location.blockX shr 4
        val cz = location.blockZ shr 4
        val chunkKey = org.bukkit.Chunk.getChunkKey(cx, cz)

        // 2. O(1) 哈希查询：直接拿出这个区块挂载的所有领地
        val candidates = chunkMap.get(chunkKey) ?: return null

        // 3. O(1) 精确匹配：因为一个区块里通常只有 1~2 个领地，
        // 这里的遍历开销微乎其微，直接进行精确的边界检测。
        // 如果有子领地（Subzones），优先返回体积最小/优先级最高的那个即可。
        return candidates.firstOrNull { it.contains(location) }
    }

    /**
     * 删除领地时的解绑操作 (反向遍历剔除)
     */
    fun unregisterClaim(claim: Claim) {
        val chunkMap = worldIndexes[claim.worldUID] ?: return
        val minChunkX = floor(claim.boundingBox.minX).toInt() shr 4
        val maxChunkX = floor(claim.boundingBox.maxX).toInt() shr 4
        val minChunkZ = floor(claim.boundingBox.minZ).toInt() shr 4
        val maxChunkZ = floor(claim.boundingBox.maxZ).toInt() shr 4

        for (cx in minChunkX..maxChunkX) {
            for (cz in minChunkZ..maxChunkZ) {
                val chunkKey = org.bukkit.Chunk.getChunkKey(cx, cz)
                chunkMap.get(chunkKey)?.remove(claim)
                // 内存清理：如果这个区块没领地了，把 List 删掉
                if (chunkMap.get(chunkKey)?.isEmpty() == true) {
                    chunkMap.remove(chunkKey)
                }
            }
        }
    }
}