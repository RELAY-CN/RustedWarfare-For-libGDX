package kim.der.relaycn.rwgdx.pluginconfig;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** 配置只通过明确的 Activity 结果交给游戏，不跨应用读取私有偏好。 */
public final class PluginConfigurationActivity extends Activity {
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        final String uiId;
        try {
            uiId = getPackageManager().getApplicationInfo(getPackageName(), PackageManager.GET_META_DATA)
                    .metaData.getString("rw.ui");
        } catch (PackageManager.NameNotFoundException failure) {
            throw new IllegalStateException("Plugin application metadata is unavailable", failure);
        }
        if (uiId == null || uiId.isEmpty()) throw new IllegalStateException("Missing rw.ui metadata");
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER_VERTICAL);
        int padding = (int) (24 * getResources().getDisplayMetrics().density);
        content.setPadding(padding, padding, padding, padding);
        TextView title = new TextView(this);
        title.setText(getApplicationInfo().loadLabel(getPackageManager()));
        title.setTextSize(28);
        content.addView(title);
        TextView explanation = new TextView(this);
        explanation.setText(getCallingActivity() == null
                ? "插件已安装。请在游戏的插件选择页打开此配置，应用此界面。"
                : "应用后，游戏将使用此插件界面。协议设置保持当前选择。");
        explanation.setTextSize(18);
        explanation.setPadding(0, padding, 0, padding);
        content.addView(explanation);
        Button apply = new Button(this);
        apply.setText(getCallingActivity() == null ? "关闭" : "应用到游戏");
        apply.setOnClickListener(view -> {
            setResult(RESULT_OK, new Intent().putExtra("rw.ui", uiId));
            finish();
        });
        content.addView(apply);
        setContentView(content);
    }
}
