package local.storyreader;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

import static local.storyreader.Vision.*;

final class ReaderRun {
    enum Phase { START, PLAYER_ENTRY, SELECT, END_EDGE, MOVING, OPENING, BOTTOM, SCAN, STARTING, PLAY, REWARD, RETURNING }
    enum Kind { TAP, PLAY_TAP, CONFIRM_TAP, REWARD_TAP, RETURN_TAP, SWIPE, WAIT, STOP }

    private static final int MAX_RETURN_ATTEMPTS = 3;
    private static final long RETURN_RECHECK_MS = 1400;
    private static final int MAX_OPEN_ATTEMPTS = 3;
    private static final long OPEN_RECHECK_MS = 1500;
    private static final int MAX_REWARD_ATTEMPTS = 3;
    private static final long REWARD_RECHECK_MS = 1200;

    record Step(Kind kind, Point from, Point to, long delay, String message) {
        static Step waitFor(String label) { return new Step(Kind.WAIT, null, null, 430, label); }
        static Step stop(String label) { return new Step(Kind.STOP, null, null, 0, label); }
        static Step tap(Point point, long delay, String label) {
            return new Step(Kind.TAP, point, null, delay, label);
        }
        static Step swipe(Point from, Point to, String label) {
            return new Step(Kind.SWIPE, from, to, 940, label);
        }

        Point touchPoint(int width, int height) {
            if (kind == Kind.SWIPE) return from;
            int radius = kind == Kind.PLAY_TAP ? Math.min(width, height) / 32 : 4;
            ThreadLocalRandom random = ThreadLocalRandom.current();
            int x = from.x() + random.nextInt(-radius, radius + 1);
            int y = from.y() + random.nextInt(-radius, radius + 1);
            return new Point(Math.max(0, Math.min(width - 1, x)), Math.max(0, Math.min(height - 1, y)));
        }
    }

    private final Vision vision;
    private Phase phase = Phase.START;
    private long since, lastPlayer;
    private boolean moveSwiped;
    private boolean checkedRequested, voiceRequested, awardSeen;
    private int sameScroll, scrolls, completed, unresolved, passed, knownInARow;
    private int openAttempts, rewardAttempts, returnAttempts;
    private Point rewardCandidate;
    private long rewardCandidateAt;
    private int[] currentEvent, movingFrom, scrollFrame;
    private final List<int[]> attempted = new ArrayList<>();
    private final List<int[]> processedEvents = new ArrayList<>();

    ReaderRun(Vision vision) { this.vision = vision; }

    void startAtPlayer() { phase = Phase.PLAYER_ENTRY; }

    ReaderRun(ReaderRun previous) {
        vision = previous.vision;
        phase = previous.phase;
        since = previous.since;
        lastPlayer = previous.lastPlayer;
        moveSwiped = previous.moveSwiped;
        checkedRequested = previous.checkedRequested;
        voiceRequested = previous.voiceRequested;
        awardSeen = previous.awardSeen;
        sameScroll = previous.sameScroll;
        scrolls = previous.scrolls;
        completed = previous.completed;
        unresolved = previous.unresolved;
        passed = previous.passed;
        knownInARow = previous.knownInARow;
        openAttempts = previous.openAttempts;
        rewardAttempts = previous.rewardAttempts;
        rewardCandidate = previous.rewardCandidate;
        rewardCandidateAt = previous.rewardCandidateAt;
        returnAttempts = previous.returnAttempts;
        currentEvent = previous.currentEvent;
        movingFrom = previous.movingFrom;
        scrollFrame = previous.scrollFrame;
        attempted.addAll(previous.attempted);
        processedEvents.addAll(previous.processedEvents);
    }

    void resumed(long now) {
        since = now;
        lastPlayer = now;
        rewardCandidate = null;
        if (phase == Phase.STARTING && !voiceRequested) checkedRequested = false;
        if (phase == Phase.OPENING) openAttempts = 0;
        if (phase == Phase.REWARD) rewardAttempts = 0;
        if (phase == Phase.RETURNING) returnAttempts = 0;
    }

    private void phase(Phase next, long now) {
        phase = next;
        since = now;
    }

    private void beginScroll(Phase next, long now) {
        sameScroll = 0;
        scrolls = 0;
        scrollFrame = null;
        phase(next, now);
    }

