# 舞台剧情助手 · PJSK Story Reader

[![Android CI](https://github.com/lhtakagi/pjsk-story-reader/actions/workflows/android.yml/badge.svg)](https://github.com/lhtakagi/pjsk-story-reader/actions/workflows/android.yml) [![v0.8](https://img.shields.io/badge/release-v0.8-176c65)](https://github.com/lhtakagi/pjsk-story-reader/releases/tag/v0.8) [![APK downloads](https://img.shields.io/github/downloads/lhtakagi/pjsk-story-reader/v0.8/StoryReader-0.8.apk?label=APK%20downloads)](https://github.com/lhtakagi/pjsk-story-reader/releases/tag/v0.8)

**[Download v0.8 APK](https://github.com/lhtakagi/pjsk-story-reader/releases/download/v0.8/StoryReader-0.8.apk)** · [中文](README.md) · [Report a bug](https://github.com/lhtakagi/pjsk-story-reader/issues/new/choose) · [Changelog](CHANGELOG.md) · [Contributing](CONTRIBUTING.md)

An Android 11+ helper for event stories in the mainland Chinese edition of Project SEKAI (`com.hermes.mk`). The interface is in Chinese. This release has no author label or avatar.

## Read event stories

1. Install the APK. Enable 舞台剧情助手 in Android Accessibility settings only if you understand the screen capture and gesture permissions.
2. Open the game's event list. Select 组合 → 全部 for all groups. Tap 开始 or 向下扫描 in the overlay. The scan starts at the current selection and respects filters.
3. The helper passes over yellow completion badges and checks red or unmarked events for unread or SKIP episodes. It selects continuous playback without voice, advances dialogue, confirms recognized rewards and returns to the list.
4. Tap 暂停 or press volume down to pause. Tap 继续 to resume. If already in dialogue, choose 播放当前话.

## Calibration and privacy

For a changed player layout, select 校准播放, mark a stable icon and tap 保存. For rewards, use 校准奖励 to mark the title and the close target. Changes in aspect ratio or game UI can affect detection. Main stories and card stories use different layouts.

Screens are processed locally. Calibration stores selected pixel samples and target positions. Leaving the game or locking the screen stops gestures. Disable the service in Android settings when finished.

## Build

Use JDK 17, Android SDK 35 and Gradle 8.13. Run `gradle :app:testDebugUnitTest :app:assembleDebug` from the repository root.

Find the debug build in `app/build/outputs/apk/debug/`. CI artifacts expire after seven days and may have different signatures from the published APK.
