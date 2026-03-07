package xyz.axiumyu.proRegion.command

import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import io.papermc.paper.command.brigadier.CommandSourceStack
import io.papermc.paper.command.brigadier.Commands
import io.papermc.paper.command.brigadier.argument.ArgumentTypes
import net.kyori.adventure.text.minimessage.MiniMessage
import org.bukkit.NamespacedKey
import org.bukkit.entity.Player
import org.bukkit.persistence.PersistentDataType
import xyz.axiumyu.proRegion.ProRegion.Companion.mm
import xyz.axiumyu.proRegion.ProRegion.Companion.plugin
import xyz.axiumyu.proRegion.Util.chooseSelectedEntity
import xyz.axiumyu.proRegion.Util.error
import xyz.axiumyu.proRegion.Util.node
import xyz.axiumyu.proRegion.Util.suggestAll
import xyz.axiumyu.proRegion.hook.EconomyHook
import xyz.axiumyu.proRegion.hook.database.DatabaseLoader
import xyz.axiumyu.proRegion.hook.database.RegionCacheManager
import xyz.axiumyu.proRegion.region.SpatialIndex
import xyz.axiumyu.proRegion.registry.constant.RegionState
import java.util.UUID

// 经济配置常量 (未来可移入 Config)
private const val PRICE_PER_BLOCK_PER_DAY = 0.05
private const val BUY_MULTIPLIER_DAYS = 5 // 购买领地需要支付相当于 5 天租金的买断费

// ==========================================
// 极简的原生交易会话管理器 (利用 PDC 存储双边状态)
// ==========================================
data class TradeSession(val regionId: String, val partnerId: String, val type: String, val expire: Long)

object TradeSessionManager {
    private val KEY_REGION = NamespacedKey("pr", "trade_region")
    private val KEY_PARTNER = NamespacedKey("pr", "trade_partner")
    private val KEY_TYPE = NamespacedKey("pr", "trade_type") // "BUYER", "SELLER", "TRANSFER_SENDER", "TRANSFER_RECEIVER"
    private val KEY_EXPIRE = NamespacedKey("pr", "trade_expire")

    fun createSession(initiator: Player, receiver: Player, regionId: UUID, initiatorType: String, receiverType: String) {
        val expire = System.currentTimeMillis() + 60_000L // 60秒双向握手有效期

        // 写入发起方 PDC
        initiator.persistentDataContainer.set(KEY_REGION, PersistentDataType.STRING, regionId.toString())
        initiator.persistentDataContainer.set(KEY_PARTNER, PersistentDataType.STRING, receiver.uniqueId.toString())
        initiator.persistentDataContainer.set(KEY_TYPE, PersistentDataType.STRING, initiatorType)
        initiator.persistentDataContainer.set(KEY_EXPIRE, PersistentDataType.LONG, expire)

        // 写入接收方 PDC
        receiver.persistentDataContainer.set(KEY_REGION, PersistentDataType.STRING, regionId.toString())
        receiver.persistentDataContainer.set(KEY_PARTNER, PersistentDataType.STRING, initiator.uniqueId.toString())
        receiver.persistentDataContainer.set(KEY_TYPE, PersistentDataType.STRING, receiverType)
        receiver.persistentDataContainer.set(KEY_EXPIRE, PersistentDataType.LONG, expire)
    }

    fun getSession(player: Player): TradeSession? {
        val pdc = player.persistentDataContainer
        val expire = pdc.get(KEY_EXPIRE, PersistentDataType.LONG) ?: return null

        // 惰性过期清理
        if (System.currentTimeMillis() > expire) {
            clearSession(player)
            return null
        }

        val regionId = pdc.get(KEY_REGION, PersistentDataType.STRING) ?: return null
        val partnerId = pdc.get(KEY_PARTNER, PersistentDataType.STRING) ?: return null
        val type = pdc.get(KEY_TYPE, PersistentDataType.STRING) ?: return null

        return TradeSession(regionId, partnerId, type, expire)
    }

    fun clearSession(player: Player) {
        val pdc = player.persistentDataContainer
        pdc.remove(KEY_REGION)
        pdc.remove(KEY_PARTNER)
        pdc.remove(KEY_TYPE)
        pdc.remove(KEY_EXPIRE)
    }
}

