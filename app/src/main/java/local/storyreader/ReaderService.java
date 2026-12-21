package local.storyreader;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.HardwareBuffer;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.Display;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.DataInputStream;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static local.storyreader.Vision.*;

public final class ReaderService extends AccessibilityService {
    static final String GAME = "com.hermes.mk";
    private static final int TEAL = 0xff126d68;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService work = Executors.newSingleThreadExecutor();
    private final Runnable updateWindow = this::refresh;
    private WindowManager windows;
    private View overlay;
    private TextView runningStatus;
    private Playback playback;
    private Vision vision;
    private ReaderRun run;
    private boolean running, expanded, capturing, editing, hidingRewardOverlay, consumeVolumeDown;
    private int epoch, failures, playTaps;
    private String status = "等待开始";
    private long lastStatusWrite;
    // Allow a little headroom above Android's 333 ms screenshot request interval.
    private long screenshotInterval = 345;
    private long lastScreenshotRequest;

    @Override
    protected void onServiceConnected() {
        windows = getSystemService(WindowManager.class);
        playback = new Playback(this);
        try (DataInputStream input = new DataInputStream(getAssets().open("activity-ui.dat"))) {
            Mark[] marks = new Mark[19];
            for (int i = 0; i < marks.length; i++) {
                int x = input.readInt(), y = input.readInt();
                int w = input.readInt(), h = input.readInt();
                int cols = input.readInt(), rows = input.readInt();
                int[] pixels = new int[cols * rows];
                for (int j = 0; j < pixels.length; j++) pixels[j] = input.readInt();
                marks[i] = new Mark(x, y, w, h, cols, rows, pixels);
            }
            vision = new Vision(marks);
        } catch (IOException e) {
            report("界面识别数据无法加载");
        }
        refresh();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        main.removeCallbacks(updateWindow);
        main.postDelayed(updateWindow, 100);
    }

    private boolean inGame() {
        PowerManager power = getSystemService(PowerManager.class);
        if (power == null || !power.isInteractive()) return false;
        for (AccessibilityWindowInfo window : getWindows()) {
            if (!window.isFocused() || window.getType() == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) continue;
            return window.getType() == AccessibilityWindowInfo.TYPE_APPLICATION && isGameRoot(window.getRoot());
        }
        return isGameRoot(getRootInActiveWindow());
    }

    private boolean isGameRoot(AccessibilityNodeInfo root) {
        return root != null && GAME.contentEquals(root.getPackageName() == null ? "" : root.getPackageName());
    }

    private void refresh() {
        if (windows == null) return;
        if (!inGame()) {
            if (running) stop("游戏已离开前台 · 暂停");
            if (editing) {
                editing = false;
                epoch++;
            }
            expanded = false;
            removeOverlay();
        } else if (!editing && !hidingRewardOverlay && overlay == null) {
            showPanel();
        }
    }

    private void start(boolean reset, boolean atPlayer) {
        if (!inGame() || running || editing) return;
        if (vision == null) {
            report("界面识别数据无法加载");
            Toast.makeText(this, status, Toast.LENGTH_LONG).show();
            showPanel();
            return;
        }
        if (reset || run == null) {
            run = new ReaderRun(vision);
            playTaps = 0;
        }
        if (atPlayer) run.startAtPlayer();
        run.resumed(SystemClock.uptimeMillis());
        running = true;
        expanded = false;
        failures = 0;
        report(atPlayer ? "正在识别播放页的右上角三点" : "开始识别活动剧情");
        showPanel();
        schedule(++epoch, 280);
    }

    private void stop(String reason) {
        running = false;
        hidingRewardOverlay = false;
        epoch++;
        expanded = true;
        report(reason);
        if (inGame() && !editing) {
            showPanel();
            Toast.makeText(this, reason, Toast.LENGTH_LONG).show();
        } else {
            removeOverlay();
        }
    }

