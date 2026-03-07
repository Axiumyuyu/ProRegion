package xyz.axiumyu.proRegion.hook

import me.yic.xconomy.api.XConomyAPI
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import java.util.UUID

object EconomyHook{
    val xc by lazy { XConomyAPI() }

    /**
     * @param player 玩家的UUID
     * @param amount 扣除的金额
     * @return 是否扣除成功
     */
    @JvmStatic
    fun withdraw(player: UUID, amount: Number): Boolean{
        val balance = xc.getPlayerData(player).balance
        val cost = amount.toDouble().toBigDecimal()
        if (balance >= cost){
            xc.changePlayerBalance(player,Bukkit.getPlayer(player)!!.name, cost, false)
            return true
        } else{
            return false
        }
    }

    fun deposit(player: UUID, number: Number) {
        val cost = number.toDouble().toBigDecimal()
        xc.changePlayerBalance(player,Bukkit.getPlayer(player)!!.name, cost, true)

    }
}