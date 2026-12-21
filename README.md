# 舞台剧情助手 · PJSK Story Reader

[![Android CI](https://github.com/lhtakagi/pjsk-story-reader/actions/workflows/android.yml/badge.svg)](https://github.com/lhtakagi/pjsk-story-reader/actions/workflows/android.yml) [![v0.8](https://img.shields.io/badge/release-v0.8-176c65)](https://github.com/lhtakagi/pjsk-story-reader/releases/tag/v0.8) [![APK downloads](https://img.shields.io/github/downloads/lhtakagi/pjsk-story-reader/v0.8/StoryReader-0.8.apk?label=APK%20downloads)](https://github.com/lhtakagi/pjsk-story-reader/releases/tag/v0.8)

为《初音未来：缤纷舞台》国服的活动剧情设计。识别未读和跳过的分话，用无语音连续播放推进对白，看完后继续查找下一期。

**[下载 v0.8 无水印版 APK](https://github.com/lhtakagi/pjsk-story-reader/releases/download/v0.8/StoryReader-0.8.apk)** · [English](README.en.md) · [反馈问题](https://github.com/lhtakagi/pjsk-story-reader/issues/new/choose) · [更新记录](CHANGELOG.md) · [架构与计划](CONTRIBUTING.md)

**Android 11+**　|　Java 17 · 无障碍服务 · 本地识别

> 首次使用请留意悬浮条。按音量减键可暂停。无障碍服务可以读取屏幕和模拟触控，仅在了解权限用途后开启。用完可在系统无障碍设置中关闭。

适用于 Android 11 或以上版本的《初音未来：缤纷舞台》国服（`com.hermes.mk`）。当前识别以提供的横屏活动剧情界面为样本，扫描当前组合和筛选条件下的活动列表。可在游戏里选「组合 → 全部」，再从活动列表开始。游戏更新、画面比例或界面布局变化后，可能需要调整预置识别。

## 安装与校准

1. 安装 `StoryReader-0.8.apk`，打开「舞台剧情助手」，在 Android 系统无障碍设置中启用同名服务。如果系统拦截侧载应用的无障碍开关，检查该应用的系统信息页是否提供「允许受限设置」。
2. 打开活动列表，点「剧情助手 → 开始」或「向下扫描」，从当前选中的活动往下查找。如果已经打开一话并能看到对白，点「播放当前话」就能直接开始。助手默认识别播放页右上角白底三点，悬浮条会显示当前状态和已发出的对白点击次数。
3. 如果播放页样式不同，点「校准播放」。框选一个只在播放页出现、始终位于同一位置的固定标记，再点右上角「保存」。可以拖动框选，也可以依次轻点两个对角。优先选择有实色底的标记。
4. 助手会连续两次核对「已领取以下道具」弹窗，再点击「OK」。剧情闪屏后，重新看到对白页就会继续。若遇到其他样式，可用「校准奖励」框选标题，再在截图里标出关闭位置并保存。
5. 暂停用底部「暂停」或音量减键。可点「继续」恢复。手动切换页面后，可在列表里点「向下扫描」，或在对白画面点「播放当前话」。

## 行为

- 左侧活动有黄标时跳过。选中红标或无标活动后点右下角「确定」。如果仍停在同一期总览，最多尝试三次。进入分话页后，定位到最早一话，并检查分话列表的红色感叹号和青色 `SKIP`。
- 识别开始弹窗后确认已勾选「连续观看后续剧情」，点「无语音」。对白点击的横纵偏移各自不超过屏幕短边的约 3%，其他按钮只在识别中心附近微调。对白点击完成后等待 115 毫秒，达到系统截图间隔后再识别下一帧。
- 本期完成后，助手确认分话页并点击左上角返回。若仍停在分话页，最多尝试三次。识别到活动总览后，继续向下跳过黄标活动。点下一张卡片后若选中项没变，会在左侧列表短滑一次。看不到下方卡片时也会先短滑确认。缺少完成证据的活动记入「待核对」。
- 切出游戏、锁屏、点击暂停、识别长时间停滞或截图失败会停止触控。截图仅在本机处理，校准只保存所选标记的小块像素样本和关闭按钮位置。
- 本版针对样图中的活动剧情，适配范围由游戏当前筛选和已开放的分话决定。主线剧情、卡牌剧情和区域对话使用不同界面。

## 从源码构建

在 Android Studio 打开本目录，使用 JDK 17、Android SDK Platform 35 和 Gradle 8.13 构建 `assembleDebug`。Windows 也可运行 `build-apk.ps1`，参数 `-Jdk`、`-Platform`、`-BuildTools` 分别指向 JDK 17、包含 `android.jar` 的平台目录和 Build Tools 35.0.0 的目录。

预置模板保存在 `app/src/main/assets/activity-ui.dat`，包含活动页、分话页、开始弹窗和播放页所需的图标与文字的下采样像素。也可以在设备上添加自定义播放和奖励模板。

## 自动检查

[Android CI](https://github.com/lhtakagi/pjsk-story-reader/actions/workflows/android.yml) 在代码或构建配置变更及拉取请求中运行单元测试、构建调试包。临时产物保留 7 天，签名可能与发布版不同。日常安装请使用上方的 Release 链接。
