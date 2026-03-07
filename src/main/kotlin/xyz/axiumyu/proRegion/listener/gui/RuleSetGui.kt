package xyz.axiumyu.proRegion.listener.gui

import io.papermc.paper.event.player.AsyncChatEvent
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.minimessage.MiniMessage
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.inventory.ItemStack
import xyz.axiumyu.proRegion.ProRegion.Companion.mm
import xyz.axiumyu.proRegion.ProRegion.Companion.plugin
import xyz.axiumyu.proRegion.Util.toPlainText
import xyz.axiumyu.proRegion.hook.database.DatabaseLoader
import xyz.axiumyu.proRegion.hook.database.RegionCacheManager
import xyz.axiumyu.proRegion.region.SpatialIndex
import xyz.axiumyu.proRegion.registry.data.Region
import xyz.axiumyu.proRegion.registry.data.RuleSet
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * 极简、原生的规则集 GUI 交互引擎
 */
object RuleSetGui : Listener {


    // 用于标识 GUI 类型的标题，防止误判普通箱子
    private const val TITLE_LIST = "领地规则集列表"
    private const val TITLE_EDITOR = "编辑规则集: "

    // ==========================================
    // 聊天框输入拦截系统
    // ==========================================

    // 记录正在等待输入的玩家 UUID 及其回调函数
    private val activeChatPrompts = ConcurrentHashMap<UUID, (String) -> Unit>()

    /**
     * 发起一个聊天输入请求
     */
    fun promptChatInput(player: Player, promptMessage: String, callback: (String) -> Unit) {
        player.closeInventory()
        player.sendMessage(mm.deserialize("<gold>$promptMessage</gold> <gray>(输入 'cancel' 取消)</gray>"))
        activeChatPrompts[player.uniqueId] = callback
    }

    @EventHandler
    fun onPlayerChat(event: AsyncChatEvent) {
        val player = event.player
        val callback = activeChatPrompts[player.uniqueId] ?: return

        // 拦截并取消原生的聊天发送
        event.isCancelled = true
        val input = event.message().toPlainText() // 使用你之前定义的工具方法

        // 在主线程处理回调 (必须切回主线程，因为可能涉及到打开 GUI 或操作内存树)
        Bukkit.getScheduler().runTask(plugin, Runnable {
            activeChatPrompts.remove(player.uniqueId)

            if (input.equals("cancel", ignoreCase = true)) {
                player.sendMessage(mm.deserialize("<gray>已取消输入。</gray>"))
            } else {
                callback(input)
            }
        })
    }

    // ==========================================
    // GUI 渲染逻辑
    // ==========================================

    /**
     * 打开规则集列表主面板
     */
    fun openMainList(player: Player, currentRegion: Region, showAllOwned: Boolean) {
        val inv = Bukkit.createInventory(null, 54, Component.text(TITLE_LIST))

        // 1. 顶部控制栏：切换视图按钮
        val toggleItem = ItemStack(if (showAllOwned) Material.ENDER_EYE else Material.ENDER_PEARL)
        toggleItem.editMeta { meta ->
            meta.displayName(mm.deserialize(if (showAllOwned) "<yellow>▶ 正在显示: 你拥有的所有规则集</yellow>" else "<yellow>▶ 正在显示: 当前领地的规则集</yellow>"))
            meta.lore(listOf(mm.deserialize("<gray>点击切换视图</gray>")))
        }
        inv.setItem(4, toggleItem)

        // 2. 渲染规则集列表
        var slot = 9
        val targetRuleSets = if (showAllOwned) {
            // 遍历所有该玩家作为 Owner 的领地，收集规则集
            RegionCacheManager.regions.values
                .filter { it.ownerUuid == player.uniqueId }
                .flatMap { RegionCacheManager.localRuleSets[it.id]?.values ?: emptyList() }
        } else {
            RegionCacheManager.localRuleSets[currentRegion.id]?.values?.toList() ?: emptyList()
        }

        for (ruleSet in targetRuleSets) {
            if (slot >= 53) break // 满页保护，可扩展翻页逻辑

            val mat = ruleSet.iconMaterial
            val item = ItemStack(mat)
            item.editMeta { meta ->
                meta.displayName(mm.deserialize("<white><b>${ruleSet.name}</b></white>"))
                meta.lore(listOf(
                    mm.deserialize("<gray>显示名称: </gray>${ruleSet.displayName}"),
                    mm.deserialize("<gray>内部标识: ${ruleSet.name}</gray>"),
                    Component.empty(),
                    mm.deserialize("<yellow>左键点击以编辑详细属性</yellow>")
                ))
            }
            inv.setItem(slot++, item)
        }

        player.openInventory(inv)
    }

