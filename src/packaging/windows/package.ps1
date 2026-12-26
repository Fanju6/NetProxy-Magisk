param(
    [string]$OutputDirectory
)

$ErrorActionPreference = 'Stop'
if (![Environment]::Is64BitOperatingSystem -or [Environment]::GetEnvironmentVariable('PROCESSOR_ARCHITECTURE') -ne 'AMD64') {
    throw 'Run this build on Windows x64 with a Windows x64 JDK.'
}

function Invoke-Build($Program, [string[]]$Arguments) {
    & $Program @Arguments
    if ($LASTEXITCODE -ne 0) { throw "$Program failed ($LASTEXITCODE)." }
}

$root = (Resolve-Path "$PSScriptRoot/../../..").Path
$manager = Join-Path $root 'src/manager'
$desktop = Join-Path $manager 'desktop'
$daemon = Join-Path $root 'src/netproxyd'
$env:GOOS = 'windows'
$env:GOARCH = 'amd64'
$env:GOAMD64 = 'v1'
$env:CGO_ENABLED = '0'
$telemetry = Invoke-Build node @("$root/.github/scripts/telemetry-flags.mjs")
$version = (Get-Content "$root/VERSION" -Raw).Trim()
if ($version -notmatch '^\d+\.\d+\.\d+(-[A-Za-z0-9.-]+)?$') { throw "Invalid package version: $version" }
# MSI 只比较三段数字，末段使用与模块相同的提交数，区分同一版本的不同构建。
if ((Invoke-Build git @('-C', $root, 'rev-parse', '--is-shallow-repository')) -ne 'false') {
    throw 'MSI versioning requires a full Git checkout.'
}
$build = [int](Invoke-Build git @('-C', $root, 'rev-list', '--count', 'HEAD'))
if ($build -lt 1 -or $build -gt 65535) { throw 'Invalid MSI build number.' }
$msiVersion = ($version.Split('.')[0..1] -join '.') + ".$build"
$run = Join-Path $root ".agents/runs/windows-msi-$([DateTime]::UtcNow.ToString('yyyyMMdd-HHmmss'))-$PID"
$stage = Join-Path $run 'image'
New-Item -Path $stage -ItemType Directory -Force | Out-Null
if (!$OutputDirectory) { $OutputDirectory = Join-Path $root '.agents/artifacts' }
New-Item -Path $OutputDirectory -ItemType Directory -Force | Out-Null
$OutputDirectory = (Resolve-Path -LiteralPath $OutputDirectory).Path
$artifact = Join-Path $OutputDirectory "NetProxy_v${version}_${build}_windows_x64.msi"
if (Test-Path -LiteralPath $artifact) { throw "An installer already exists: $artifact" }

Push-Location $manager
try { Invoke-Build '.\gradlew.bat' @(':shared:desktopTest', ':desktop:createDistributable', '--build-cache', '--console=plain') }
finally { Pop-Location }
$bundledWix = if ($env:WIX) { Join-Path $env:WIX 'bin' } else { Join-Path $manager 'build/wix311' }
if (Test-Path -LiteralPath "$bundledWix/candle.exe") {
    $env:PATH = "$bundledWix;$env:PATH"
}
# 使用 WiX 3 自带的 DTF，安装前检查在当前用户会话内执行。
$sdk = @("$bundledWix/sdk", "$bundledWix/../SDK") | Where-Object { Test-Path "$_/MakeSfxCA.exe" } | Select-Object -First 1
if (!$sdk) { throw 'Missing WiX 3 SDK (MakeSfxCA).' }
$sdk = (Resolve-Path -LiteralPath $sdk).Path
$dtf = "$sdk\Microsoft.Deployment.WindowsInstaller.dll"
Invoke-Build "$env:WINDIR/Microsoft.NET/Framework64/v4.0.30319/csc.exe" @('/nologo', '/target:library', '/codepage:65001',
    "/reference:$dtf", "/out:$run\ManagerCheck.dll", "$PSScriptRoot\ManagerCheck.cs")
Invoke-Build "$sdk/MakeSfxCA.exe" @("$run\ManagerCheck.CA.dll", "$sdk\x64\sfxca.dll", "$run\ManagerCheck.dll",
    $dtf, "$PSScriptRoot\CustomAction.config")
