package kim.der.relaycn.rwgdx.ui

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.Input.Keys
import kim.der.relaycn.rwframework.ui.*

/** 两种原版文档渲染器共用同一份按键列表和输入捕获状态。 */
class OriginalKeyBindings(client: GameClient, private val host: UiHost, private val dom: OriginalUiScriptHost) {
    private val service = client as? GameContent
    private var rows = emptyList<GameContentSnapshot.KeyBinding>()
    private var selected: Pair<Int, Int>? = null
    private var saving = false
    private var generation = 0

    /** 清空当前页面的按键选择，使上一页尚未返回的保存回调失效。 */
    fun reset() {
        generation++
        rows = emptyList()
        selected = null
        saving = false
    }

    /** 按内容快照绘制每个操作的两个按键槽，仅在宿主允许改键时绑定点击事件。 */
    fun show() {
        val content = service?.content()
        rows = content?.keyBindings.orEmpty()
        val editable = content != null && GameContentCapability.CHANGE_KEY_BINDINGS in content.capabilities
        val error = content?.errors?.get(GameContentCapability.KEY_BINDINGS)
        val markup = buildString {
            if (rows.isEmpty()) append(escape(error ?: "当前宿主未提供按键设置"))
            rows.forEachIndexed { row, binding ->
                append("""<div class="tableRow tableRowData"><div class="ctext cell rName">${escape(binding.title)}</div>""")
                for (slot in 0..1) {
                    val column = if (slot == 0) "rSpawnPoint" else "rTeam"
                    val action = if (editable) """onclick="selectKey($row,$slot)" """ else ""
                    val value = GameUiKeyBinding.format(binding.slots.getOrNull(slot))
                    append("""<div id="key-$row-$slot" class="clickablecell cell $column" $action>${escape(value)}</div>""")
                }
                append("</div>")
            }
        }
        dom.setInnerRml("tableListData", markup)
    }

    /** 接收脚本传入的行号和槽号两个 `Double` 值，保存期间忽略新的选择。 */
    fun select(args: List<Any?>) {
        if (saving) return
        val row = (args[0] as Double).toInt()
        val slot = (args[1] as Double).toInt()
        require(row in rows.indices && slot in 0..1)
        selected?.let { restore(it) }
        selected = row to slot
        dom.setInnerRml("key-$row-$slot", "请按键…")
    }

    private fun restore(cell: Pair<Int, Int>) {
        val (row, slot) = cell
        dom.setInnerRml("key-$row-$slot", escape(GameUiKeyBinding.format(rows[row].slots.getOrNull(slot))))
    }

    /** 未选中槽位时返回 `false`。返回键或 Esc 取消，删除键清空，单独的修饰键继续等待主键。 */
    fun keyDown(code: Int): Boolean {
        val cell = selected ?: return false
        val (row, slot) = cell
        val key = when (code) {
            Keys.ESCAPE, Keys.BACK -> { selected = null; restore(cell); return true }
            Keys.CONTROL_LEFT, Keys.CONTROL_RIGHT, Keys.SHIFT_LEFT, Keys.SHIFT_RIGHT,
            Keys.ALT_LEFT, Keys.ALT_RIGHT -> return true
            Keys.FORWARD_DEL, Keys.BACKSPACE -> null
            else -> GameUiKeyBinding.keyName(code) ?: return true
        }
        fun held(left: Int, right: Int) = Gdx.input.isKeyPressed(left) || Gdx.input.isKeyPressed(right)
        val stroke = key?.let { GameContentSnapshot.KeyStroke(it, held(Keys.CONTROL_LEFT, Keys.CONTROL_RIGHT),
            held(Keys.ALT_LEFT, Keys.ALT_RIGHT), held(Keys.SHIFT_LEFT, Keys.SHIFT_RIGHT)) }
        val page = generation
        saving = true
        selected = null
        val id = "key-$row-$slot"
        dom.setInnerRml(id, "保存中…")
        checkNotNull(service).request(GameContentRequest.BindKey(rows[row].id, slot, stroke)) { result ->
            host.post(Runnable {
                // 完成时可能已返回设置或打开了新文档，旧回调不得再改动 DOM。
                if (generation != page) return@Runnable
                saving = false
                if (result is GameContentResult.Rejected) dom.setInnerRml(id, escape(result.reason))
                else show()
            })
        }
        return true
    }

    private fun escape(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}
