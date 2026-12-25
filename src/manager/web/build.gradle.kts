import java.security.MessageDigest
import java.util.HexFormat
import org.jetbrains.kotlin.gradle.targets.wasm.binaryen.BinaryenEnvSpec
import org.jetbrains.kotlin.gradle.targets.wasm.binaryen.BinaryenExec
import org.jetbrains.kotlin.gradle.targets.wasm.binaryen.BinaryenPlugin
import org.jetbrains.kotlin.gradle.targets.wasm.nodejs.WasmNodeJsEnvSpec
import org.jetbrains.kotlin.gradle.targets.wasm.nodejs.WasmNodeJsRootPlugin
import org.gradle.language.jvm.tasks.ProcessResources

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.compose)
}

rootProject.plugins.withType<WasmNodeJsRootPlugin> {
    rootProject.extensions.configure<WasmNodeJsEnvSpec> { download.set(false) }
}

plugins.withType<BinaryenPlugin> {
    extensions.configure<BinaryenEnvSpec> { download.set(false) }
}

tasks.withType<BinaryenExec>().configureEach {
    // Compose 用 NaN 表示未指定的尺寸；fast-math 会使生产包的部分控件无法绘制。
    binaryenArguments.set(listOf(
        "--enable-gc", "--enable-reference-types", "--enable-exception-handling",
        "--enable-bulk-memory", "--enable-stack-switching", "--enable-multivalue",
        "--enable-tail-call", "--enable-nontrapping-float-to-int", "--enable-simd",
        "--no-inline=kotlin.wasm.internal.throwValue", "--no-inline=kotlin.wasm.internal.getKotlinException",
        "--no-inline=kotlin.wasm.internal.jsToKotlinStringAdapter", "--inline-functions-with-loops",
        "--traps-never-happen", "--closed-world", "--type-ssa", "-O3", "-O3", "--gufa",
        "-O3", "--type-merging", "-O3", "-Oz",
    ))
}

kotlin {
    wasmJs {
        outputModuleName = "netproxy"
        browser {
            commonWebpackConfig { outputFileName = "netproxy.js" }
        }
        binaries.executable()
    }
    sourceSets {
        wasmJsMain.dependencies {
            implementation(project(":shared"))
            implementation(libs.compose.ui)
            implementation(libs.compose.resources)
        }
    }
}

compose.resources {
    packageOfResClass = "com.fanjv.netproxy.web.resources"
    generateResClass = always
}

val editorLicense = project(":android").layout.projectDirectory.file("src/main/assets/licenses/Scripta-LICENSE.txt")
val clientVersion = rootProject.extra["netproxyClientVersion"].toString()
tasks.named<ProcessResources>("wasmJsProcessResources") {
    from(rootProject.files("../../LICENSE", "../../NOTICE", editorLicense)) {
        into("licenses")
    }
    inputs.property("netproxyClientVersion", clientVersion)
    filesMatching("index.html") { expand("netproxyVersion" to clientVersion) }
}

// 两种构建共用 Kotlin 的 webpack 输入目录，同时请求时先打完开发包。
tasks.named("wasmJsProductionExecutableCompileSync") {
    mustRunAfter("wasmJsBrowserDevelopmentWebpack")
}

// 生产入口只引用同一次构建的资源。相对路径同时适用于 /panel/ 和模块 WebView。
tasks.named<Sync>("wasmJsBrowserDistribution") {
    exclude("*.map")
    filesMatching("netproxy.js") {
        val digest = MessageDigest.getInstance("SHA-256").digest(file.readBytes())
        name = "netproxy.${HexFormat.of().formatHex(digest, 0, 10)}.js"
    }
    doLast {
        val root = destinationDir
        val assets = root.listFiles().orEmpty()
        val script = assets.single { it.extension == "js" }
        val font = root.walkTopDown().single { it.name == "netproxy_ui.ttf" }
        val preload = (assets.filter { it.extension == "wasm" }.sortedBy { it.name } + font).joinToString("\n  ") {
            """<link rel="preload" as="fetch" crossorigin href="./${it.relativeTo(root).invariantSeparatorsPath}">"""
        }
        val index = root.resolve("index.html")
        index.writeText(index.readText().replace(
            """<script defer src="./netproxy.js">""",
            """$preload
  <script defer src="./${script.name}">""",
        ))
    }
}