    private void report(String value) {
        status = value;
        if (runningStatus != null) runningStatus.setText(value);
        long now = SystemClock.uptimeMillis();
        if (!running || now - lastStatusWrite >= 1400) {
            getSharedPreferences("reader", MODE_PRIVATE).edit().putString("status", value).apply();
            lastStatusWrite = now;
        }
    }

    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        if (event.getKeyCode() != KeyEvent.KEYCODE_VOLUME_DOWN) return false;
        if (event.getAction() == KeyEvent.ACTION_UP && consumeVolumeDown) {
            consumeVolumeDown = false;
            return true;
        }
        if (event.getAction() != KeyEvent.ACTION_DOWN || (!running && !consumeVolumeDown)) return false;
        if (running) {
            consumeVolumeDown = true;
            stop("手动暂停 · 点助手继续");
        }
        return true;
    }

    @Override
    public void onInterrupt() {
        if (running) stop("无障碍服务中断 · 暂停");
    }

    @Override
    public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        if (running) stop("屏幕配置已变化 · 暂停");
        if (editing) {
            editing = false;
            epoch++;
            removeOverlay();
        }
        refresh();
    }

    @Override
    public void onDestroy() {
        running = false;
        epoch++;
        main.removeCallbacksAndMessages(null);
        removeOverlay();
        work.shutdown();
        super.onDestroy();
    }

    private void schedule(int token, long delay) {
        long screenshotWait = lastScreenshotRequest + screenshotInterval - SystemClock.uptimeMillis();
        main.postDelayed(() -> {
            if (token != epoch || !running) return;
            if (!inGame()) {
                stop("游戏已离开前台 · 暂停");
                return;
            }
            if (capturing) {
                schedule(token, 220);
                return;
            }
            capture(token, false, false);
        }, Math.max(delay, screenshotWait));
    }

    private void capture(int token, boolean teaching, boolean reward) {
        capturing = true;
        ReaderRun activeRun = teaching ? null : new ReaderRun(run);
        lastScreenshotRequest = SystemClock.uptimeMillis();
        takeScreenshot(Display.DEFAULT_DISPLAY, work, new TakeScreenshotCallback() {
            @Override
            public void onSuccess(ScreenshotResult result) {
                Bitmap bitmap = null;
                try (HardwareBuffer buffer = result.getHardwareBuffer()) {
                    Bitmap hardware = Bitmap.wrapHardwareBuffer(buffer, result.getColorSpace());
                    if (hardware == null) throw new IllegalStateException();
                    int rawWidth = hardware.getWidth(), rawHeight = hardware.getHeight();
                    int width = Math.round(rawWidth * (float) HEIGHT / rawHeight);
                    if (width < 1140 || width > 2300) {
                        hardware.recycle();
                        main.post(() -> captureFailed(token, teaching, "请保持游戏横屏，当前画面比例未适配"));
                        return;
                    }
                    Bitmap software = hardware.copy(Bitmap.Config.ARGB_8888, false);
                    hardware.recycle();
                    if (software == null) throw new IllegalStateException();
                    bitmap = Bitmap.createScaledBitmap(software, width, HEIGHT, true);
                    if (bitmap != software) software.recycle();
                    int[] data = new int[width * HEIGHT];
                    bitmap.getPixels(data, 0, width, 0, 0, width, HEIGHT);
                    Frame frame = new Frame(width, HEIGHT, data);
                    if (teaching) {
                        Bitmap preview = bitmap;
                        bitmap = null;
                        main.post(() -> {
                            capturing = false;
                            if (token != epoch || !editing || !inGame()) {
                                preview.recycle();
                                return;
                            }
                            showEditor(frame, preview, reward);
                        });
                    } else {
                        ReaderRun.Step step = activeRun.next(frame, playback, SystemClock.uptimeMillis());
                        main.post(() -> apply(token, frame.width, rawWidth, rawHeight, activeRun, step));
                    }
                } catch (RuntimeException exception) {
                    main.post(() -> captureFailed(token, teaching, "截图识别失败，请检查画面后重试"));
                } finally {
                    if (bitmap != null) bitmap.recycle();
                }
            }

            @Override
            public void onFailure(int code) {
                main.post(() -> {
                    if (!teaching && token == epoch && code == ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT) {
                        screenshotInterval = Math.min(650, screenshotInterval + 100);
                    }
                    captureFailed(token, teaching, "系统截图失败（" + code + "）");
                });
            }
        });
    }

    private void captureFailed(int token, boolean teaching, String message) {
        capturing = false;
        if (token != epoch) return;
        if (teaching) {
            editing = false;
            stop(message);
        } else if (++failures >= 3) {
            stop(message);
        } else {
            report(message + " · 正在重试");
            schedule(token, 650);
        }
    }

    private void apply(int token, int width, int rawWidth, int rawHeight, ReaderRun activeRun, ReaderRun.Step step) {
        capturing = false;
        if (!running || token != epoch) return;
        failures = 0;
        if (!inGame()) {
            stop("游戏已离开前台 · 暂停");
            return;
        }
        run = activeRun;
        boolean advancing = step.kind() == ReaderRun.Kind.PLAY_TAP;
        if (!advancing) report(step.message());
        if (step.kind() == ReaderRun.Kind.STOP) {
            stop(step.message());
            return;
        }
        if (step.kind() == ReaderRun.Kind.WAIT) {
            schedule(token, step.delay());
            return;
        }
        if (step.kind() == ReaderRun.Kind.REWARD_TAP) {
            hidingRewardOverlay = true;
            removeOverlay();
            main.postDelayed(() -> {
                if (!running || token != epoch) return;
                if (!inGame()) {
                    stop("游戏已离开前台 · 暂停");
                    return;
                }
                sendGesture(token, width, rawWidth, rawHeight, step);
            }, 65);
        } else {
            sendGesture(token, width, rawWidth, rawHeight, step);
        }
    }

    private void sendGesture(int token, int width, int rawWidth, int rawHeight, ReaderRun.Step step) {
        Point tap = step.touchPoint(width, HEIGHT);
        Path path = new Path();
        path.moveTo(tap.x() * (float) rawWidth / width, tap.y() * (float) rawHeight / HEIGHT);
        boolean swipe = step.kind() == ReaderRun.Kind.SWIPE;
        if (swipe) {
            path.lineTo(step.to().x() * (float) rawWidth / width, step.to().y() * (float) rawHeight / HEIGHT);
        }
        int duration = switch (step.kind()) {
            case SWIPE -> 360;
            case CONFIRM_TAP, REWARD_TAP, RETURN_TAP -> 90;
            case PLAY_TAP -> 32;
            default -> 40;
        };
        GestureDescription gesture = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, duration)).build();
        boolean accepted = dispatchGesture(gesture, new GestureResultCallback() {
            @Override
            public void onCompleted(GestureDescription finished) {
                if (!running || token != epoch) return;
                if (step.kind() == ReaderRun.Kind.PLAY_TAP) {
                    report("正在推进对白 · 已点 " + (++playTaps) + " 次");
                }
                if (step.kind() == ReaderRun.Kind.REWARD_TAP) {
                    hidingRewardOverlay = false;
                    showPanel();
                }
                schedule(token, step.delay());
            }

            @Override
            public void onCancelled(GestureDescription finished) {
                if (running && token == epoch) stop("手势已被打断 · 暂停");
            }
        }, main);
        if (!accepted) stop("系统拒绝触控手势 · 暂停");
    }

    private void showPanel() {
        if (windows == null || !inGame() || editing || hidingRewardOverlay) return;
        removeOverlay();
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(7), dp(5), dp(7), dp(5));
        panel.setBackground(background(running ? 0xeec84d5a : 0xec126d68, 13));
        if (running) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            runningStatus = new TextView(this);
            runningStatus.setText(status);
            runningStatus.setTextColor(Color.WHITE);
            runningStatus.setTextSize(13);
            runningStatus.setMaxWidth(dp(165));
            runningStatus.setPadding(dp(5), 0, dp(6), 0);
            row.addView(runningStatus);
            row.addView(smallButton("暂停", () -> stop("手动暂停 · 点助手继续")));
            panel.addView(row);
        } else if (!expanded) {
            panel.addView(smallButton("剧情助手", () -> { expanded = true; showPanel(); }));
        } else {
            TextView state = new TextView(this);
            state.setText(status);
            state.setTextColor(Color.WHITE);
            state.setMaxWidth(dp(275));
            state.setPadding(dp(8), dp(6), dp(8), dp(4));
            panel.addView(state);
            LinearLayout actions = new LinearLayout(this);
            actions.addView(smallButton(run == null ? "开始" : "继续", () -> start(false, false)));
            actions.addView(smallButton("向下扫描", () -> start(true, false)));
            actions.addView(smallButton("播放当前话", () -> start(true, true)));
            actions.addView(smallButton("收起", () -> { expanded = false; showPanel(); }));
            panel.addView(actions);
            LinearLayout calibration = new LinearLayout(this);
            calibration.addView(smallButton("校准播放", () -> teach(false)));
            calibration.addView(smallButton("校准奖励", () -> teach(true)));
            panel.addView(calibration);
        }
        attach(panel, false);
    }

    private Button smallButton(String title, Runnable action) {
        Button button = new Button(this, null, android.R.attr.borderlessButtonStyle);
        button.setText(title);
        button.setTextColor(Color.WHITE);
        button.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        button.setTextSize(14);
        button.setMinHeight(dp(34));
        button.setMinimumHeight(dp(34));
        button.setMinWidth(dp(58));
        button.setMinimumWidth(dp(58));
        button.setPadding(dp(9), 0, dp(9), 0);
        button.setOnClickListener(v -> action.run());
        return button;
    }

    private void teach(boolean reward) {
        if (running || editing || capturing || !inGame()) return;
        editing = true;
        int token = ++epoch;
        removeOverlay();
        main.postDelayed(() -> {
            if (token == epoch && editing && inGame()) capture(token, true, reward);
            else if (token == epoch) {
                editing = false;
                refresh();
            }
        }, 420);
    }

    private void showEditor(Frame frame, Bitmap preview, boolean reward) {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(0xff112229);
        page.setPadding(dp(12), dp(6), dp(12), dp(4));

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText(reward ? "校准奖励 · 第 1 步" : "校准播放");
        title.setTextColor(Color.WHITE);
        title.setTextSize(17);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        bar.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        Button cancel = editorButton("取消", false);
        cancel.setOnClickListener(v -> finishEditor("已取消校准"));
        bar.addView(cancel);
        Button save = editorButton(reward ? "下一步" : "保存", true);
        LinearLayout.LayoutParams actionLayout = new LinearLayout.LayoutParams(-2, -2);
        actionLayout.setMarginStart(dp(8));
        bar.addView(save, actionLayout);
        page.addView(bar);

        TextView feedback = new TextView(this);
        feedback.setTextColor(0xffd7eeed);
        feedback.setTextSize(14);
        feedback.setPadding(0, dp(6), 0, dp(5));
        feedback.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        feedback.setText(reward ? "拖动框选奖励页独有的标题，也可以依次轻点两个对角。"
                : "拖动框选播放页的固定图标或文字，也可以依次轻点两个对角。");
        page.addView(feedback);
        Selection image = new Selection(this, preview, frame, feedback);
        page.addView(image, new LinearLayout.LayoutParams(-1, 0, 1));

        save.setOnClickListener(v -> {
            Mark mark = image.selection();
            if (mark == null) return;
            if (reward && !image.selectingTarget) {
                image.selectingTarget = true;
                image.setContentDescription("奖励页截图，轻点关闭按钮的位置");
                title.setText("校准奖励 · 第 2 步");
                feedback.setText("轻点截图中的「关闭」或「确定」，然后点右上角「保存」。");
                save.setText("保存");
                return;
            }
            if (reward && image.target == null) {
                feedback.setText("尚未标出关闭位置。请先轻点截图中的「关闭」或「确定」。");
                return;
            }
            playback.store(reward, frame, mark, image.target);
            finishEditor(reward ? "奖励页已校准" : "播放画面已校准");
        });
        attach(page, true);
    }

    private Button editorButton(String title, boolean primary) {
        Button button = new Button(this);
        button.setText(title);
        button.setTextColor(Color.WHITE);
        button.setTextSize(16);
        button.setMinHeight(dp(48));
        button.setMinimumHeight(dp(48));
        button.setMinWidth(dp(80));
        button.setMinimumWidth(dp(80));
        button.setPadding(dp(12), 0, dp(12), 0);
        button.setBackgroundTintList(android.content.res.ColorStateList.valueOf(primary ? TEAL : 0xff38535b));
        return button;
    }

    private void finishEditor(String message) {
        editing = false;
        removeOverlay();
        expanded = true;
        report(message);
        refresh();
    }

    private void attach(View view, boolean full) {
        WindowManager.LayoutParams layout = new WindowManager.LayoutParams(
                full ? -1 : -2, full ? -1 : -2,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        layout.gravity = full ? Gravity.TOP | Gravity.LEFT : Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        if (full) {
            layout.setFitInsetsTypes(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            layout.setFitInsetsIgnoringVisibility(true);
            layout.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_NEVER;
        } else {
            layout.y = dp(6);
        }
        try {
            windows.addView(view, layout);
            overlay = view;
        } catch (WindowManager.BadTokenException exception) {
            overlay = null;
            editing = false;
        }
    }

    private void removeOverlay() {
        runningStatus = null;
        if (overlay == null || windows == null) return;
        View previous = overlay;
        overlay = null;
        if (previous.isAttachedToWindow()) windows.removeViewImmediate(previous);
    }

    private GradientDrawable background(int color, int radius) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(radius));
        return bg;
    }

    private int dp(float value) { return (int) (value * getResources().getDisplayMetrics().density + .5f); }

    private static final class Selection extends View {
        private final Bitmap preview;
        private final Frame frame;
        private final TextView feedback;
        private final int touchSlop;
        private final RectF image = new RectF();
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private float downX, downY;
        private boolean dragging;
        private Point first, last;
        boolean selectingTarget;
        Point target;

        Selection(Context context, Bitmap preview, Frame frame, TextView feedback) {
            super(context);
            this.preview = preview;
            this.frame = frame;
            this.feedback = feedback;
            touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
            setContentDescription("游戏截图，拖动框选或依次轻点两个对角");
        }

        @Override
        protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
            float scale = Math.min(width / (float) frame.width, height / (float) frame.height);
            float w = frame.width * scale, h = frame.height * scale;
            image.set((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            canvas.drawBitmap(preview, null, image, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(3);
            paint.setColor(0xff15ffdd);
            if (first != null) {
                if (last == null) canvas.drawCircle(screenX(first.x()), screenY(first.y()), 7, paint);
                else canvas.drawRect(screenX(Math.min(first.x(), last.x())), screenY(Math.min(first.y(), last.y())),
                        screenX(Math.max(first.x(), last.x())), screenY(Math.max(first.y(), last.y())), paint);
            }
            if (target != null) {
                canvas.drawCircle(screenX(target.x()), screenY(target.y()), 12, paint);
            }
            paint.setStyle(Paint.Style.FILL);
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            float x = event.getX(), y = event.getY();
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN -> {
                    if (!image.contains(x, y)) return false;
                    downX = x;
                    downY = y;
                    dragging = false;
                }
                case MotionEvent.ACTION_MOVE -> {
                    if (!selectingTarget && (dragging || moved(x, y))) {
                        if (!dragging) first = point(downX, downY);
                        dragging = true;
                        last = point(x, y);
                    }
                }
                case MotionEvent.ACTION_UP -> {
                    if (selectingTarget) {
                        if (!moved(x, y) && image.contains(x, y)) {
                            Point tapped = point(x, y);
                            target = new Point(Math.min(tapped.x(), frame.width - 1),
                                    Math.min(tapped.y(), frame.height - 1));
                            feedback.setText("已标出关闭位置。点右上角「保存」。");
                        }
                    } else if (dragging || moved(x, y)) {
                        first = point(downX, downY);
                        last = point(x, y);
                        confirmSelection();
                    } else if (first != null && last == null) {
                        last = point(x, y);
                        confirmSelection();
                    } else {
                        first = point(x, y);
                        last = null;
                        feedback.setText("已标出第一个角。请轻点图标另一侧的对角。");
                    }
                    performClick();
                }
                case MotionEvent.ACTION_CANCEL -> {
                    if (dragging) {
                        first = last = null;
                        feedback.setText("框选已中断，请重新框选。");
                    }
                }
                default -> { return true; }
            }
            invalidate();
            return true;
        }

        @Override
        public boolean performClick() { super.performClick(); return true; }

        private boolean moved(float x, float y) {
            return Math.abs(x - downX) > touchSlop || Math.abs(y - downY) > touchSlop;
        }

        private float screenX(int x) { return image.left + x * image.width() / frame.width; }
        private float screenY(int y) { return image.top + y * image.height() / frame.height; }

        private Point point(float x, float y) {
            return new Point(Math.max(0, Math.min(frame.width, Math.round((x - image.left) * frame.width / image.width()))),
                    Math.max(0, Math.min(frame.height, Math.round((y - image.top) * frame.height / image.height()))));
        }

        private void confirmSelection() {
            if (selection() != null) feedback.setText("已框选。点右上角的按钮继续，或重新框选。");
        }

        Mark selection() {
            if (first == null || last == null) {
                feedback.setText(first == null ? "请先在截图中框选图标或文字。"
                        : "还缺第二个角，请轻点图标的另一个对角。");
                return null;
            }
            int w = Math.abs(first.x() - last.x()), h = Math.abs(first.y() - last.y());
            if (w < 8 || h < 8) {
                feedback.setText("选框太小，请把整个图标或一小段文字框进去。");
                return null;
            }
            if (w > 420 || h > 170) {
                feedback.setText("选框太大，请缩小到一个固定图标或一小段文字。");
                return null;
            }
            Mark candidate = Mark.crop(frame, Math.min(first.x(), last.x()), Math.min(first.y(), last.y()), w, h);
            int minimum = 255, maximum = 0;
            for (int c : candidate.colors) {
                int luma = (red(c) + 2 * green(c) + blue(c)) / 4;
                minimum = Math.min(luma, minimum);
                maximum = Math.max(luma, maximum);
            }
            if (maximum - minimum < 55) {
                feedback.setText("选框里的图案不够清楚，请框入清晰的图标或文字。");
                return null;
            }
            return candidate;
        }

        @Override
        protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            preview.recycle();
        }
    }
}


