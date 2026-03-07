package xyz.axiumyu.proRegion.command

import com.mojang.brigadier.CommandDispatcher
import io.papermc.paper.command.brigadier.CommandSourceStack
import org.bukkit.entity.Player
import xyz.axiumyu.proRegion.Util.node

/*
 * 供玩家使用的命令(除了create, tp外,所有其他的命令(部分list命令除外)都需要站在需要操作的领地内,如果站在领地内的某个子领地,则优先对子领地生效,):
 * /pr create <name> - 创建新的领地
 * /pr size <get|contract|expand> - 查看或改变领地范围
 * /pr rename <name> - 重命名领地,需要在自己创建的领地内
 * /pr rule <MetaAction> <RuleState> <Scope> [ScopeId] <conditions...> - 设置或删除领地规则
 * /pr lease <expire|renew|list> - 查看领地租期/续租/列出自己拥有的领地及续租情况列表
 * /pr trade <sell|unsell|buy|transfer|accept|list> <name> [confirm] - 转移/出售/下架/购买领地
 * /pr bank <item|money> [deposit|withdraw] <amount|location> - 向领地银行中存/取一定数量的钱,或者设置从某个位置的箱子里自动拿取作为租金
 * /pr tp <name> - 传送到领地内
 * /pr ruleset <create|remove|modify|list> <name> - 创建或者删除规则集,创建成功后打开gui进行设置
 * /pr tpset - 设置传送到领地时,传送的位置
 * /pr gui - 打开领地设置的gui界面,可查看领地信息,领地所有的规则和规则集,以及应用到了哪些玩家身上
 * /pr message <key> <message> - 设置领地的进出/无权限/银行存取等自定义文本提示信息
 * (合并与create分支)/pr subzone <create|list|remove> [name] - 创建/列出/删除子领地
 */

/*
 * 供管管理员使用的命令:
 * /pra lease listall [player]
 * /pra ruleset <create|remove|modify|list> <name>
 */

/**
 * 插件命令注册中心
 */
object CommandRegistry {

    /**
     * 在插件主类的生命周期事件中调用此方法
     */
    fun register(dispatcher: CommandDispatcher<CommandSourceStack>) {
        val rootNode = node("pr")
            .requires { source -> source.sender is Player }

        // --- 注册子命令 ---
        rootNode.then(createCommand)
        rootNode.then(ruleCommand)
        rootNode.then(ruleSetCommand)
        rootNode.then(sizeCommand)
        rootNode.then(renameCommand)
        rootNode.then(leaseCommand)
        // ... (省略 size, rename, lease, trade, bank, tp, tpset, gui, message, subzone 等命令的节点挂载)

        dispatcher.register(rootNode)
    }


}