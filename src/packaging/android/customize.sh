#!/system/bin/sh
#######################################
# 文件: customize.sh
# 功能: 自动识别已有数据、准备模块，在安装器结束后热切换模块目录。
# 用法: 由模块管理器加载；--apply-update 仅供本脚本后台提交使用。
# 依赖: 管理器 ui_print/grep_prop、BusyBox、Android su/pm。
#######################################

SKIPUNZIP=1
umask 077
readonly MODULE_ID=netproxy
readonly USER_HOME=/data/adb/netproxy
readonly EXECUTABLE_FILES="bin/sing-box bin/netproxyd action.sh service.sh uninstall.sh"

INSTALL_MODE=fresh
LIVE_DIR=/data/adb/modules/netproxy
PROXY_WAS_RUNNING=false
SERVICE_STOPPED=false
BACKGROUND=false

if [ "${1:-}" = --apply-update ]; then
  [ "$#" -eq 5 ] || exit 2
  BACKGROUND=true
  INSTALLER_PID="$2"
  MODPATH="$3"
  LIVE_DIR="$4"
  INSTALL_MODE="$5"
fi

# 参数: $1 标题。
# 返回: 0=已输出。
print_title() {
  ui_print ""
  ui_print "━━━━━━━━━━━━━━━━━━━━━━━━━"
  ui_print "  $1"
  ui_print "━━━━━━━━━━━━━━━━━━━━━━━━━"
  ui_print ""
}

# 参数: $1 提示。
# 返回: 0=已输出。
print_step() { ui_print "▶ $1"; }
# 参数: $1 提示。
# 返回: 0=已输出。
print_ok() { ui_print "  ✓ $1"; }
# 参数: $1 提示。
# 返回: 0=已输出。
print_warn() { ui_print "  ⚠ $1"; }
# 参数: $1 提示。
# 返回: 0=已输出。
print_error() { ui_print "  ✗ $1"; }

# 参数: 无。
# 返回: 0=程序与用户数据分离，1=存在未完成的安装或不安全的目录。
check_install_dirs() {
  [ ! -L "$USER_HOME" ] && [ ! -L "$LIVE_DIR" ] || return 1
  [ ! -d "$LIVE_DIR/.home" ] || { ui_print "上次安装尚未完成，请先启动宿主"; return 1; }
  if [ -e "$LIVE_DIR/config" ] || [ -e "$LIVE_DIR/data" ]; then
    ui_print "程序目录包含用户数据，请先备份、卸载并重启后全新安装"
    return 1
  fi
}

# 参数: 无。
# 返回: 0=自动选择首次安装或保留数据，1=数据路径异常。
choose_install_mode() {
  if [ -d "$USER_HOME" ]; then
    INSTALL_MODE=preserve
    print_step "保留现有数据"
  elif [ ! -e "$USER_HOME" ] && [ ! -L "$USER_HOME" ]; then
    INSTALL_MODE=fresh
    print_step "全新安装"
  else
    return 1
  fi
}

#######################################
# 参数: $1 目录，$2 目录权限，$3 文件权限。
# 返回: 0=成功，1=失败。
#######################################
set_directory_permissions() {
  [ -d "$1" ] || return 0
  find "$1" -type d -exec chmod "$2" {} + \
    && find "$1" -type f -exec chmod "$3" {} +
}

# 参数: 无。
# 返回: 0=成功，1=权限设置失败。
set_permissions() {
  chown -R 0:0 "$MODPATH" && chcon -R u:object_r:system_file:s0 "$MODPATH" || return 1
  local entry
  for entry in .home tmp; do
    set_directory_permissions "$MODPATH/$entry" 0700 0600 || return 1
  done
  # 不能先把用户配置设为公开可读，再收紧权限；中途失败会暴露凭据。
  find "$MODPATH" \( -path "$MODPATH/.home" -o -path "$MODPATH/tmp" \) -prune \
    -o -type d -exec chmod 0755 {} + -o -type f -exec chmod 0644 {} + || return 1
  for entry in $EXECUTABLE_FILES; do
    [ ! -f "$MODPATH/$entry" ] || chmod 0755 "$MODPATH/$entry" || return 1
  done
}

# 参数: 无。
# 返回: 0=完整安装包，1=缺少程序或初始资源。
validate_stage() {
  grep -qx "id=$MODULE_ID" "$MODPATH/module.prop" || return 1
  local entry
  for entry in bin/netproxyd bin/sing-box bin/android-platform.dex service.sh \
    defaults/config/schema.json defaults/config/netproxy.json defaults/inbound/android.json defaults/config/singbox/config.json \
    defaults/data/catalog/default/meta.json defaults/data/catalog/default/provider.json; do
    [ -s "$MODPATH/$entry" ] || return 1
  done
  [ -d "$MODPATH/defaults/rules/remote" ]
}

