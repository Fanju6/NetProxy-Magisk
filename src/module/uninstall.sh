#!/system/bin/sh
#######################################
# 文件: uninstall.sh
# 功能: 模块卸载清理脚本，由 Magisk/KernelSU/APatch 在卸载模块时执行，
#       优雅停止 sing-box，使 eBPF 程序、Map、TC 挂载与本地路由正常释放。
# 用法: 由管理器在卸载时自动调用，无需手动执行。
#######################################

readonly MODDIR="${0%/*}"

[ -x "$MODDIR/bin/netproxyd" ] || exit 1
"$MODDIR/bin/netproxyd" stop || exit 1
[ -d /dev/netproxy ] || exit 0
# 复用宿主与生命周期锁，不删除锁文件或可能属于新实例的状态。
exec 8>/dev/netproxy/daemon.pid.flock
flock -n 8 8>&8 || exit 1
exec 9>/dev/netproxy/service.lock.flock
flock -n 9 9>&9 || exit 1
[ ! -e /dev/netproxy/daemon.pid ] || exit 1
rm -f /dev/netproxy/service.json /dev/netproxy/wifi_state /dev/netproxy/daemon.pid.ready
rm -rf /dev/netproxy/subscriptions
