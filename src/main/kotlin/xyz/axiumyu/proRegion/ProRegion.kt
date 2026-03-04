package xyz.axiumyu.proRegion

import net.kyori.adventure.text.minimessage.MiniMessage
import org.bukkit.plugin.java.JavaPlugin

class ProRegion : JavaPlugin() {
    companion object {
        val plugin by lazy(LazyThreadSafetyMode.NONE) { getPlugin(ProRegion::class.java) }
        val mm = MiniMessage.miniMessage()
    }

    override fun onEnable() {
        // Plugin startup logic
    }

    override fun onDisable() {
        // Plugin shutdown logic
    }
}