    private Step waitOrStop(long now, long limit, String waiting, String error) {
        return now - since < limit ? Step.waitFor(waiting) : Step.stop(error);
    }

    Step next(Frame f, Playback playback, long now) {
        Point reward = vision.rewardButton(f);
        boolean playerVisible = reward == null && vision.isPlayer(f);
        if (reward == null && !playerVisible
                && (phase == Phase.PLAY || phase == Phase.REWARD || phase == Phase.STARTING)) {
            reward = playback.reward(f);
        }
        if (reward != null) {
            boolean confirmed = rewardCandidate != null && now - rewardCandidateAt <= 2500
                    && Math.abs(reward.x() - rewardCandidate.x()) <= 8
                    && Math.abs(reward.y() - rewardCandidate.y()) <= 8;
            rewardCandidate = reward;
            rewardCandidateAt = now;
            if (!confirmed) return Step.waitFor("复核奖励弹窗");
            if (phase != Phase.REWARD) rewardAttempts = 0;
            if (rewardAttempts > 0 && now - since < REWARD_RECHECK_MS) {
                return Step.waitFor("已点击 OK，等待奖励页关闭");
            }
            if (rewardAttempts >= MAX_REWARD_ATTEMPTS) {
                return Step.stop("已尝试关闭奖励页 " + MAX_REWARD_ATTEMPTS + " 次，请检查 OK");
            }
            awardSeen = true;
            phase(Phase.REWARD, now);
            rewardAttempts++;
            return new Step(Kind.REWARD_TAP, reward, null, REWARD_RECHECK_MS,
                    "关闭奖励弹窗 · 第 " + rewardAttempts + " 次");
        }
        rewardCandidate = null;
        if (playerVisible && (phase == Phase.PLAY || phase == Phase.REWARD)) return play(f, now);

        StartDialog dialog = vision.startDialog(f);
        if (dialog != null && (phase == Phase.STARTING || phase == Phase.START)) {
            if (phase == Phase.START) phase(Phase.STARTING, now);
            if (voiceRequested) {
                return waitOrStop(now, 17000, "等待无语音剧情打开", "无语音弹窗未关闭，请检查下载状态");
            }
            if (!dialog.checked()) {
                if (checkedRequested) {
                    return waitOrStop(now, 8500, "核对连续观看勾选", "未能确认已勾选连续观看，请检查后继续");
                }
                checkedRequested = true;
                return Step.tap(dialog.continuous(), 530, "勾选连续观看后续剧情");
            }
            voiceRequested = true;
            return Step.tap(dialog.noVoice(), 1050, "无语音 · 连续观看已开启");
        }

        Rail rail = vision.rail(f);
        if (rail != null) return phase == Phase.PLAYER_ENTRY
                ? Step.stop("请先进入能看到对白的剧情播放页") : atRail(rail, now);

        Detail detail = vision.detail(f);
        if (detail != null) return phase == Phase.PLAYER_ENTRY
                ? Step.stop("请先进入能看到对白的剧情播放页") : atDetail(detail, now);

        if (phase == Phase.START || phase == Phase.PLAYER_ENTRY || phase == Phase.STARTING
                || phase == Phase.PLAY || phase == Phase.REWARD) {
            if (dialog == null && (playerVisible || playback.isPlayer(f))) {
                return play(f, now);
            }
        }

        return switch (phase) {
            case PLAY -> now - lastPlayer < 30000 ? Step.waitFor("等待下一话或奖励画面")
                    : Step.stop("播放画面已变化。请校准奖励页，或处理弹窗后继续");
            case PLAYER_ENTRY -> waitOrStop(now, 5000, "正在识别播放页的右上角三点",
                    "未识别到播放页。请让对白和右上角按钮显示，或手动校准");
            case STARTING -> waitOrStop(now, 60000, "等待开始弹窗或无语音下载",
                    "未识别到播放界面。请校准播放画面，或检查游戏弹窗");
            case REWARD -> waitOrStop(now, 25000, "等待从奖励页返回", "奖励页后画面无法识别，请返回活动详情");
            case OPENING -> waitOrStop(now, 20000, "等待活动详情加载", "点确定后未识别到分话页，已暂停");
            case RETURNING -> waitOrStop(now, 20000, "等待活动总览出现", "返回后的画面无法识别，已暂停");
            case START -> waitOrStop(now, 10000, "识别活动剧情界面", "请打开与样例一致的活动列表或活动详情");
            default -> waitOrStop(now, 20000, "等待活动页面切换", "游戏画面未能识别，已暂停");
        };
    }