/**
 * 领地交易管理分支: /pr trade <sell|unsell|buy|transfer|list|accept> [args]
 */
fun buildTradeCommand(): LiteralArgumentBuilder<CommandSourceStack> {
    val tradeNode = node("trade")

    // --- 子命令: sell (上架出售 / 接受购买请求) ---
    val sellLogic = executes@{ context: com.mojang.brigadier.context.CommandContext<CommandSourceStack>, isConfirm: Boolean ->
        val player = context.source.sender as Player

        // 1. 如果带有 confirm，优先检查是否是接收购买请求的握手
        if (isConfirm) {
            val session = TradeSessionManager.getSession(player)
            if (session != null && session.type == "SELLER") {
                val buyer = org.bukkit.Bukkit.getPlayer(UUID.fromString(session.partnerId))
                if (buyer == null) {
                    TradeSessionManager.clearSession(player)
                    return@executes error(context, "买家已离线，交易自动取消！")
                }

                val region = RegionCacheManager.regions[UUID.fromString(session.regionId)]
                    ?: return@executes error(context, "目标领地已不存在！")

                val price = region.boundingBox.volume * PRICE_PER_BLOCK_PER_DAY * BUY_MULTIPLIER_DAYS

                // 终极经济结算 (由所有者确认时扣除买家资金)
                if (!EconomyHook.withdraw(buyer.uniqueId, price)) {
                    buyer.sendMessage(mm.deserialize("<red>交易失败：你的余额已不足以支付 <yellow>$price</yellow> 金币。</red>"))
                    TradeSessionManager.clearSession(player)
                    TradeSessionManager.clearSession(buyer)
                    return@executes error(context, "交易失败：买家余额不足！")
                }

                EconomyHook.deposit(player.uniqueId, price)

                // 产权割接
                region.ownerUuid = buyer.uniqueId
                region.state = RegionState.NORMAL

                org.bukkit.Bukkit.getAsyncScheduler().runNow(plugin) { _ ->
                    DatabaseLoader.updateRegionOwnerAndState(region.id, region.ownerUuid, region.state)
                }

                TradeSessionManager.clearSession(player)
                TradeSessionManager.clearSession(buyer)

                player.sendMessage(mm.deserialize("<green>交易成功！已将领地 <white>${region.name}</white> 卖给 <white>${buyer.name}</white>，入账 <gold>$price</gold> 金币。</green>"))
                buyer.sendMessage(mm.deserialize("<green>交易完成！原主人已确认，你现在是领地 <white>${region.name}</white> 的新主人了！</green>"))
                return@executes 1
            }
        }

        // 2. 否则，执行常规的上架逻辑
        val region = SpatialIndex.getRegionAt(player.location)
            ?: return@executes error(context, "你必须站在自己的领地内才能将其上架出售！")

        if (region.ownerUuid != player.uniqueId && !player.hasPermission("pr.admin")) {
            return@executes error(context, "只有领地所有者才能出售领地！")
        }

        if (region.state != RegionState.NORMAL) {
            return@executes error(context, "操作失败：领地必须处于 NORMAL 状态才能上架，当前状态: ${region.state.name}。")
        }

        val buyoutPrice = region.boundingBox.volume * PRICE_PER_BLOCK_PER_DAY * BUY_MULTIPLIER_DAYS
        region.state = RegionState.ON_SALE

        org.bukkit.Bukkit.getAsyncScheduler().runNow(plugin) { _ ->
            DatabaseLoader.updateRegionState(region.id, region.state)
        }

        player.sendMessage(mm.deserialize("<green>领地 <white>${region.name}</white> 已成功挂牌出售！</green>"))
        player.sendMessage(mm.deserialize("<gray>系统统一买断价为: <yellow>$buyoutPrice</yellow> 金币</gray>"))
        1
    }

    val sellNode = node("sell")
        .executes { sellLogic(it, false) }
        .then(node("confirm").executes { sellLogic(it, true) })

    // --- 子命令: unsell (下架) ---
    val unsellNode = node("unsell").executes { context ->
        val player = context.source.sender as Player
        val region = SpatialIndex.getRegionAt(player.location) ?: return@executes error(context, "你必须站在领地内才能操作！")

        if (region.ownerUuid != player.uniqueId && !player.hasPermission("pr.admin")) return@executes error(context, "只有领地所有者才能下架领地！")
        if (region.state != RegionState.ON_SALE) return@executes error(context, "该领地目前并未在出售中！")

        region.state = RegionState.NORMAL
        org.bukkit.Bukkit.getAsyncScheduler().runNow(plugin) { _ -> DatabaseLoader.updateRegionState(region.id, region.state) }
        player.sendMessage(mm.deserialize("<green>领地 <white>${region.name}</white> 已成功下架。</green>"))
        1
    }

    // --- 子命令: list ---
    val listNode = node("list").executes { context ->
        val player = context.source.sender as Player
        val onSaleRegions = RegionCacheManager.regions.values.filter { it.state == RegionState.ON_SALE }.sortedBy { it.name }

        if (onSaleRegions.isEmpty()) {
            player.sendMessage(mm.deserialize("<gray>目前全服没有任何正在出售的领地。</gray>"))
            return@executes 1
        }

        player.sendMessage(mm.deserialize("<green>=== 正在出售的领地列表 ===</green>"))
        for (region in onSaleRegions) {
            val price = region.boundingBox.volume * PRICE_PER_BLOCK_PER_DAY * BUY_MULTIPLIER_DAYS
            val prefix = if (region.name.contains(".")) "<gray>[子领地]</gray> " else "<yellow>[独立领地]</yellow> "
            player.sendMessage(mm.deserialize("$prefix<white><b>${region.name}</b></white> <gray>售价:</gray> <gold>$price</gold> <click:suggest_command:'/pr trade buy ${region.name} '><hover:show_text:'点击准备购买'><aqua>[发起购买]</aqua></hover></click>"))
        }
        1
    }

    // --- 子命令: buy <name> [confirm] (发起购买请求) ---
    val buyLogic = executes@{ context: com.mojang.brigadier.context.CommandContext<CommandSourceStack>, isConfirm: Boolean ->
        val player = context.source.sender as Player
        val targetName = StringArgumentType.getString(context, "regionName")

        val targetRegion = RegionCacheManager.regions.values.find { it.name.equals(targetName, ignoreCase = true) }
            ?: return@executes error(context, "找不到名为 <yellow>$targetName</yellow> 的领地！")

        if (targetRegion.state != RegionState.ON_SALE) return@executes error(context, "这块领地目前并未出售！")
        if (targetRegion.ownerUuid == player.uniqueId) return@executes error(context, "你不能购买自己的领地！")

        val price = targetRegion.boundingBox.volume * PRICE_PER_BLOCK_PER_DAY * BUY_MULTIPLIER_DAYS

        if (!isConfirm) {
            player.sendMessage(mm.deserialize("<yellow>发起购买 <white>${targetRegion.name}</white> 的请求，将冻结 <gold>$price</gold> 金币。</yellow>"))
            player.sendMessage(mm.deserialize("<yellow>确认请点击或输入：</yellow> <click:run_command:'/pr trade buy ${targetRegion.name} confirm'><hover:show_text:'发送购买请求'><green><b>[发送请求]</b></green></hover></click>"))
            return@executes 1
        }

        val owner = org.bukkit.Bukkit.getPlayer(targetRegion.ownerUuid) ?: return@executes error(
            context,
            "领地原主人目前不在线，无法当面完成交易握手！请等对方上线后再试。"
        )

        // 创建双向握手 Session
        TradeSessionManager.createSession(player, owner, targetRegion.id, "BUYER", "SELLER")

        player.sendMessage(mm.deserialize("<green>购买请求已发送！正在等待原主人确认...</green>"))
        owner.sendMessage(mm.deserialize("<yellow>玩家 <white>${player.name}</white> 请求以 <gold>$price</gold> 金币购买你的领地 <white>${targetRegion.name}</white>！</yellow>"))
        owner.sendMessage(mm.deserialize("<yellow>请在 60 秒内输入 <click:run_command:'/pr trade sell confirm'><hover:show_text:'点击收款并交割领地'><green><b>[确认出售]</b></green></hover></click> 来完成交易。</yellow>"))
        1
    }

    val buyNode = node("buy").then(
        Commands.argument("regionName", StringArgumentType.word())
            .suggests { _, builder ->
                builder.suggestAll(RegionCacheManager.regions.values.filter { it.state == RegionState.ON_SALE }.map { it.name })
                builder.buildFuture()
            }
            .executes { buyLogic(it, false) }
            .then(node("confirm").executes { buyLogic(it, true) })
    )

    // --- 子命令: transfer <player> [confirm] (发起无偿转让请求) ---
    val transferLogic = executes@{ context: com.mojang.brigadier.context.CommandContext<CommandSourceStack>, isConfirm: Boolean ->
        val player = context.source.sender as Player
        val target = runCatching { chooseSelectedEntity(context, "targetPlayer") as? Player }.getOrNull()
            ?: return@executes error(context, "找不到目标玩家。")

        val region = SpatialIndex.getRegionAt(player.location) ?: return@executes error(context, "你必须站在需要转移的领地内！")

        if (region.ownerUuid != player.uniqueId && !player.hasPermission("pr.admin")) return@executes error(context, "只有领地所有者才能进行转移！")
        if (target.uniqueId == player.uniqueId) return@executes error(context, "你不能将领地转移给自己！")

        if (!isConfirm) {
            player.sendMessage(mm.deserialize("<yellow>即将把领地 <white>${region.name}</white> 无偿转让给玩家 <white>${target.name}</white>。</yellow>"))
            player.sendMessage(mm.deserialize("<red>警告：此操作不可逆，对方接收后你将失去对该领地的所有控制权！</red>"))
            player.sendMessage(mm.deserialize("<yellow>确认请点击或输入：</yellow> <click:run_command:'/pr trade transfer ${target.name} confirm'><hover:show_text:'发送转让请求'><green><b>[发送请求]</b></green></hover></click>"))
            return@executes 1
        }

        // 创建双向握手 Session
        TradeSessionManager.createSession(player, target, region.id, "TRANSFER_SENDER", "TRANSFER_RECEIVER")

        player.sendMessage(mm.deserialize("<green>转让请求已发送！正在等待对方确认接收...</green>"))
        target.sendMessage(mm.deserialize("<yellow>玩家 <white>${player.name}</white> 想把领地 <white>${region.name}</white> 无偿转让给你！</yellow>"))
        target.sendMessage(mm.deserialize("<yellow>请在 60 秒内输入 <click:run_command:'/pr trade accept'><hover:show_text:'点击接收领地'><green><b>[接收转让]</b></green></hover></click> 来接收。</yellow>"))
        1
    }

    val transferNode = node("transfer").then(
        Commands.argument("targetPlayer", ArgumentTypes.player())
            .executes { transferLogic(it, false) }
            .then(node("confirm").executes { transferLogic(it, true) })
    )

    // --- 新增子命令: accept (接收无偿转让) ---
    val acceptNode = node("accept").executes { context ->
        val player = context.source.sender as Player
        val session = TradeSessionManager.getSession(player)

        if (session == null || session.type != "TRANSFER_RECEIVER") {
            return@executes error(context, "你当前没有任何待处理的领地接收请求！")
        }

        val sender = org.bukkit.Bukkit.getPlayer(UUID.fromString(session.partnerId))
        if (sender == null) {
            TradeSessionManager.clearSession(player)
            return@executes error(context, "发起转让的玩家已离线，交割取消！")
        }

        val region = RegionCacheManager.regions[UUID.fromString(session.regionId)]
            ?: return@executes error(context, "目标领地已不存在！")

        // 执行无偿产权割接
        region.ownerUuid = player.uniqueId
        if (region.state == RegionState.ON_SALE) {
            region.state = RegionState.NORMAL // 转交后自动下架
        }

        org.bukkit.Bukkit.getAsyncScheduler().runNow(plugin) { _ ->
            DatabaseLoader.updateRegionOwnerAndState(region.id, region.ownerUuid, region.state)
        }

        TradeSessionManager.clearSession(player)
        TradeSessionManager.clearSession(sender)

        player.sendMessage(mm.deserialize("<green>接收成功！你现在是领地 <white>${region.name}</white> 的主人了。</green>"))
        sender.sendMessage(mm.deserialize("<green>对方已确认！领地 <white>${region.name}</white> 的产权已成功移交。</green>"))
        1
    }

    tradeNode.then(sellNode)
    tradeNode.then(unsellNode)
    tradeNode.then(listNode)
    tradeNode.then(buyNode)
    tradeNode.then(transferNode)
    tradeNode.then(acceptNode) // 挂载 accept

    return tradeNode
}