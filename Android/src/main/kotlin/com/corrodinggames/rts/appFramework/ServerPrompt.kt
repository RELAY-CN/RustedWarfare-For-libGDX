package com.corrodinggames.rts.appFramework

import android.app.Activity
import android.app.AlertDialog
import android.content.ContextWrapper
import android.text.InputType
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import com.corrodinggames.rts.appFramework.MultiplayerBattleroomActivity as Room

/** APK 在主线程直接创建对话框，其包内静态引用可能仍属于上一轮 Activity。 */
internal fun Activity.updateServerPrompt(dismiss: Boolean) {
    val dialog = Room.currentAskPasswordAlert ?: return
    var owner = dialog.context
    while (owner is ContextWrapper && owner !== this) owner = owner.baseContext
    if (owner !== this) return
    if (dismiss) {
        // cancel 会让原版回调断开全局网络，可能误伤下一次入房。
        Room.currentAskPasswordAlert = null
        Room.currentAskPasswordCallBack = null
        dialog.dismiss()
        return
    }
    if (Room.currentAskPasswordCallBack?.d != false) return
    // 所有权来自原版对话框。失焦时输入法可能尚未把焦点交给 setView 中的 EditText。
    val input = dialog.findViewById<ViewGroup>(android.R.id.custom)?.getChildAt(0) as? EditText ?: return
    // setSingleLine 会重设文本转换器，必须先于密码类型应用。
    input.setSingleLine()
    input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
    input.imeOptions = EditorInfo.IME_ACTION_DONE
    input.setOnEditorActionListener { _, action, key ->
        if (action != EditorInfo.IME_ACTION_DONE && key?.keyCode != KeyEvent.KEYCODE_ENTER) {
            return@setOnEditorActionListener false
        }
        if (key?.action != KeyEvent.ACTION_UP && (key?.repeatCount ?: 0) == 0 &&
            Room.currentAskPasswordAlert === dialog && dialog.isShowing) {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        }
        true
    }
}
