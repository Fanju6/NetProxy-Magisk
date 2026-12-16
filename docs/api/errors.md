# 错误码与恢复

```json
{"schema":1,"ok":false,"code":"config.conflict","message":"配置已变化","data":null}
```

| 情况 | 客户端处理 |
| --- | --- |
| 400 / 413 / 415 / 422 | 修正请求参数、大小、媒体类型或配置，查看 data.diagnostics |
| 401 | 停止重连，重新核对密钥 |
| 403 | 检查 Host、网络范围与 Origin |
| 404 / 405 | 核对版本、目标身份和方法 |
| 408 / 504 / 断线 | 写入可能已被接受，先查询实际结果 |
| 409 | revision 或核心实例变化时重读快照；繁忙时等待并核对 |
| 500 / 502 / 503 | 检查服务、日志及已持久化结果，不自动重发写操作 |

特别注意 `policy.outcome_unknown` 需要重新读取策略组；`runtime_sync_failed` 类错误应检查 data.persisted 和运行时状态，不能把它简单视为未保存。下列为常见映射，领域校验和文件不存在等情况还取决于实际错误类型。未知 code 以 HTTP 状态处理并保留 message。

<!-- api:errors -->
