package xyz.axiumyu.proRegion.hook.database

data class BankData(
    var balance: Double = 0.0, // 余额
    var autoWithdrawChestStr: String? = null // 格式如 "x,y,z"，存储绑定的实体箱子坐标
)