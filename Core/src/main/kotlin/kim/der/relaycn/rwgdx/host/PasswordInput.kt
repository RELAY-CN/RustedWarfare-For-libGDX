package kim.der.relaycn.rwgdx.host

/** UiHost 只传递标题与初值，密码框的标题和输入模式必须由两端使用同一份定义。 */
object PasswordInput {
    const val ROOM = "房间密码（可留空）"
    const val SERVER = "服务器密码"

    fun isPassword(title: String) = title == ROOM || title == SERVER
}
