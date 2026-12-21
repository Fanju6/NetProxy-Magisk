import java.awt.Image
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.imageio.ImageIO
import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.compose)
}

kotlin {
    jvm("desktop")
    sourceSets.named("desktopMain") {
        dependencies {
            implementation(project(":shared"))
            implementation(libs.compose.ui)
            runtimeOnly(libs.kotlinx.coroutines.swing)
        }
    }
}

// Windows 的 ICO 目录以小端序保存多尺寸 PNG，直接复用管理器的透明前景。
val artwork = project(":android").layout.projectDirectory.file("src/main/res/drawable-nodpi/netproxy_icon_artwork.png")
val icon = layout.buildDirectory.file("icons/NetProxy.ico")
val windowsIcon = tasks.register("windowsIcon") {
    inputs.file(artwork)
    outputs.file(icon)
    doLast {
        val source = ImageIO.read(artwork.asFile)
        val sizes = listOf(16, 20, 24, 32, 40, 48, 64, 128, 256)
        val header = ByteBuffer.allocate(6 + 16 * sizes.size).order(ByteOrder.LITTLE_ENDIAN)
        header.putShort(0).putShort(1).putShort(sizes.size.toShort())
        val images = ByteArrayOutputStream()
        for (size in sizes) {
            val image = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
            val graphics = image.createGraphics()
            graphics.drawImage(source.getScaledInstance(size, size, Image.SCALE_AREA_AVERAGING), 0, 0, null)
            graphics.dispose()
            val offset = images.size()
            ImageIO.write(image, "png", images)
            header.put(size.toByte()).put(size.toByte()).putShort(0).putShort(1).putShort(32)
                .putInt(images.size() - offset).putInt(header.capacity() + offset)
        }
        icon.get().asFile.outputStream().use { it.write(header.array()); images.writeTo(it) }
    }
}

tasks.withType<org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask>().configureEach {
    if (System.getProperty("os.name").startsWith("Windows")) dependsOn(windowsIcon)
}

compose.desktop {
    application {
        mainClass = "com.fanjv.netproxy.desktop.MainKt"
        jvmArgs += "-Dnetproxy.client.version=${rootProject.extra["netproxyClientVersion"]}"
        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Deb)
            packageName = "NetProxy"
            vendor = "NetProxy"
            windows.iconFile.set(icon)
            linux.iconFile.set(artwork)
            packageVersion = rootProject.extra["netproxyClientVersion"].toString().removePrefix("v").substringBefore('-')
            modules("java.prefs")
        }
    }
}
