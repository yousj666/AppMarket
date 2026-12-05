# Yousj Market 测试版推送（Beta Channel）

测试版不走 GitHub Releases。GitHub Releases 只发公开正式版。
测试版走应用内通道：应用启动时拉取 `https://yousj.cc/yousj-market/beta.json`，
符合条件（已登录账号 + 开了“接收测试版”开关 + 有更新的测试版 + 没点过“稍后再说”）
才弹窗；点“立即更新”走现有下载管理器下载 APK、走现有安装流程安装。

## beta.json 格式

```json
{
  "versionCode": 1000001,
  "versionName": "1.0.0-beta.1",
  "downloadUrl": "https://yousj.cc/yousj-market/beta/yousj-market-1.0.0-beta.1.apk",
  "changelog": "测试版更新日志写在这里，支持换行。",
  "size": 12345678
}
```

字段说明：

- `versionCode`（必填，整数）：必须大于用户当前已装版本的 versionCode，否则不弹窗。
- `versionName`（选填）：弹窗标题显示用，缺省显示 versionCode。
- `downloadUrl`（必填）：测试版 APK 的直链，必须是能直接下载 APK 的地址。
- `changelog`（选填）：弹窗里显示的更新日志。
- `size`（选填，字节数）：0 或缺省表示未知，下载器自行探测。

拉不到 / 超时（15 秒）/ 格式不对时应用静默跳过，不弹任何错误。

## 发布流程（人工运维步骤）

1. 打出测试版 APK。versionCode 必须比已发布的正式版和上一个测试版都大，
   否则用户侧不会弹窗。
2. 把 APK 传到服务器，放到 `yousj.cc` 的 `/yousj-market/beta/` 目录下，
   例如 `https://yousj.cc/yousj-market/beta/yousj-market-1.0.0-beta.1.apk`。
3. 按上面格式写好 `beta.json`，放到 `https://yousj.cc/yousj-market/beta.json`
   （与 APK 同站即可；本仓库根目录的 `beta.json` 只是模板，不要直接拿它当线上文件）。
4. 自测：手机上登录账号、打开设置里的“接收测试版”，重启应用，应弹出新测试版；
   点“立即更新”应开始下载，下载完走正常安装流程。
5. 测试版验证没问题后，再走正常流程发正式版到 GitHub Releases；
   正式版发布后可把 `beta.json` 撤下或把 versionCode 保持低于正式版，
   避免已升正式版的用户又被推回测试版。

## 下架 / 回滚

- 把服务器上的 `beta.json` 删掉或把 `versionCode` 改回已装版本以下，
  用户侧下次检查即不再弹窗。
- 已下载但没装的测试版 APK 按普通下载任务处理，可在“下载管理”里取消。
