package xyz.axiumyu.proRegion.command

import com.mojang.brigadier.Command
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import io.papermc.paper.command.brigadier.CommandSourceStack
import io.papermc.paper.command.brigadier.Commands
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import xyz.axiumyu.proRegion.Config
import xyz.axiumyu.proRegion.ProRegion
import xyz.axiumyu.proRegion.ProRegion.Companion.mm
import xyz.axiumyu.proRegion.ProRegion.Companion.plugin
import xyz.axiumyu.proRegion.Util
import xyz.axiumyu.proRegion.Util.error
import xyz.axiumyu.proRegion.Util.node
import xyz.axiumyu.proRegion.Util.suggestAll
import xyz.axiumyu.proRegion.hook.EconomyHook
import xyz.axiumyu.proRegion.hook.WorldEditHook
import xyz.axiumyu.proRegion.hook.database.BankData
import xyz.axiumyu.proRegion.hook.database.DatabaseLoader
import xyz.axiumyu.proRegion.hook.database.RegionCacheManager
import xyz.axiumyu.proRegion.region.SpatialIndex
import xyz.axiumyu.proRegion.registry.constant.RegionState
import xyz.axiumyu.proRegion.registry.data.Region
import java.util.UUID

// 预设的一些常用消息 Key (与 language.yml 中的 TranslateKey 对应)
// 提供这些 Key 仅仅是为了方便玩家使用 Tab 键智能补全
private val SUGGESTED_MESSAGE_KEYS = listOf(
    "enter",            // 进入领地
    "leave",            // 离开领地
    "deny",             // 交互/破坏被拒绝
    "bank_deposit",     // 自动扣款成功
    "bank_fail"         // 自动扣款失败/余额不足
)

/**
 * 领地自定义消息提示分支: /pr message <key> <message>
 */
fun buildMessageCommand(): LiteralArgumentBuilder<CommandSourceStack> {
    return node("message")
        .then(
            Commands.argument("key", StringArgumentType.word())
                .suggests { _, builder ->
                    builder.suggestAll(SUGGESTED_MESSAGE_KEYS)
                    builder.buildFuture()
                }
                .then(
                    // 使用 greedyString 允许玩家自由输入包含空格、MiniMessage 标签甚至 PAPI 变量的长文本
                    Commands.argument("message", StringArgumentType.greedyString())
                        .executes { context ->
                            val player = context.source.sender as Player
                            val region = SpatialIndex.getRegionAt(player.location)
                                ?: return@executes error(context, "你必须站在领地内才能设置自定义提示！")

                            if (region.ownerUuid != player.uniqueId && !player.hasPermission("pr.admin")) {
                                return@executes error(context, "只有领地所有者才能设置提示信息！")
                            }

                            val key = StringArgumentType.getString(context, "key")
                            val rawMessage = StringArgumentType.getString(context, "message")

                            // 允许玩家输入特殊的标识符例如 "clear" 来清空某条自定义消息
                            if (rawMessage.equals("clear", ignoreCase = true) || rawMessage.equals("none", ignoreCase = true)) {
                                region.customMsg.remove(key)
                                player.sendMessage(mm.deserialize("<green>已清空领地 <white>${region.name}</white> 的 <yellow>$key</yellow> 提示信息（恢复系统默认）。</green>"))
                            } else {
                                region.customMsg[key] = rawMessage
                                player.sendMessage(mm.deserialize("<green>已成功设置领地 <white>${region.name}</white> 的 <yellow>$key</yellow> 提示信息！</green>"))
                                player.sendMessage(mm.deserialize("<gray>预览效果:</gray> $rawMessage"))
                            }

                            // 异步序列化落盘 (因为 customMessages 是 JSON 字段，需要整块更新)
                            org.bukkit.Bukkit.getAsyncScheduler().runNow(plugin) { _ ->
                                DatabaseLoader.updateRegionMessages(region.id, region.customMsg)
                            }

                            1
                        }
                )
        )
}