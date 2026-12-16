#!/system/bin/sh
[ "$#" -eq 0 ] || exit 2
cd "${0%/*}" || exit 1
[ -x "$PWD/bin/netproxyd" ] || exit 1
NETPROXY_START=boot "$PWD/bin/netproxyd" </dev/null >/dev/null 2>&1 &
