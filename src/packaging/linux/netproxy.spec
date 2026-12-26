Name: netproxy
Version: %{app_version}
Release: %{build_number}
Summary: NetProxy desktop manager and proxy service
License: GPL-3.0-only
ExclusiveArch: x86_64
Requires: systemd, shadow-utils, glibc, libstdc++, libX11, libXext, libXi, libXrender, libXtst, fontconfig, freetype, libglvnd-glx, libzstd, zlib
AutoReqProv: no
%global __os_install_post %{nil}
%global _build_id_links none

%description
NetProxy desktop manager, netproxyd and sing-box.

%install
mkdir -p "%{buildroot}"
cp -a "%{stage}/opt" "%{stage}/usr" "%{buildroot}/"

%pre
getent passwd netproxy >/dev/null || useradd -r -U -M -d /var/lib/netproxy -s /sbin/nologin netproxy || exit 1
if [ "$1" -gt 1 ]; then
    systemctl stop netproxyd.service || exit 1
fi

%post
mode=install-preserve
if [ "$1" -gt 1 ]; then mode=install-upgrade; fi
/opt/netproxy/host/bin/netproxyd "$mode" || exit 1
systemctl daemon-reload
if [ "$1" -eq 1 ]; then systemctl enable netproxyd.service; fi
if systemctl is-enabled --quiet netproxyd.service; then systemctl start netproxyd.service || exit 1; fi

%preun
if [ "$1" -eq 0 ]; then systemctl disable --now netproxyd.service || exit 1; fi

%postun
if [ "$1" -eq 0 ]; then systemctl daemon-reload; fi

%files
/opt/netproxy
/usr/lib/systemd/system/netproxyd.service
/usr/share/applications/netproxy.desktop
