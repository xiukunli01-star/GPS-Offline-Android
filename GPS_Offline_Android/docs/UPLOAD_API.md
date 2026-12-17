# 上传接口说明

客户端仅向用户配置的 HTTPS URL 发送 POST JSON，不包含 GPS 坐标。

字段：
- install_id：随机生成的安装标识
- public_ip：公网出口 IP
- local_ip：局域网 IPv4
- observed_at：UTC 时间

服务端建议：
- 强制 HTTPS
- 增加 API token 或其他鉴权（当前示例客户端未实现 token，可按你的服务端方案扩展）
- 限流并校验 JSON
- 设置日志保留期限
- 不要把公网 IP 当作精确地理位置