    private Step play(Frame f, long now) {
        lastPlayer = now;
        if (phase == Phase.REWARD) {
            awardSeen = false;
            phase(Phase.PLAY, now);
        }
        if (phase != Phase.PLAY) {
            phase(Phase.PLAY, now);
            return Step.waitFor("播放画面已识别，确认后开始连点");
        }
        return new Step(Kind.PLAY_TAP, new Point(f.width / 2, f.height / 2),
                null, 115, "普通播放 · 逐句点击");
    }

    private Step atRail(Rail rail, long now) {
        Event selected = rail.selected();
        if (selected == null) {
            return waitOrStop(now, 16000, "已识别活动总览，等待选中卡片稳定", "活动总览仍未识别到选中卡片");
        }
        if (selected.status() == Status.UNCERTAIN) return Step.stop("活动标记无法确定，请核对后继续");
        switch (phase) {
            case START -> phase(Phase.SELECT, now);
            case MOVING -> {
                if (sameCover(selected.cover(), movingFrom)) {
                    if (!moveSwiped && now - since >= 1550) {
                        moveSwiped = true;
                        since = now;
                        return swipeRailDown(rail, "点卡片后未切换，向下找下一期");
                    }
                    return waitOrStop(now, 9000, "等待左侧活动切换", "左侧活动未切换，请检查后继续");
                }
                phase(Phase.SELECT, now);
            }
            case RETURNING, PLAY, REWARD -> {
                if (currentEvent != null) {
                    boolean sameActivity = sameCover(selected.cover(), currentEvent);
                    if ((sameActivity && selected.status() == Status.READ) || awardSeen) completed++;
                    else unresolved++;
                    remember(currentEvent);
                    currentEvent = null;
                    if (sameActivity) return moveForward(rail, now);
                }
                phase(Phase.SELECT, now);
            }
            case OPENING -> {
                if (sameCover(selected.cover(), currentEvent) && selected.status() != Status.READ) {
                    if (openAttempts > 0 && now - since < OPEN_RECHECK_MS) {
                        return Step.waitFor("已点确定，等待活动详情打开");
                    }
                    if (openAttempts >= MAX_OPEN_ATTEMPTS) {
                        return Step.stop("已点击确定 " + MAX_OPEN_ATTEMPTS + " 次，仍在活动总览");
                    }
                    return confirmActivity(rail, now);
                }
                currentEvent = null;
                phase(Phase.SELECT, now);
            }
            case END_EDGE -> {
                if (sameCover(selected.cover(), movingFrom)) {
                    return rail.next() == null
                            ? Step.stop("已到当前活动列表末尾 · 完成 " + completed + " · 原已读 " + passed
                                    + " · 待核对 " + unresolved)
                            : move(rail, now);
                }
                phase(Phase.SELECT, now);
            }
            case SELECT -> { }
            default -> { return Step.stop("活动详情提前关闭，请重新开始扫描"); }
        }

        if (alreadyChecked(selected.cover())) {
            if (++knownInARow > processedEvents.size()) {
                return Step.stop("活动列表重复出现已检查的条目 · 完成 " + completed + " · 待核对 " + unresolved);
            }
            return moveForward(rail, now);
        }
        knownInARow = 0;
        if (selected.status() == Status.READ) {
            passed++;
            remember(selected.cover());
            return moveForward(rail, now);
        }
        currentEvent = selected.cover();
        awardSeen = false;
        attempted.clear();
        openAttempts = 0;
        return confirmActivity(rail, now);
    }

    private Step confirmActivity(Rail rail, long now) {
        phase(Phase.OPENING, now);
        openAttempts++;
        return new Step(Kind.CONFIRM_TAP, rail.confirm(), null, OPEN_RECHECK_MS,
                "点击右下角确定 · 第 " + openAttempts + " 次");
    }

