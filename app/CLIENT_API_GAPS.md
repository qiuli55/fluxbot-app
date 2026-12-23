# Flux Bot Android 接口待对齐

1. `POST /flux-links/claim` 的请求字段 `invite, client_request_id` 需在冻结契约中确认。当前依赖登录态确定 Bot 和所有者，不把邀请发送到普通聊天。
2. `remind_later` 没有路径、时间、幂等键或读回协议。Android 只展示待联调的禁用入口。
3. 撤权后的工作卡读回格式需要冻结。当前处理 `sync=revoked` 或 `revoked=true` 的完整新版本，清除正文、结果和打开动作，并保留版本墓碑拒绝迟到快照。
4. 未安装 Flux 时的 Web 只读回跳地址尚未提供。Android 在无处理 Activity 时提示前往已安装 Flux 的设备，不伪造成功跳转。
