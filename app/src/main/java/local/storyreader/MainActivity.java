package local.storyreader;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

public final class MainActivity extends Activity {
    private static final int DARK = 0xff213338, TEAL = 0xff126d68;
    private TextView readiness;

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(TEAL);
        getWindow().setNavigationBarColor(TEAL);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(dp(24), dp(21), dp(24), dp(24));
        column.setBackgroundColor(0xfff4faf9);
        scroll.addView(column);
        setContentView(scroll);

        TextView title = text("舞台剧情助手", 29, TEAL);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        column.addView(title);
        column.addView(text("《初音未来：缤纷舞台》国服 · 活动剧情", 15, DARK));

        column.addView(button("开启无障碍服务", () -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))));
        column.addView(button("打开国服游戏", this::openGame));
        readiness = text("", 15, TEAL);
        column.addView(readiness);

        section(column, "首次使用", "① 在系统无障碍设置启用「舞台剧情助手」。\n"
                + "② 在活动列表点「剧情助手 → 向下扫描」，从当前选中项开始。已在对白画面时，点「播放当前话」即可开始逐句点击。\n"
                + "③ 助手默认识别播放页右上角的白底三点。若界面不同，点「校准播放」，框选固定图标后点右上角「保存」。\n"
                + "④ 助手会自动点奖励页的「OK」。其他样式可用「校准奖励」。要暂停，点「暂停」或按音量减。");
        section(column, "识别规则", "活动黄标为已读。活动红标或无标时打开详情。"
                + "分话红色感叹号为未读，青色 SKIP 为快进过。助手勾选连续观看，选择无语音，在播放页的屏幕中心附近随机选点。");
        section(column, "适用范围", "支持与样图一致的活动剧情列表和详情。扫描范围随当前组合和筛选设置变化。"
                + "若首次遇到未校准的奖励或新弹窗，助手会暂停等待你处理。截图在手机上处理，校准只保存所选小块的像素样本。");
    }

    @Override
    protected void onResume() {
        super.onResume();
        Playback calibration = new Playback(this);
        SharedPreferences prefs = getSharedPreferences("reader", MODE_PRIVATE);
        readiness.setText("播放画面 " + (calibration.hasPlayer() ? "内置识别和自定义标记" : "内置识别")
                + "　·　奖励页 " + (calibration.hasReward() ? "内置识别和自定义标记" : "内置识别")
                + "\n上次状态　" + prefs.getString("status", "等待开始"));
    }

    private void openGame() {
        Intent intent = getPackageManager().getLaunchIntentForPackage(ReaderService.GAME);
        try {
            if (intent != null) {
                startActivity(intent);
                return;
            }
        } catch (ActivityNotFoundException ignored) {}
        Toast.makeText(this, "请从桌面手动打开《初音未来：缤纷舞台》国服", Toast.LENGTH_LONG).show();
    }

    private void section(LinearLayout column, String heading, String body) {
        TextView title = text(heading, 17, TEAL);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setPadding(0, dp(16), 0, dp(4));
        column.addView(title);
        column.addView(text(body, 15, DARK));
    }

    private TextView text(String value, int sp, int color) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextColor(color);
        view.setTextSize(sp);
        view.setLineSpacing(dp(4), 1);
        return view;
    }

    private View button(String label, Runnable action) {
        Button button = new Button(this);
        button.setText(label);
        button.setTextColor(TEAL);
        button.setOnClickListener(v -> action.run());
        return button;
    }

    private int dp(float value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