    private Step moveForward(Rail rail, long now) {
        if (rail.next() == null) {
            movingFrom = rail.selected().cover();
            phase(Phase.END_EDGE, now);
            return swipeRailDown(rail, "短滑查找下方活动");
        }
        return move(rail, now);
    }

    private boolean alreadyChecked(int[] cover) {
        for (int[] prior : processedEvents) {
            if (sameCover(prior, cover)) return true;
        }
        return false;
    }

    private void remember(int[] cover) {
        if (!alreadyChecked(cover)) processedEvents.add(cover);
    }

    private Step move(Rail rail, long now) {
        movingFrom = rail.selected().cover();
        moveSwiped = false;
        phase(Phase.MOVING, now);
        return Step.tap(rail.next().tap(), 730, "选择下方活动");
    }

    private Step swipeRailDown(Rail rail, String label) {
        Point center = rail.selected().tap();
        Point upper = new Point(center.x() - 45, center.y() - 73);
        Point lower = new Point(upper.x(), center.y() + 73);
        return Step.swipe(lower, upper, label);
    }

    private static boolean sameCover(int[] first, int[] second) {
        return second != null && Vision.difference(first, second) < .068;
    }

    private Step atDetail(Detail detail, long now) {
        switch (phase) {
            case OPENING, START, PLAY -> beginScroll(Phase.BOTTOM, now);
            case REWARD -> {
                return beginReturn(now, "本期奖励已关闭，准备返回活动列表");
            }
            case STARTING -> {
                return waitOrStop(now, 55000, "等待该话进入播放", "该话未进入播放，请检查未识别的弹窗");
            }
            case RETURNING -> {
                if (returnAttempts > 0 && now - since < RETURN_RECHECK_MS) {
                    return Step.waitFor("等待返回活动列表");
                }
                if (returnAttempts >= MAX_RETURN_ATTEMPTS) {
                    return Step.stop("已尝试返回 " + MAX_RETURN_ATTEMPTS + " 次，仍在分话页。请检查左上角返回键");
                }
                since = now;
                returnAttempts++;
                return new Step(Kind.RETURN_TAP, detail.back(), null, RETURN_RECHECK_MS,
                        "点击左上角返回 · 第 " + returnAttempts + " 次");
            }
            case BOTTOM, SCAN -> { }
            default -> { return Step.stop("页面变化与活动切换不符，请重新开始扫描"); }
        }

        boolean stationary = scrollFrame != null
                && Vision.difference(scrollFrame, detail.scrollSignature()) < .015;
        sameScroll = stationary ? sameScroll + 1 : 0;
        scrollFrame = detail.scrollSignature();
        if (phase == Phase.BOTTOM) {
            if (sameScroll < 2) return scroll(detail, true);
            beginScroll(Phase.SCAN, now);
        }

        List<Episode> rows = detail.episodes();
        for (int index = rows.size() - 1; index >= 0; index--) {
            Episode row = rows.get(index);
            if (row.status() == Status.UNCERTAIN) return Step.stop("有分话标记无法区分，请检查后继续");
            if (row.status() == Status.UNREAD || row.status() == Status.SKIPPED) {
                for (int[] prior : attempted) {
                    if (Vision.difference(prior, row.title()) < .027) {
                        return Step.stop("之前打开的分话仍为未读或 SKIP，请检查播放是否完整");
                    }
                }
                attempted.add(row.title());
                checkedRequested = false;
                voiceRequested = false;
                phase(Phase.STARTING, now);
                return Step.tap(row.tap(), 860,
                        row.status() == Status.SKIPPED ? "重新观看 SKIP 分话" : "开始未读分话");
            }
        }
        if (sameScroll < 2) return scroll(detail, false);
        return beginReturn(now, "分话检查完毕，准备返回活动列表");
    }

    private Step beginReturn(long now, String message) {
        returnAttempts = 0;
        phase(Phase.RETURNING, now);
        return Step.waitFor(message);
    }

    private Step scroll(Detail detail, boolean bottom) {
        if (++scrolls > 32) return Step.stop("无法确认分话列表的边界，请检查后继续");
        int x = detail.infoX() - 243;
        Point upper = new Point(x, 343), lower = new Point(x, 670);
        return bottom ? Step.swipe(lower, upper, "定位活动最早一话")
                : Step.swipe(upper, lower, "检查后续分话");
    }
}


