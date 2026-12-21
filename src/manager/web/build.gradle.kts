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
