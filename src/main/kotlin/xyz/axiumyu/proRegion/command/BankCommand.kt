package xyz.axiumyu.proRegion.command

import com.mojang.brigadier.Command
import com.mojang.brigadier.arguments.DoubleArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import io.papermc.paper.command.brigadier.CommandSourceStack
import io.papermc.paper.command.brigadier.Commands
import io.papermc.paper.command.brigadier.argument.ArgumentTypes
import io.papermc.paper.command.brigadier.argument.resolvers.BlockPositionResolver
import net.kyori.adventure.text.minimessage.MiniMessage
import org.bukkit.Bukkit
import org.bukkit.Bukkit.getWorld
import org.bukkit.block.Container
import org.bukkit.entity.Player
import xyz.axiumyu.proRegion.ProRegion.Companion.mm
import xyz.axiumyu.proRegion.ProRegion.Companion.plugin
import xyz.axiumyu.proRegion.Util.error
import xyz.axiumyu.proRegion.Util.node
import xyz.axiumyu.proRegion.hook.EconomyHook
import xyz.axiumyu.proRegion.hook.database.BankData
import xyz.axiumyu.proRegion.hook.database.DatabaseLoader
import xyz.axiumyu.proRegion.region.SpatialIndex
import xyz.axiumyu.proRegion.registry.data.Region
import java.util.UUID

/**
 * 领地银行管理分支: /pr bank <item|money> [deposit|withdraw] [amount|location]
 */
fun buildBankCommand(): LiteralArgumentBuilder<CommandSourceStack> {
    val bankNode = node("bank")

    // 公共的领地与权限校验提取器，保持代码整洁
    fun getValidRegionForBank(context: com.mojang.brigadier.context.CommandContext<CommandSourceStack>): Region? {
        val player = context.source.sender as Player
        val region = SpatialIndex.getRegionAt(player.location)
        if (region == null) {
            error(context, "你必须站在需要操作的领地内！")
            return null
        }
        if (region.ownerUuid != player.uniqueId && !player.hasPermission("pr.admin")) {
            error(context, "只有领地所有者才能操作领地银行！")
            return null
        }
        return region
    }

    // ==========================================
    // 金钱 (Money) 分支
    // ==========================================
    val moneyNode = node("money").executes { context ->
        val player = context.source.sender as Player
        val region = getValidRegionForBank(context) ?: return@executes 0

        val balance = region.bankData.balance
        player.sendMessage(mm.deserialize("<green>领地 <white>${region.name}</white> 的银行余额: <gold>$balance</gold> 金币</green>"))
        1
    }

    val depositNode = node("deposit").then(
        Commands.argument("amount", DoubleArgumentType.doubleArg(0.1))
            .executes { context ->
                val player = context.source.sender as Player
                val region = getValidRegionForBank(context) ?: return@executes 0
                val amount = DoubleArgumentType.getDouble(context, "amount")

                // 从玩家账户扣款
                if (!EconomyHook.withdraw(player.uniqueId, amount)) {
                    return@executes error(context, "余额不足！无法存入 <gold>$amount</gold> 金币。")
                }

                // 存入领地银行
                region.bankData.balance += amount

                org.bukkit.Bukkit.getAsyncScheduler().runNow(plugin) { _ ->
                    DatabaseLoader.updateRegionBank(region)
                }

                player.sendMessage(mm.deserialize("<green>成功向领地银行存入 <gold>$amount</gold> 金币！当前余额: <yellow>${region.bankData!!.balance}</yellow></green>"))
                1
            }
    )

    val withdrawNode = node("withdraw").then(
        Commands.argument("amount", DoubleArgumentType.doubleArg(0.1))
            .executes { context ->
                val player = context.source.sender as Player
                val region = getValidRegionForBank(context) ?: return@executes 0
                val amount = DoubleArgumentType.getDouble(context, "amount")
                val currentBalance = region.bankData?.balance ?: 0.0

                // 校验领地银行余额
                if (currentBalance < amount) {
                    return@executes error(context, "领地银行余额不足！当前余额仅有: <gold>$currentBalance</gold> 金币。")
                }

                // 提现到玩家账户
                region.bankData!!.balance -= amount
                EconomyHook.deposit(player.uniqueId, amount)

                org.bukkit.Bukkit.getAsyncScheduler().runNow(plugin) { _ ->
                    DatabaseLoader.updateRegionBank(region)
                }

                player.sendMessage(mm.deserialize("<green>成功从领地银行取出 <gold>$amount</gold> 金币！当前余额: <yellow>${region.bankData!!.balance}</yellow></green>"))
                1
            }
    )

    moneyNode.then(depositNode)
    moneyNode.then(withdrawNode)

    // ==========================================
    // 自动扣款箱 (Item) 分支
    // ==========================================
    val itemNode = node("item").executes { context ->
        val player = context.source.sender as Player
        val region = getValidRegionForBank(context) ?: return@executes 0
        val bank = region.bankData

        if (bank.autoWithdrawChestStr == null) {
            player.sendMessage(mm.deserialize("<gray>当前领地未设置自动扣款箱。</gray>"))
            player.sendMessage(mm.deserialize("<yellow>准星对准容器并输入 <white>/pr bank item ~ ~ ~</white> 即可设置。</yellow>"))
        } else {
            player.sendMessage(mm.deserialize("<green>当前领地的自动扣款箱位于: <white>${bank.autoWithdrawChestStr}</white></green>"))
        }
        Command.SINGLE_SUCCESS
    }

    // 利用 Paper 的原生坐标解析器，完美支持 ~ ~ ~ 相对坐标和 Tab 视线补全
    val locationNode = Commands.argument("location", ArgumentTypes.blockPosition())
        .executes { context ->
            val player = context.source.sender as Player
            val region = getValidRegionForBank(context) ?: return@executes 0

            val resolver = context.getArgument("location", BlockPositionResolver::class.java)
            val world = getWorld(region.worldUid)!!
            val targetLoc = resolver.resolve(context.source).toLocation(world)

            // 1. 物理安全校验：自动扣款箱必须在这个领地的物理保护范围内
            if (!region.contains(targetLoc)) {
                return@executes error(context, "自动扣款箱必须设置在该领地的内部！")
            }

            // 2. 容器类型校验：确保这是一个可以存放物品的方块 (箱子、木桶、陷阱箱等)
            if (world.getBlockAt(targetLoc).state !is Container) {
                return@executes error(context, "目标位置不是一个有效的容器！(请确保坐标指向的是箱子或木桶)")
            }

            // 3. 内存与数据组装
            val bank = region.bankData
            bank.autoWithdrawChestStr = "${targetLoc.blockX}, ${targetLoc.blockY}, ${targetLoc.blockZ}"


            Bukkit.getAsyncScheduler().runNow(plugin) { _ ->
                DatabaseLoader.updateRegionBank(region)
            }

            player.sendMessage(mm.deserialize("<green>自动扣款箱设置成功！位置: <white>${targetLoc.blockX}, ${targetLoc.blockY}, ${targetLoc.blockZ}</white></green>"))
            player.sendMessage(mm.deserialize("<gray>系统将在租金不足时，尝试从该容器中提取同等价值的物品抵扣。</gray>"))
            1
        }

    itemNode.then(locationNode)

    bankNode.then(moneyNode)
    bankNode.then(itemNode)

    return bankNode
}