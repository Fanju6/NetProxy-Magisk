# 全局设置与配置文件

先选对配置，再改参数。以下路径都相对于[各平台的数据目录](/guide/maintenance#安装位置和用户数据)，不是安装程序所在目录。

- `config/netproxy.json`：全局偏好。在「服务与更新」改自启和管理 API；在「网络匹配」改 Wi-Fi 策略；在「流量统计」改记录开关。
- [config/singbox/inbound.json](/config/inbound)：在「入站设置」改入站后端、接管范围和应用名单。
- [config/singbox/config.json](/config/singbox)：在「内核配置」改 DNS、路由、出站和内核 API。「代理规则」和策略组编辑器修改的也是这份文件。
- `data/catalog/`：在「资源」管理节点和订阅。

`runtime/config.json` 是运行时生成物，只用来核对结果，不要直接编辑。

## netproxy.json

以下为全新安装的默认值。更新保留的文件不一定与示例相同。

```json
{
  "auto_start": false,
  "traffic_statistics": true,
  "api": {
    "listen": "127.0.0.1:9090",
    "secret": "NETPROXY",
    "allow_origins": []
  },
  "wifi": {
    "enabled": false,
    "mode": "blacklist",
    "blacklist": [],
    "whitelist": [],
    "proxy_on_non_wifi": true
  }
}
```

| 字段 | 含义 |
| --- | --- |
| `auto_start` | 后台启动时是否同时启动代理。不立即改变正在运行的服务 |
| `traffic_statistics` | 是否记录[流量统计](/guide/activity)。修改立即生效，不清除历史 |
| `api.listen` | 监听 IP 与端口，不含协议。客户端连接时要加 `http://` |
| `api.secret` | 管理 API 的 Bearer 密钥，独立于两个内核接口 |
| `api.allow_origins` | 允许的网页来源。空数组表示全部允许，详见[管理地址与密钥](/config/http-api) |
| `wifi.enabled` | 开启[网络匹配](/guide/wifi-policy)。关闭后保留名单 |
| `wifi.mode` | `blacklist` 命中时直连；`whitelist` 未命中时直连 |
| `wifi.blacklist`、`wifi.whitelist` | 独立的 SSID 数组。每项 1 至 32 个 UTF-8 字节，不含控制字符 |
| `wifi.proxy_on_non_wifi` | 开启匹配时，非 Wi-Fi 网络使用默认模式（`true`）或直连（`false`） |

## 修改与检查

推荐在管理器里按项保存。直接改磁盘文件前先备份并停止后台，保留文件权限，避免与后台同时写入。

第三方客户端先用 `GET /api/v1/configs` 查询目标。`netproxy` 表示整份文件；单项使用 `netproxy/api`、`netproxy/wifi`、`netproxy/auto_start` 或 `netproxy/traffic_statistics`。例如关闭自启时，分区内容为 `{"auto_start":false}`，不能传空对象或附带其他分区。

使用读取该目标时取得的 `revision` 校验和保存。遇到 `config.conflict` 应重新读取并比较，不能直接拿新版本号覆盖。见 [API 配置写入示例](/api/#修改配置)。
