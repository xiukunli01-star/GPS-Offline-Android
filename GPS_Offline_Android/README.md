# GPS Offline Android

Android 独立版：GPS/GNSS 定位、MBTiles 离线地图、IP 查询/变化记录/可选上传。

## 当前版本说明
这是可构建的 Android Studio 项目源码，不是已经在真实手机上编译和实机验收的 APK。此环境没有 Android SDK/Gradle 构建环境，因此不能声称 APK 已经生成或测试通过。

## 功能
- 前台实时 GPS 定位：纬度、经度、精度、海拔、速度、方向。
- MBTiles 栅格离线地图导入与显示（支持常见 PNG/JPEG 瓦片）。
- 获取局域网 IPv4 地址。
- 联网时通过 HTTPS 查询公网 IP；网络断开时不伪造公网 IP。
- IP 变化本地记录到 SQLite。
- 可配置 HTTPS 上传地址，手动上传或开启 IP 变化自动上传。
- 默认不开启自动上传；上传内容包含公网 IP、局域网 IP、记录时间和设备随机安装 ID，不上传 GPS 坐标。
- 所有历史记录保存在本机。

## 构建
要求：Android Studio、JDK 17、Android SDK 35。打开本目录，等待 Gradle 同步，然后 Build > Build Bundle(s) / APK(s) > Build APK(s)。
命令行：`gradle assembleDebug`
APK 输出：`app/build/outputs/apk/debug/app-debug.apk`

首次构建需要联网下载 Gradle/Android 插件依赖。依赖缓存完成后可尝试离线构建。

## 使用
1. 安装并打开应用，允许“使用应用时”定位权限。
2. 到室外开阔处等待 GNSS 定位。GPS 需要设备具备 GNSS 硬件；室内/地下可能无定位。
3. 导入栅格 `.mbtiles` 文件。地图文件需要事先合法取得，项目不附带地图数据。
4. 公网 IP 查询需要互联网；局域网 IP 在连接 Wi-Fi/移动网络时可能可用。
5. 若要上传，填入你自己控制的 HTTPS 接收端 URL，点击保存，再手动上传或开启自动上传。不要填写不可信的第三方地址。

## 上传接口约定
应用向配置的 URL 发送 HTTP POST，Content-Type: application/json。
示例 JSON：
```json
{
  "install_id": "随机安装标识",
  "public_ip": "203.0.113.10",
  "local_ip": "192.168.1.20",
  "observed_at": "2026-01-01T12:00:00Z"
}
```
服务端应使用 HTTPS、鉴权、限流并妥善保护日志。此项目不内置任何服务器，也不自动上传 GPS 位置。

## 离线地图
MBTiles 使用标准 `tiles` 表：`zoom_level, tile_column, tile_row, tile_data`。MBTiles 行号采用 TMS，需要翻转为 XYZ。当前版本以设备 GPS 为地图中心，绘制中心附近瓦片；支持基础缩放按钮。矢量 PBF MBTiles 暂不支持。

## 隐私与运行限制
- IP 地址属于网络标识信息；自动上传默认关闭，必须由用户主动启用。
- 公网 IP 依赖网络查询服务，不能离线获取。
- 当前版本在应用前台运行时持续定位/监测。关闭应用后不保证持续后台监测；如需后台持续运行，后续需实现 Android 前台服务并显示常驻通知。
