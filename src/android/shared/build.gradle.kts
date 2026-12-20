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

    sourceSets {
        commonMain.dependencies {
            implementation(libs.androidx.navigationevent.compose)
            api(libs.compose.foundation)
            api(libs.compose.lifecycle.viewmodel)
            api(libs.compose.lifecycle.runtime)
            api(libs.compose.resources)
            implementation("org.jetbrains.compose.material:material-icons-extended:1.7.3")
            api(libs.miuix.ui)
            api(libs.miuix.preference)
            api(libs.miuix.glass)
            api(libs.miuix.blur)
            api(libs.miuix.icons.symbol)
            api(libs.miuix.nav)
            api(libs.miuix.squircle)
            api(libs.kotlinx.serialization.json)
        }
        androidMain.dependencies {
            implementation(libs.androidx.activity.compose)
            implementation(project.dependencies.platform(libs.androidx.compose.bom))
            implementation(libs.androidx.compose.material.icons.extended)
        }
        commonTest.dependencies { implementation(kotlin("test")) }
        getByName("androidHostTest").dependencies {
            implementation(libs.junit)
            implementation(kotlin("test-junit"))
        }
    }
}

tasks.withType<Test>().configureEach {
    val app = rootProject.layout.projectDirectory.dir("app")
    workingDir(app)
    inputs.files(fileTree("src/commonMain/composeResources") { include("values*/strings.xml") },
        app.file("src/main/assets/sing-box.schema.json"), app.file("src/main/res/resources.properties"),
        rootProject.file("../module/config/singbox/config.json")).withPathSensitivity(PathSensitivity.RELATIVE)
}

val copyBrowserSchema = tasks.register<Sync>("copyBrowserSchema") {
    from(rootProject.layout.projectDirectory.file("app/src/main/assets/sing-box.schema.json")) {
        into("files")
    }
    from(rootProject.layout.projectDirectory.file("app/src/main/res/drawable-nodpi/netproxy_icon_artwork.png")) {
        into("drawable")
    }
    into(layout.buildDirectory.dir("browserSchema"))
}

compose.resources {
    packageOfResClass = "com.fanjv.netproxy.shared.resources"
    publicResClass = true
    customDirectory("wasmJsMain", layout.dir(copyBrowserSchema.map { it.destinationDir }))
}