    /**
     * 打开单个规则集的属性编辑器
     */
    fun openEditor(player: Player, ruleSet: RuleSet, currentRegion: Region) {
        val inv = Bukkit.createInventory(null, 27, Component.text("$TITLE_EDITOR${ruleSet.name}"))

        // 编辑显示名 (MiniMessage)
        val nameItem = ItemStack(Material.NAME_TAG)
        nameItem.editMeta { meta ->
            meta.displayName(mm.deserialize("<green>修改显示名称</green>"))
            meta.lore(listOf(
                mm.deserialize("<gray>当前: </gray>${ruleSet.displayName}"),
                mm.deserialize("<yellow>支持 MiniMessage 富文本格式</yellow>")
            ))
        }
        inv.setItem(11, nameItem)

        // 编辑内部标识名
        val idItem = ItemStack(Material.WRITABLE_BOOK)
        idItem.editMeta { meta ->
            meta.displayName(mm.deserialize("<aqua>修改内部标识名称</aqua>"))
            meta.lore(listOf(
                mm.deserialize("<gray>当前: ${ruleSet.name}</gray>"),
                mm.deserialize("<red>警告: 修改后命令中的调用名称将改变</red>")
            ))
        }
        inv.setItem(13, idItem)

        // 编辑图标 (手持物品替换)
        val currentIconMat = ruleSet.iconMaterial
        val iconItem = ItemStack(currentIconMat)
        iconItem.editMeta { meta ->
            meta.displayName(mm.deserialize("<light_purple>修改面板图标</light_purple>"))
            meta.lore(listOf(
                mm.deserialize("<yellow>请将想要的物品拿在主手上</yellow>"),
                mm.deserialize("<yellow>然后点击此按钮</yellow>")
            ))
        }
        inv.setItem(15, iconItem)

        // 返回按钮
        val backItem = ItemStack(Material.BARRIER)
        backItem.editMeta { it.displayName(mm.deserialize("<red>返回列表</red>")) }
        inv.setItem(26, backItem)

        player.openInventory(inv)
    }

    // ==========================================
    // 点击事件分发
    // ==========================================

    @EventHandler
    fun onInventoryClick(event: InventoryClickEvent) {
        val title = event.view.title()
        val plainTitle = title.toPlainText() // 转为纯文本用于判断

        // 仅处理我们自定义的菜单
        if (!plainTitle.startsWith("领地规则集") && !plainTitle.startsWith("编辑规则集")) return

        event.isCancelled = true // 防止物品被拿走
        val player = event.whoClicked as? Player ?: return
        val clickedItem = event.currentItem ?: return

        // 提取当前的 Region 上下文
        val region = SpatialIndex.getRegionAt(player.location) ?: return

        // --- 处理主列表面板 ---
        if (plainTitle == TITLE_LIST) {
            when (event.rawSlot) {
                4 -> {
                    // 切换视图逻辑：根据当前图标判断状态
                    val isShowingAll = clickedItem.type == Material.ENDER_EYE
                    openMainList(player, region, !isShowingAll)
                }
                in 9..53 -> {
                    // 点击了某个具体的规则集
                    val clickedName = clickedItem.itemMeta?.displayName()?.toPlainText() ?: return
                    // 从内存树中反查该规则集
                    val targetRuleSet = RegionCacheManager.localRuleSets[region.id]?.values?.find { it.name == clickedName }
                    if (targetRuleSet != null) {
                        openEditor(player, targetRuleSet, region)
                    }
                }
            }
            return
        }

        // --- 处理编辑器面板 ---
        if (plainTitle.startsWith(TITLE_EDITOR)) {
            val ruleSetName = plainTitle.removePrefix(TITLE_EDITOR)
            val targetRuleSet = RegionCacheManager.localRuleSets[region.id]?.values?.find { it.name == ruleSetName } ?: return

            when (event.rawSlot) {
                11 -> {
                    // 修改显示名
                    promptChatInput(player, "请输入新的显示名称 (支持如 <green>建筑师</green>):") { input ->
                        targetRuleSet.displayName = mm.deserialize(input)
                        saveRuleSetAsync(targetRuleSet)
                        player.sendMessage(mm.deserialize("<green>显示名已更新！</green>"))
                        openEditor(player, targetRuleSet, region) // 重新打开
                    }
                }
                13 -> {
                    // 修改内部名
                    promptChatInput(player, "请输入新的内部标识名称 (仅限英文/数字):") { input ->
                        targetRuleSet.name = input // 这里建议加正则校验
                        saveRuleSetAsync(targetRuleSet)
                        player.sendMessage(mm.deserialize("<green>内部名称已更新为 <white>$input</white>！</green>"))
                        openEditor(player, targetRuleSet, region)
                    }
                }
                15 -> {
                    // 修改图标
                    val itemInHand = player.inventory.itemInMainHand
                    if (itemInHand.type.isAir) {
                        player.sendMessage(mm.deserialize("<red>你必须在主手中拿一个物品！</red>"))
                        player.closeInventory()
                        return
                    }
                    targetRuleSet.iconMaterial = itemInHand.type
                    saveRuleSetAsync(targetRuleSet)
                    player.sendMessage(mm.deserialize("<green>图标已更新为 <white>${itemInHand.type.name}</white>！</green>"))
                    openEditor(player, targetRuleSet, region) // 瞬间刷新界面
                }
                26 -> {
                    // 返回
                    openMainList(player, region, false)
                }
            }
        }
    }

    private fun saveRuleSetAsync(ruleSet: RuleSet) {
        Bukkit.getAsyncScheduler().runNow(plugin) { _ ->
            // 注意：因为是更新操作，你需要在 DatabaseLoader 中实现一个 updateRuleSet(ruleSet) 的方法
            DatabaseLoader.updateRuleSet(ruleSet)
        }
    }
}