Copy-Item -LiteralPath "$desktop/build/compose/binaries/main/app/NetProxy" -Destination $stage -Recurse

$image = Join-Path $stage 'NetProxy'
# JDK 25 的 Windows AWT 菜单缺少 UTF-8 中文映射，复用运行时自带的简体中文字体序列。
$fontConfig = Get-Content -LiteralPath "$image/runtime/lib/fontconfig.properties.src" -Raw -Encoding UTF8
if ($fontConfig -notmatch '(?m)^sequence\.allfonts\.UTF-8\.zh=') {
    if ($fontConfig -notmatch '(?m)^sequence\.dialog\.GBK=([^\r\n]+)') { throw 'Missing JDK Chinese font mapping.' }
    $fontConfig += "`nsequence.allfonts.UTF-8.zh=$($Matches[1])`n"
}
New-Item -ItemType Directory -Force -Path "$image/runtime/conf/fonts" | Out-Null
[IO.File]::WriteAllText("$image/runtime/conf/fonts/fontconfig.properties", $fontConfig)
# 新包校验时旧服务仍在运行；不同构建不覆盖同一个已加载的可执行文件。
$hostDir = Join-Path $image "app/resources/host/$build"
$defaults = Join-Path $hostDir 'defaults'
$bin = Join-Path $hostDir 'bin'
New-Item -Path $bin -ItemType Directory -Force | Out-Null
Copy-Item -LiteralPath "$root/src/defaults" -Destination $defaults -Recurse
Remove-Item -LiteralPath "$defaults/inbound/android.json", "$defaults/inbound/linux.json"

Invoke-Build go @('-C', $daemon, 'build', '-mod=readonly', '-trimpath', '-ldflags', "-s -w -X main.version=v$version -X main.build=$build $telemetry", '-o', "$bin/netproxyd.exe", './cmd/netproxyd')
$core = Invoke-Build node @("$root/.github/scripts/build-core.mjs", 'windows', "$bin/sing-box.exe")
Copy-Item -LiteralPath "$root/LICENSE","$root/NOTICE","$manager/android/src/main/assets/licenses/Scripta-LICENSE.txt" -Destination $image
$env:NETPROXY_TEST_WINDOWS_BUNDLE = $hostDir
try { Invoke-Build go @('-C', $daemon, 'test', '-count=1', '-run', '^TestWindowsBundle$', './cmd/netproxyd') }
finally { Remove-Item Env:NETPROXY_TEST_WINDOWS_BUNDLE }
Copy-Item -LiteralPath "$core/LICENSE" -Destination "$hostDir/SING-BOX-LICENSE.txt"
Copy-Item -LiteralPath "$desktop/README.md" -Destination $image