# 参数: 无。
# 返回: 0=已停服或没有安装，1=停止失败。
#######################################
stop_proxy_if_running() {
  if [ ! -x "$LIVE_DIR/bin/netproxyd" ]; then
    # 仅首次安装的空占位目录可以跳过停服。
    [ ! -e "$LIVE_DIR/bin" ] && [ ! -e "$LIVE_DIR/data" ]
    return $?
  fi
  if pidof -s "$LIVE_DIR/bin/sing-box" >/dev/null 2>&1; then
    PROXY_WAS_RUNNING=true
  fi
  # Worker 可能独立运行；即使核心已停止，也必须确认调度进程已退出。
  SERVICE_STOPPED=true
  "$LIVE_DIR/bin/netproxyd" stop >/dev/null 2>&1
}

# 参数: 无。
# 返回: 0=成功或无需恢复，1=恢复失败。
restore_live_service() {
  [ "$SERVICE_STOPPED" = true ] || return 0
  local mode=idle
  [ "$PROXY_WAS_RUNNING" != true ] || mode=resume
  [ ! -s /dev/netproxy/daemon.pid.ready ] || return 1
  su -c "cd '$LIVE_DIR' && (NETPROXY_START=$mode '$LIVE_DIR/bin/netproxyd' </dev/null >/dev/null 2>&1 &)" || return 1
  local tries=0 pid
  while [ "$tries" -lt 30 ]; do
    tries=$((tries + 1))
    sleep 1
    pid="$(cat /dev/netproxy/daemon.pid.ready 2>/dev/null)" || continue
    [ -n "$pid" ] && [ "$pid" = "$(cat /dev/netproxy/daemon.pid 2>/dev/null)" ] && return 0
  done
  return 1
}

#######################################
# 参数: 无。
# 返回: 0=保留原目录，或已原子准备好安装或重置所需的候选数据。
prepare_home() {
  [ -x "$MODPATH/bin/netproxyd" ] || return 1
  MODPATH="$MODPATH" NETPROXY_HOME="$USER_HOME" "$MODPATH/bin/netproxyd" "install-stage-$INSTALL_MODE" || return 1
  if [ "$INSTALL_MODE" = preserve ]; then
    verify_home
  else
    verify_home "$MODPATH/.home.pending" || return 1
    MODPATH="$MODPATH" "$MODPATH/bin/netproxyd" install-commit-stage
  fi
}

# 参数: $1 可选，指定替换前需复验的候选数据目录。
# 返回: 0=新程序可以加载候选数据。check 自行获取生命周期、配置和分组锁。
verify_home() {
  local target="$USER_HOME"
  [ ! -d "$MODPATH/.home" ] || target="$MODPATH/.home"
  NETPROXY_HOME="${1:-$target}" NETPROXY_STATE_DIR="$MODPATH/tmp/check-state" "$MODPATH/bin/netproxyd" check
}

# 参数: 锁文件列表、--、持锁回调。
# 返回: 0=成功，非零=锁忙或操作失败。
#######################################
with_catalog_group_locks() (
  [ "$1" != -- ] || { shift; "$@"; exit "$?"; }
  exec 4>"$1"
  flock -n 4 4>&4 || exit 1
  shift
  # 每层父 Shell 保留一个文件描述符，覆盖整个快照与目录切换。
  with_catalog_group_locks "$@"
)

# 参数: $@ 持锁回调。
# 返回: 0=成功，非零=根锁忙或操作失败。
with_catalog_root_lock() {
  flock -n 5 5>&5 || return 1
  "$@"
}

