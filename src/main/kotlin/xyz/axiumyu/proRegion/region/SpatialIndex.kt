package xyz.axiumyu.proRegion.region

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap
import org.bukkit.Location
import org.bukkit.util.BoundingBox
import xyz.axiumyu.proRegion.registry.constant.OverlapResult
import xyz.axiumyu.proRegion.registry.data.Region
import java.util.UUID
import kotlin.math.floor

/**
 * 空间索引引擎：掌控全服领地的物理位置
 */
object SpatialIndex {

    // 结构：World UUID -> (Chunk Key -> 这个区块内涉及的所有领地列表)
    // 使用 FastUtil 的 Long2ObjectMap 消除 Long 对象的内存装箱开销
    private val worldIndexes = mutableMapOf<UUID, Long2ObjectOpenHashMap<MutableList<Region>>>()

    /**
     * 将一个领地“挂载”到空间网格上 (只在创建领地或服务器启动时调用)
     */
    fun registerRegion(region: Region) {
        val chunkMap = worldIndexes.computeIfAbsent(region.worldUid) { Long2ObjectOpenHashMap() }

        // 1. 计算这个领地横跨了哪些区块
        val minChunkX = floor(region.boundingBox.minX).toInt() shr 4
        val maxChunkX = floor(region.boundingBox.maxX).toInt() shr 4
        val minChunkZ = floor(region.boundingBox.minZ).toInt() shr 4
        val maxChunkZ = floor(region.boundingBox.maxZ).toInt() shr 4

        // 2. 遍历所有被该领地覆盖的区块
        for (cx in minChunkX..maxChunkX) {
            for (cz in minChunkZ..maxChunkZ) {
                // Paper API 提供的原生安全方法，直接拼合 Key，不加载区块
                val chunkKey = org.bukkit.Chunk.getChunkKey(cx, cz)

                // 将领地扔进该区块的候选列表中
                val regionsInChunk = chunkMap.computeIfAbsent(chunkKey) { ArrayList() }
                if (!regionsInChunk.contains(region)) {
                    regionsInChunk.add(region)
                }
            }
        }
    }

    /**
     * 核心校验：检查目标包围盒是否与现有的任何领地重叠，并智能判定是否为子领地创建。
     * * @param worldUid 所在世界 UUID
     * @param boundingBox 准备创建的领地边界
     * @param creatorUuid 创建者的 UUID (用于校验子领地创建权限)
     */
    fun hasOverlap(worldUid: UUID, boundingBox: BoundingBox, creatorUuid: UUID): OverlapResult {
        val REGION_GAP = 5.0
        val chunkMap = worldIndexes[worldUid] ?: return OverlapResult(false, false, null)

        // ==========================================
        // 阶段一：包含性检测 (寻找父领地)
        // ==========================================

        // 1. 获取新领地(未膨胀)横跨的所有区块内的候选领地
        val rawMinX = boundingBox.minX.toInt() shr 4
        val rawMaxX = boundingBox.maxX.toInt() shr 4
        val rawMinZ = boundingBox.minZ.toInt() shr 4
        val rawMaxZ = boundingBox.maxZ.toInt() shr 4

        val rawCandidates = mutableSetOf<Region>()
        for (cx in rawMinX..rawMaxX) {
            for (cz in rawMinZ..rawMaxZ) {
                chunkMap[org.bukkit.Chunk.getChunkKey(cx, cz)]?.let { rawCandidates.addAll(it) }
            }
        }

        // 2. 找出完全包含该新领地的所有"祖先领地"，并选取体积最小的作为"直接父领地"
        val ancestorRegions = rawCandidates.filter { it.boundingBox.contains(boundingBox) }
        val parentRegion = ancestorRegions.minByOrNull { it.boundingBox.volume }

        var isSubzone = false
        var parentName: String? = null
        val exemptRegionIds = mutableSetOf<UUID>()

        if (parentRegion != null) {
            // 如果是在别人领地里建，且自己不是主人，视为非法重叠/侵占
            if (parentRegion.ownerUuid != creatorUuid) {
                return OverlapResult(isOverlap = true, isSubzone = false, parentName = null)
            }

            // 确认为合法的子领地创建
            isSubzone = true
            parentName = parentRegion.name // 假设 Region 实体已包含 name 属性

            // 将所有的祖先领地加入豁免名单，它们不会触发后续的碰撞/间距警报
            exemptRegionIds.addAll(ancestorRegions.map { it.id })
        }

        // ==========================================
        // 阶段二：膨胀碰撞检测 (防重叠与间距保持)
        // ==========================================

        // 1. 膨胀检测盒 (扩张检测范围)
        val checkBox = boundingBox.clone().expand(REGION_GAP)

        val minChunkX = checkBox.minX.toInt() shr 4
        val maxChunkX = checkBox.maxX.toInt() shr 4
        val minChunkZ = checkBox.minZ.toInt() shr 4
        val maxChunkZ = checkBox.maxZ.toInt() shr 4

        val checkedRegionIds = mutableSetOf<UUID>()

        for (cx in minChunkX..maxChunkX) {
            for (cz in minChunkZ..maxChunkZ) {
                val chunkKey = org.bukkit.Chunk.getChunkKey(cx, cz)
                val regionsInChunk = chunkMap[chunkKey] ?: continue

                for (region in regionsInChunk) {
                    // 如果已经校验过该领地，或者该领地是允许重叠的"祖先领地"，直接跳过
                    if (!checkedRegionIds.add(region.id) || exemptRegionIds.contains(region.id)) {
                        continue
                    }

                    // 2. 原生 AABB 重叠检测
                    // 此时触发重叠的，要么是毫无关系的外部领地，要么是父领地内部的其他兄弟子领地
                    if (region.boundingBox.overlaps(checkBox)) {
                        return OverlapResult(isOverlap = true, isSubzone = isSubzone, parentName = parentName)
                    }
                }
            }
        }

        return OverlapResult(isOverlap = false, isSubzone = isSubzone, parentName = parentName)
    }

    /**
     * O(1) 极速查询：找出某个坐标所属的领地 (事件监听器中的热路径)
     */
    fun getRegionAt(location: Location): Region? {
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
        return candidates.filter { it.contains(location) }.minByOrNull { it.boundingBox.volume  }
    }

    /**
     * 删除领地时的解绑操作 (反向遍历剔除)
     */
    fun unregisterRegion(region: Region) {
        val chunkMap = worldIndexes[region.worldUid] ?: return
        val minChunkX = floor(region.boundingBox.minX).toInt() shr 4
        val maxChunkX = floor(region.boundingBox.maxX).toInt() shr 4
        val minChunkZ = floor(region.boundingBox.minZ).toInt() shr 4
        val maxChunkZ = floor(region.boundingBox.maxZ).toInt() shr 4

        for (cx in minChunkX..maxChunkX) {
            for (cz in minChunkZ..maxChunkZ) {
                val chunkKey = org.bukkit.Chunk.getChunkKey(cx, cz)
                chunkMap.get(chunkKey)?.remove(region)
                // 内存清理：如果这个区块没领地了，把 List 删掉
                if (chunkMap.get(chunkKey)?.isEmpty() == true) {
                    chunkMap.remove(chunkKey)
                }
            }
        }
    }
}