# 管理器和运行时由 Compose 生成，宿主由 MSI 单独管理，随安装、升级和卸载启停。
$hostExe = Join-Path $run 'netproxyd.exe'
Move-Item -LiteralPath "$bin/netproxyd.exe" -Destination $hostExe
Invoke-Build heat.exe @('dir', $image, '-nologo', '-ag', '-scom', '-sreg', '-srd', '-sfrag', '-dr', 'INSTALLDIR', '-cg', 'Image', '-var', 'var.Image', '-out', "$run/Image.wxs")
[xml]$imageXml = Get-Content "$run/Image.wxs" -Raw
$coreFile = $imageXml.SelectSingleNode(('//*[local-name()="File" and @Source="$(var.Image)\app\resources\host\{0}\bin\sing-box.exe"]' -f $build))
$hostDirectory = $coreFile.ParentNode.ParentNode.Id
if (!$hostDirectory) { throw 'Missing host directory in the desktop image.' }
# 将快捷方式绑定到管理器的文件组件，避免混用用户级与计算机级安装资源。
$managerFile = $imageXml.SelectSingleNode('//*[local-name()="File" and @Source="$(var.Image)\NetProxy.exe"]')
foreach ($folder in 'ProgramMenuFolder', 'DesktopFolder') {
    $link = $imageXml.CreateElement('Shortcut', $managerFile.NamespaceURI)
    $link.SetAttribute('Id', "NetProxy$folder")
    $link.SetAttribute('Directory', $folder)
    $link.SetAttribute('Name', 'NetProxy')
    $link.SetAttribute('WorkingDirectory', 'INSTALLDIR')
    $link.SetAttribute('Advertise', 'yes')
    $link.SetAttribute('Icon', 'NetProxy.ico')
    $null = $managerFile.AppendChild($link)
}
$imageXml.Save("$run/Image.wxs")
Invoke-Build candle.exe @('-nologo', '-arch', 'x64', '-ext', 'WixUtilExtension', "-dImage=$image", "-dHost=$hostExe", "-dHostDirectory=$hostDirectory",
    "-dManagerCheck=$run\ManagerCheck.CA.dll", "-dIcon=$desktop/build/icons/NetProxy.ico", "-dBanner=$desktop/build/icons/Setup.bmp", "-dManagerFile=$($managerFile.Id)", "-dVersion=$msiVersion", "-dDisplayVersion=$version",
    '-out', "$run\", "$PSScriptRoot/Product.wxs", "$PSScriptRoot/InstallerUI.wxs", "$run/Image.wxs")
Invoke-Build light.exe @('-nologo', '-ext', 'WixUtilExtension', '-ext', 'WixUIExtension', '-cultures:zh-cn',
    '-out', "$run/NetProxy-$msiVersion.msi", "$run/Product.wixobj", "$run/InstallerUI.wixobj", "$run/Image.wixobj")
$installer = New-Object -ComObject WindowsInstaller.Installer
$database = $installer.OpenDatabase("$run\NetProxy-$msiVersion.msi", 0)
# 旧版 MSI 声明为英文，升级匹配不能限定为当前安装界面的语言。
$view = $database.OpenView("SELECT `UpgradeCode`, `Language` FROM `Upgrade` WHERE `ActionProperty` = 'WIX_UPGRADE_DETECTED'")
$view.Execute()
$row = $view.Fetch()
if (!$row -or $row.StringData(1) -ne '{F78F1AF6-7DD7-4A87-930B-4C25F1A81260}' -or $row.StringData(2)) {
    throw 'MSI cannot upgrade previous installations across languages.'
}
$view = $database.OpenView('SELECT `Action`, `Condition`, `Sequence` FROM `InstallExecuteSequence`')
$view.Execute()
$sequence = @{}
while ($row = $view.Fetch()) {
    $action = $row.StringData(1)
    $sequence[$action] = $row.IntegerData(3)
    if ($action -eq 'PrepareManager' -and $row.StringData(2) -cne 'NOT UPGRADINGPRODUCTCODE AND (Installed OR WIX_UPGRADE_DETECTED)') {
        throw 'Nested uninstall must not run the manager check twice.'
    }
    if ($action -eq 'UsePackagedFiles' -and $row.StringData(2) -cne 'WIX_UPGRADE_DETECTED') {
        throw "$action must only execute on upgrade."
    }
    if ($action -in 'StopServices', 'InstallExecute', 'RemoveExistingProducts' -and $row.StringData(2)) {
        throw "$action must be unconditional for both fresh installs and upgrades (MSI 2613)."
    }
}
if ($sequence.ContainsKey('OpenManager')) { throw 'Silent installs must not launch the desktop manager.' }
$previous = 0
foreach ($action in 'FindRelatedProducts', 'UsePackagedFiles', 'CostInitialize', 'CostFinalize', 'PrepareManager', 'InstallValidate',
                    'InstallInitialize', 'StopServices', 'InstallExecute', 'RemoveExistingProducts', 'ProcessComponents',
                    'InstallFiles', 'ApplyDataMode', 'ApplyUpgrade', 'StartServices', 'InstallFinalize') {
    if ($sequence[$action] -le $previous) { throw "Missing or out-of-order MSI action: $action" }
    $previous = $sequence[$action]
}
# 不能在用户确认更新前退出管理器，也不能等到后台被停止才提示占用。
$view = $database.OpenView('SELECT `Action` FROM `InstallUISequence` ORDER BY `Sequence`')
$view.Execute()
$steps = while ($row = $view.Fetch()) { $row.StringData(1) }
if (($steps -match '^(Setup|PrepareManager|ExecuteAction)$') -join ',' -ne 'Setup,PrepareManager,ExecuteAction') {
    throw 'Missing or out-of-order manager check in the installer UI.'
}
$view = $database.OpenView("SELECT `Directory_Parent` FROM `Directory` WHERE `Directory` = 'INSTALLDIR'")
$view.Execute()
$row = $view.Fetch()
if (!$row -or $row.StringData(1) -ne 'ProgramFiles64Folder') { throw 'Unexpected MSI install directory.' }
$view = $database.OpenView('SELECT `FileName` FROM `File`')
$view.Execute()
$files = while ($row = $view.Fetch()) { ($row.StringData(1) -split '\|')[-1] }
foreach ($required in 'NetProxy.exe', 'netproxyd.exe', 'sing-box.exe', 'windows.json', 'schema.json', 'netproxy.json', 'provider.json', 'meta.json', 'config.json', 'jvm.dll', 'fontconfig.properties', 'Scripta-LICENSE.txt', 'SING-BOX-LICENSE.txt') {
    if ($required -cnotin $files) { throw "Missing MSI file: $required" }
}
foreach ($table in 'ServiceInstall', 'ServiceControl') {
    $view = $database.OpenView("SELECT * FROM $table WHERE Name = 'NetProxy'")
    $view.Execute()
    $row = $view.Fetch()
    if (!$row) { throw "Missing NetProxy in $table" }
    if ($table -eq 'ServiceInstall' -and $row.IntegerData(5) -ne 2) { throw 'Service is not automatic.' }
    if ($table -eq 'ServiceControl' -and ($row.IntegerData(3) -ne 163 -or $row.IntegerData(5) -ne 1)) {
        throw 'MSI must wait for the NetProxy service to stop before replacing files.'
    }
}
$view = $database.OpenView("SELECT Value FROM Property WHERE Property = 'MSIRESTARTMANAGERCONTROL'")
$view.Execute()
if ($view.Fetch().StringData(1) -cne 'Disable') { throw 'Restart Manager must not try to close the managed core.' }
$view = $database.OpenView("SELECT Dialog FROM Dialog WHERE Dialog = 'FilesInUse'")
$view.Execute()
if (!$view.Fetch()) { throw 'Missing installer dialog for applications still using files.' }
$view = $database.OpenView("SELECT `Target` FROM `CustomAction` WHERE `Action` = 'ApplyDataMode'")
$view.Execute()
if ($view.Fetch().StringData(1) -ne 'install-preserve') { throw 'Unsafe install mode.' }
$view = $database.OpenView("SELECT `Target` FROM `CustomAction` WHERE `Action` = 'ApplyUpgrade'")
$view.Execute()
if ($view.Fetch().StringData(1) -ne 'install-upgrade') { throw 'Missing upgrade handoff.' }
# 在临时目录试运行包内检查，验证 WiX 能加载入口。不要执行安装或接触真实管理器。
$installer.UILevel = 2
$session = $installer.OpenPackage("$run\NetProxy-$msiVersion.msi", 0)
try {
    if ($session.DoAction('UsePackagedFiles') -ne 1 -or $session.Property('REINSTALLMODE') -cne 'amus') {
        throw 'MSI upgrades must install bundled files even when their DLL versions decrease.'
    }
    foreach ($action in 'CostInitialize', 'FileCost', 'CostFinalize') {
        if ($session.DoAction($action) -ne 1) { throw "MSI preflight failed: $action" }
    }
    $session.TargetPath('INSTALLDIR') = "$run\probe\"
    if ($session.TargetPath('INSTALLDIR') -ne "$run\probe\" -or $session.DoAction('PrepareManager') -ne 1) {
        throw 'MSI manager preflight failed.'
    }
} finally {
    [void][Runtime.InteropServices.Marshal]::FinalReleaseComObject($session)
}
Copy-Item -LiteralPath "$run/NetProxy-$msiVersion.msi" -Destination $artifact
Get-FileHash -LiteralPath $artifact -Algorithm SHA256