#######################################
# 参数: $@ 持锁期间执行的函数。
# 返回: 0=成功，非零=锁忙或操作失败。
#######################################
with_user_data_locks() (
  [ -d "$USER_HOME" ] || { "$@"; exit "$?"; }
  # 与 Go 使用同一 inode 和固定顺序；不能通过删除锁文件解除互斥。
  mkdir -p /dev/netproxy || exit 1
  exec 9>/dev/netproxy/service.lock.flock
  # mksh 默认关闭外部命令的额外描述符，必须显式重定向传给 flock。
  flock -n 9 9>&9 || exit 1
  mkdir -p "$USER_HOME/config/singbox" || exit 1
  exec 7>"$USER_HOME/config/netproxy.json.lock"
  flock -n 7 7>&7 || exit 1
  exec 6>"$USER_HOME/config/singbox/config.json.lock"
  flock -n 6 6>&6 || exit 1
  exec 8>"$USER_HOME/config/singbox/inbound.json.lock"
  flock -n 8 8>&8 || exit 1
  exec 3>/dev/netproxy/telemetry.lock.flock
  flock -n 3 3>&3 || exit 1
  local digest file
  digest="$(printf '%s\000root' "$USER_HOME/data/catalog" | sha256sum | cut -c1-16)"
  [ "${#digest}" -eq 16 ] || exit 1
  CATALOG_LOCK="data/.catalog.netproxy-$digest.lock"
  exec 5>"$USER_HOME/$CATALOG_LOCK"
  set -- -- with_catalog_root_lock "$@"
  for file in "$USER_HOME/data"/.catalog.netproxy-*.lock; do
    [ "$file" = "$USER_HOME/$CATALOG_LOCK" ] || set -- "$file" "$@"
  done
  # 分组锁先于根锁；任一锁忙立即中止，不与仍在运行的命令互相等待。
  with_catalog_group_locks "$@"
)

# 参数: 无。
# 返回: 0=当前事务已恢复且快照完成，1=失败。
synchronize_user_data() {
  with_user_data_locks prepare_home
}

#######################################
# 参数: 透传 su 参数。
# 返回: exec 后由 root Shell 决定。
#######################################
launch_detached_root_shell() {
  if command -v setsid >/dev/null 2>&1; then exec setsid nohup su "$@"; fi
  exec nohup su "$@"
}

# 参数: $1 级别，$2 结果，$3 错误码，$4 固定消息。
# 返回: 0=完成。
write_log() {
  [ ! -L "$USER_HOME" ] && [ ! -L "$LIVE_DIR" ] || return 0
  local logs="$USER_HOME/logs"
  [ ! -d "$LIVE_DIR/.home" ] || logs="$LIVE_DIR/.home/logs"
  [ -d "$(dirname "$logs")" ] || return 0
  mkdir -p "$logs" 2>/dev/null || return 0
  printf '[%s] [%s] [module] [module.update] [%s] [%s] %s\n' \
    "$(date '+%Y-%m-%d %H:%M:%S')" "$1" "$2" "$3" "$4" >> "$logs/service.log" 2>/dev/null || true
}

#######################################
# 参数: 无。
# 返回: 0=已切换，1=失败。普通升级只切换程序，不搬运用户数据。
commit_hot_update() (
  local backup_dir="$(dirname "$LIVE_DIR")/.netproxy.install-backup.$$"
  mkdir -p /dev/netproxy || return 1
  exec 7>/dev/netproxy/daemon.pid.flock
  flock -n 7 7>&7 || return 1
  synchronize_user_data && set_permissions || return 1
  [ ! -e "$backup_dir" ] || return 1
  rm -f "$MODPATH/update" || return 1
  mv "$LIVE_DIR" "$backup_dir" || return 1
  if ! mv "$MODPATH" "$LIVE_DIR"; then
    mv "$backup_dir" "$LIVE_DIR" || write_log ERROR failed module.restore_failed "模块目录恢复失败，请勿重启并检查安装目录"
    return 1
  fi
  rm -rf "$backup_dir" || write_log WARN failed module.backup_cleanup_failed "安装备份未能删除，新版本已应用"
)

#######################################
# 参数: 无。
# 返回: 0=完成，1=热切换未完成，保留管理器更新路径。
#######################################
apply_hot_update() {
  local elapsed=0
  case "$INSTALL_MODE" in preserve|nodes|fresh) ;; *) return 1 ;; esac
  while [ -d "/proc/$INSTALLER_PID" ] || [ ! -f "$LIVE_DIR/update" ]; do
    [ "$elapsed" -lt 60 ] || return 1
    sleep 1
    elapsed=$((elapsed + 1))
  done
  # 管理器在 customize.sh 返回后仍会复制 module.prop 并写入 update。
  sleep 3
  check_install_dirs && [ -f "$LIVE_DIR/update" ] && validate_stage || return 1
  stop_proxy_if_running || return 1
  commit_hot_update || return 1
  write_log INFO success - "后台热更新已完成，无需重启设备"
  SERVICE_STOPPED=true
  restore_live_service || write_log WARN failed service.restore_failed "新版已应用，守护进程未确认就绪，请在管理器中检查"
}

