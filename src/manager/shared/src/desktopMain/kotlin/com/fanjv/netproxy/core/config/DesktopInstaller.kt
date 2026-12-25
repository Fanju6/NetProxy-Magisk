package com.fanjv.netproxy.core.config

import java.awt.Desktop
import java.io.File
import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.Linker
import java.lang.foreign.MemorySegment
import java.lang.foreign.SymbolLookup
import java.lang.foreign.ValueLayout.ADDRESS
import java.lang.foreign.ValueLayout.JAVA_INT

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
                WindowsInstaller(file, checkNotNull(System.getenv("SystemRoot"))).start()
            } else {
                Desktop.getDesktop().open(file)
            }
        }
        // 仅在系统安装器接手后退出，拒绝授权时保留管理器。
        exit()
    }
}

internal class WindowsInstaller(file: File, systemRoot: String) {
    private val system = File(systemRoot, "System32")
    val installer = File(system, "msiexec.exe").absolutePath
    val arguments = "/i \"${file.absolutePath}\" /norestart"
    val directory = file.absoluteFile.parent

    // 旧 MSI 在升级卸载阶段也会解压自定义操作，须从启动时就让安装器获得管理员权限。
    fun start() = Arena.ofConfined().use { arena ->
        val shell = SymbolLookup.libraryLookup(File(system, "shell32.dll").toPath(), arena)
        val execute = Linker.nativeLinker().downcallHandle(
            shell.find("ShellExecuteW").orElseThrow(),
            FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS, JAVA_INT),
        )
        fun wide(value: String) = arena.allocateFrom(value, Charsets.UTF_16LE)
        val result = execute.invokeExact(
            MemorySegment.NULL, wide("runas"), wide(installer), wide(arguments), wide(directory), 1,
        ) as MemorySegment
        check(result.address() > 32)
    }
}
