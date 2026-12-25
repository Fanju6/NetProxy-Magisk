#!/usr/bin/env bash
# 文件: src/packaging/linux/package.sh
# 功能: 构建桌面管理器、宿主和内核，生成不含用户数据的 DEB 和 RPM 安装包。
# 用法: bash src/packaging/linux/package.sh [输出目录]
# 依赖: Linux x64、JDK 25、Go、Node.js、Git、dpkg-deb、rpmbuild
set -euo pipefail
cd "$(dirname "$0")/../../.."
test "$(uname -sm)" = 'Linux x86_64'
test "$(git rev-parse --is-shallow-repository)" = false
version=$(tr -d '\r\n' < VERSION)
build=$(git rev-list --count HEAD)
out=${1:-.agents/artifacts}
mkdir -p "$out"
file="$out/NetProxy_v${version}_${build}_linux_amd64.deb"
rpm_file="${file%.deb}.rpm"
test ! -e "$rpm_file" || { echo "文件已存在: $rpm_file" >&2; exit 1; }
test ! -e "$file" || { echo "文件已存在: $file" >&2; exit 1; }
stage=$(mktemp -d)
trap 'rm -rf "$stage"' EXIT
chmod 0755 "$stage"
app="$stage/opt/netproxy"
host="$app/host"
pack=src/packaging/linux
mkdir -p "$app" "$host/bin" "$stage/DEBIAN"

(cd src/manager && sh gradlew :shared:desktopTest :desktop:createDistributable --build-cache --console=plain)
cp -a src/manager/desktop/build/compose/binaries/main/app/NetProxy/. "$app/"
cp -a src/defaults "$host/"
rm "$host/defaults/inbound/"{windows,android}.json
find "$host/defaults" -type f -exec chmod 0644 {} +
cp LICENSE NOTICE src/manager/android/src/main/assets/licenses/Scripta-LICENSE.txt "$app/"

export CGO_ENABLED=0 GOAMD64=v1
export GOTOOLCHAIN="go$(awk '/^go / {print $2; exit}' src/netproxyd/go.mod)"
telemetry=$(node .github/scripts/telemetry-flags.mjs)
go -C src/netproxyd build -mod=readonly -trimpath -buildvcs=false -pgo=auto \
  -ldflags="-s -w -buildid= -X main.version=v$version -X main.build=$build $telemetry" -o "$host/bin/netproxyd" ./cmd/netproxyd
read -r repo tag tags < <(node -e 'const s=require("./.github/resources.json").singBox; console.log(s.repo,s.currentVersion,s.buildTags.join(","))')
core=$(go -C src/netproxyd mod download -json "github.com/$repo@$tag" | node -p 'JSON.parse(require("fs").readFileSync(0)).Dir')
go -C "$core" build -mod=readonly -trimpath -buildvcs=false -tags "$tags" \
  -ldflags="-checklinkname=0 -s -w -X github.com/sagernet/sing-box/constant.Version=${tag#v}" -o "$host/bin/sing-box" ./cmd/sing-box
cp "$core/LICENSE" "$host/SING-BOX-LICENSE.txt"
install -Dm644 "$pack/netproxyd.service" "$stage/usr/lib/systemd/system/netproxyd.service"
install -Dm644 "$pack/netproxy.desktop" "$stage/usr/share/applications/netproxy.desktop"
install -m755 "$pack"/{postinst,prerm,postrm} "$stage/DEBIAN/"
# Debian 用 ~ 排序预发布版，使 alpha、beta 均早于同版本正式版。
printf '%s\n' 'Package: netproxy' "Version: ${version/-/\~}-$build" 'Architecture: amd64' \
  'Maintainer: NetProxy <Fanju6@users.noreply.github.com>' \
  'Depends: adduser, init-system-helpers, systemd, libc6, libstdc++6, libx11-6, libxext6, libxi6, libxrender1, libxtst6, libfontconfig1, libfreetype6, libgl1, libzstd1, zlib1g' \
  'Description: NetProxy desktop manager and proxy service' > "$stage/DEBIAN/control"
dpkg-deb --root-owner-group -Zxz -z4 --build "$stage" "$file"
bash tests/linux_package_test.sh "$file"
rpmbuild -bb --define "_topdir $stage/rpmbuild" --define "stage $stage" \
  --define "app_version ${version/-/\~}" --define "build_number $build" "$pack/netproxy.spec"
cp "$stage"/rpmbuild/RPMS/x86_64/*.rpm "$rpm_file"
rpmkeys --checksig "$rpm_file"
rpm -qpl "$rpm_file" > "$stage/rpm-files"
for entry in /opt/netproxy/{bin/NetProxy,host/bin/{sing-box,netproxyd}} /usr/lib/systemd/system/netproxyd.service; do
  grep -Fxq "$entry" "$stage/rpm-files"
done
sha256sum "$file" "$rpm_file"