# 参数: 无。
# 返回: 0=已安排，1=无法启动后台 Shell。
schedule_hot_update() {
  command -v su >/dev/null 2>&1 || return 1
  # stdin 持有脚本内容，安装器删除 customize.sh 或临时目录不影响后台提交。
  (launch_detached_root_shell -c "/system/bin/sh -s -- --apply-update '$$' '$MODPATH' '$LIVE_DIR' '$INSTALL_MODE'" \
    < "$MODPATH/customize.sh") >/dev/null 2>&1 &
}

# 参数: 无。
# 返回: 0=完成（APK 安装失败不阻塞），1=包损坏、APK 清理失败。
install_bundled_manager() {
  local install_output
  print_title "安装 NetProxy 管理器"
  if [ ! -s "$MODPATH/NetProxy.apk" ]; then
    print_error "安装包缺少 NetProxy 管理器 APK"
    return 1
  fi
  # PackageManager 经 Binder 接收输出描述符，不能直接写入安装器的 system_file 日志。
  if install_output="$(pm install -r "$MODPATH/NetProxy.apk" < /dev/null 2>&1)"; then
    print_ok "管理器安装成功"
  else
    print_warn "管理器安装失败，模块安装继续；未卸载或清除现有应用"
    ui_print "  $install_output"
  fi
  rm -f "$MODPATH/NetProxy.apk"
}

# 参数: 无。
# 返回: 安装退出码；清理临时文件。
finish_install() {
  local result="$?"
  trap - EXIT HUP INT TERM
  [ ! -d "${INSTALL_TMP:-}" ] || rm -rf "$INSTALL_TMP"
  return "$result"
}

check_install_dirs || exit 1
if [ "$BACKGROUND" = true ]; then
  if ! apply_hot_update; then
    write_log WARN failed module.update_failed "后台热更新未提交，保留暂存模块，由管理器下次开机处理"
    restore_live_service || write_log WARN failed service.restore_failed "安装前的守护进程未确认就绪"
    exit 1
  fi
  exit 0
fi

# Recovery 可以直接写入空的最终目录；升级仍必须使用独立暂存目录。
[ -d "$MODPATH" ] || exit 1
if [ "$(cd "$MODPATH" && pwd -P)" = "$LIVE_DIR" ]; then
  [ "${BOOTMODE:-false}" != true ] && [ ! -f "$LIVE_DIR/module.prop" ] || exit 1
fi
[ ! -L "$MODPATH/tmp" ] && mkdir -p "$MODPATH/tmp" && chmod 0700 "$MODPATH/tmp" || exit 1
INSTALL_TMP="$(mktemp -d "$MODPATH/tmp/install-XXXXXX")" || exit 1
trap finish_install EXIT
trap 'exit 1' HUP INT TERM
unzip -o "$ZIPFILE" module.prop -d "$INSTALL_TMP" >/dev/null 2>&1 || exit 1
grep -qx "id=$MODULE_ID" "$INSTALL_TMP/module.prop" || exit 1
print_title "NetProxy - sing-box 透明代理"
ui_print "  版本: $(grep_prop version "$INSTALL_TMP/module.prop")"
choose_install_mode || exit 1
print_title "准备安装"
print_step "解压与校验安装包..."
unzip -o "$ZIPFILE" -x 'META-INF/*' -d "$MODPATH" >/dev/null 2>&1 \
  && [ -s "$MODPATH/NetProxy.apk" ] && validate_stage && set_permissions \
  || { print_error "安装包或权限检查失败"; exit 1; }
install_bundled_manager || { print_error "管理器安装步骤失败"; exit 1; }
print_title "安装模块"
ui_print "  安装完成前请勿修改模块配置、节点或订阅"
synchronize_user_data && set_permissions || { print_error "保留用户数据或权限设置失败"; exit 1; }
if [ "${BOOTMODE:-false}" = true ]; then
  verify_home > "$INSTALL_TMP/check.log" 2>&1 \
    || { print_error "配置检查失败，未替换当前模块；请检查安装模式与当前配置"; exit 1; }
  print_ok "模块配置检查通过"
fi

finish_install
INSTALL_TMP=
print_title "安装完成"
# 首装时框架可能在本脚本返回后才创建正式目录，由后台等待 update 标记。
if [ "${BOOTMODE:-false}" = true ] && schedule_hot_update; then
  ui_print "  正在后台应用新版本，请稍候，无需立即重启"
  ui_print "  若未生效，重启设备后由模块管理器应用"
else
  ui_print "  请重启设备应用新版本"
fi
