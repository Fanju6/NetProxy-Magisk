#!/system/bin/sh
# 文件: action.sh
# 功能: 启动模块与核心，或切换已运行模块的核心状态
# 用法: 由 Root 管理器的模块操作按钮调用
# 依赖: bin/netproxyd

cd "${0%/*}" || exit 1
NETPROXY_START=action exec "$PWD/bin/netproxyd"
