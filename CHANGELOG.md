# 更新记录 · Changelog

## [v0.8](https://github.com/lhtakagi/pjsk-story-reader/releases/tag/v0.8)

- 奖励识别同时检查标题与 OK 的明暗对比，并在连续两帧确认位置，减少剧情闪白造成的误停。
- 再次识别到对白页时可恢复推进。保留连续无语音阅读、活动向下扫描和手动校准。
- 无作者署名和头像。

The reward detector checks contrast across two frames to reduce false matches during flashes. Playback can resume when dialogue returns.

[查看发布后的代码变更 / Compare with main](https://github.com/lhtakagi/pjsk-story-reader/compare/v0.8...main)
