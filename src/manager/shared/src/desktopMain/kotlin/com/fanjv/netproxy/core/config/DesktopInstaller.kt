package com.fanjv.netproxy.core.config

import java.awt.Desktop
import java.io.File

fun desktopInstaller(exit: () -> Unit): ReleaseInstaller? {
    val target = when {
        System.getProperty("os.name").startsWith("Windows") -> ReleasePackage.Windows
        File("/var/lib/dpkg/info/netproxy.list").isFile -> ReleasePackage.Debian
        File("/usr/bin/rpm").isFile -> ReleasePackage.Rpm
        else -> return null
    }
    return ReleaseInstaller(target.platform) { release, progress ->
        downloadRelease(release, target, File(System.getProperty("java.io.tmpdir")), progress) { file ->
            if (target == ReleasePackage.Windows) {
                windowsInstaller(file, checkNotNull(System.getenv("SystemRoot"))).start()
            } else {
                Desktop.getDesktop().open(file)
            }
        }
        // 交接成功后释放安装目录中的运行库，由系统安装器请求授权。
        exit()
    }
}

// 直接调用系统安装器，不依赖 MSI 文件关联，也不让子进程占用旧版安装目录。
internal fun windowsInstaller(file: File, systemRoot: String): ProcessBuilder {
    val installer = File(systemRoot, "System32/msiexec.exe")
    return ProcessBuilder(installer.absolutePath, "/i", file.absolutePath).directory(file.absoluteFile.parentFile)
}
