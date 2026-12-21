plugins {
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    android {
        namespace = "com.fanjv.netproxy.shared"
        androidResources.enable = true
        compileSdk {
            version = release(37) { minorApiLevel = 2 }
        }
        minSdk = 26
        withHostTestBuilder {}
    }
    wasmJs { browser() }
    jvm("desktop")

    applyDefaultHierarchyTemplate()

    sourceSets {
        commonMain.dependencies {
            implementation(libs.androidx.navigationevent.compose)
            api(libs.compose.foundation)
            api(libs.compose.lifecycle.viewmodel)
            api(libs.compose.lifecycle.runtime)
            api(libs.compose.resources)
            api(libs.miuix.ui)
            api(libs.miuix.preference)
            api(libs.miuix.glass)
            api(libs.miuix.blur)
            api(libs.miuix.icons.symbol)
            api(libs.miuix.nav)
            api(libs.miuix.squircle)
            api(libs.kotlinx.serialization.json)
        }
        val jvmCommonMain = create("jvmCommonMain") {
            dependsOn(commonMain.get())
            dependencies { implementation(libs.okhttp) }
        }
        androidMain.get().dependsOn(jvmCommonMain)
        val skikoMain = create("skikoMain") { dependsOn(commonMain.get()) }
        wasmJsMain.get().dependsOn(skikoMain)
        named("desktopMain") {
            dependsOn(jvmCommonMain)
            dependsOn(skikoMain)
        }
        androidMain.dependencies {
            implementation(libs.androidx.activity.compose)
            implementation(project.dependencies.platform(libs.androidx.compose.bom))
        }
        commonTest.dependencies { implementation(kotlin("test")) }
        getByName("androidHostTest").dependencies {
            implementation(libs.junit)
            implementation(kotlin("test-junit"))
        }
    }
}

val androidAppDir = project(":android").layout.projectDirectory

tasks.withType<Test>().configureEach {
    workingDir(androidAppDir)
    inputs.files(fileTree("src/commonMain/composeResources") { include("values*/strings.xml") },
        androidAppDir.file("src/main/assets/sing-box.schema.json"), androidAppDir.file("src/main/res/resources.properties"),
        rootProject.file("../defaults/config/singbox/config.json")).withPathSensitivity(PathSensitivity.RELATIVE)
}

val copyPanelResources = tasks.register<Sync>("copyPanelResources") {
    from(androidAppDir.file("src/main/assets/sing-box.schema.json")) {
        into("files")
    }
    from(androidAppDir.file("src/main/res/drawable-nodpi/netproxy_icon_artwork.png")) {
        into("drawable")
    }
    into(layout.buildDirectory.dir("panelResources"))
}

compose.resources {
    packageOfResClass = "com.fanjv.netproxy.shared.resources"
    publicResClass = true
    customDirectory("skikoMain", layout.dir(copyPanelResources.map { it.destinationDir }))
}
