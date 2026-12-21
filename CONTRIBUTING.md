# 开发与反馈 · Contributing

[中文说明](README.md) · [English build instructions](README.en.md#build)

## 代码导览 · Code map

| 文件 | 调试入口 |
| --- | --- |
| MainActivity.java | 服务状态与应用入口 |
| ReaderService.java | 截图、悬浮条、手势和暂停 |
| Vision.java | 从屏幕像素识别活动标记、播放页和奖励弹窗 |
| ReaderRun.java | 决定下一步操作、重试或暂停 |
| Playback.java | 保存和读取本地校准样本 |
| VisionTest.java | 用合成像素检查纯白、明暗反转与正常图案 |

## 实机复现

记录当前筛选条件与活动标记。分别观察对白闪白和真实奖励弹窗，确认前者继续阅读、后者点击 OK。回到列表后检查扫描方向，并用音量减键确认暂停。

## 后续计划 · Proposed work

- [ ] 为奖励连续帧确认和活动返回重试添加状态切换测试。
- [ ] 记录不同屏幕比例下的识别结果。
- [ ] 验证游戏布局变化后的手动校准流程。

Report the screen type, aspect ratio and last overlay message. Check the volume-down pause control before testing longer sessions.

## 提交修改 · Pull requests

每次聚焦一个问题，附复现步骤、修改前后的表现和已运行的测试。请勿提交签名密钥、个人设置、真实定位、账号信息或未脱敏截图。

Keep each patch focused. Include reproduction steps, expected behavior and test results. Keep credentials and personal data out of reports and commits.
