import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.compose)
}

// Node.js, Yarn and Binaryen come from the machine (on PATH), not downloads: the build allows only
// the settings' repositories, and the cloud machine reaches no GitHub downloads.
rootProject.plugins.withType<org.jetbrains.kotlin.gradle.targets.wasm.nodejs.WasmNodeJsRootPlugin> {
    rootProject.extensions.getByType<org.jetbrains.kotlin.gradle.targets.wasm.nodejs.WasmNodeJsEnvSpec>().download.set(false)
}
rootProject.plugins.withType<org.jetbrains.kotlin.gradle.targets.wasm.yarn.WasmYarnPlugin> {
    rootProject.extensions.getByType<org.jetbrains.kotlin.gradle.targets.wasm.yarn.WasmYarnRootEnvSpec>().download.set(false)
}
plugins.withType<org.jetbrains.kotlin.gradle.targets.wasm.binaryen.BinaryenPlugin> {
    extensions.getByType<org.jetbrains.kotlin.gradle.targets.wasm.binaryen.BinaryenEnvSpec>().download.set(false)
}

// The app's own map code, compiled for the browser as it is (§2.94).
val appSrc = rootProject.file("app/src/main/java/com/example/xcommandcenter")
val shared = layout.buildDirectory.dir("shared-src")
val shareAppCode = tasks.register<Sync>("shareAppCode") {
    from(appSrc) {
        include(
            "domain/AppMode.kt", "domain/BranchLayout.kt", "domain/GraphLayout.kt", "domain/IdeaKind.kt", "domain/ItemStyle.kt",
            "domain/ItemType.kt", "domain/LinkAnalysis.kt", "domain/LinkLabels.kt", "domain/LinkNetwork.kt", "domain/LinkRoute.kt",
            "domain/MapFilter.kt", "domain/MapPositions.kt", "domain/MapStyle.kt", "domain/MapViews.kt", "domain/PlanTree.kt",
            "domain/Priority.kt", "domain/ThinkAnalysis.kt", "domain/ThinkRoute.kt", "domain/TabOrder.kt",
            "data/entity/ItemIndexEntry.kt", "data/entity/LinkEntity.kt", "data/entity/LinkLabelEntity.kt",
            "data/repository/LinkGraph.kt", "data/web/WebSnapshot.kt",
            "ui/links/MapState.kt", "ui/links/MapCanvas.kt", "ui/links/MapPrint.kt",
            "ui/common/Accents.kt", "ui/common/IdeaKinds.kt", "ui/common/ItemStyleUi.kt", "ui/links/LineControls.kt", "ui/links/MapStylePicker.kt",
        )
    }
    into(shared.map { it.dir("com/example/xcommandcenter") })
}

// The app's vector icons as Kotlin: R.drawable ids and each icon's paths, for the shared code's icons.
val iconSrc = layout.buildDirectory.dir("icon-src")
val makeIcons = tasks.register("makeIcons") {
    val drawables = rootProject.file("app/src/main/res/drawable")
    val outDir = iconSrc.get().asFile
    inputs.dir(drawables)
    outputs.dir(outDir)
    doLast {
        val files = drawables.listFiles().orEmpty().filter { it.name.endsWith(".xml") && it.readText().contains("<vector") }.sortedBy { it.name }
        val ids = StringBuilder()
        val paths = StringBuilder()
        files.forEachIndexed { i, f ->
            val name = f.name.removeSuffix(".xml")
            val text = f.readText()
            val viewport = Regex("android:viewportWidth=\"([0-9.]+)\"").find(text)?.groupValues?.get(1) ?: "24"
            val data = Regex("android:pathData=\"([^\"]*)\"").findAll(text).map { "\"" + it.groupValues[1] + "\"" }.joinToString(", ")
            ids.append("        const val $name = ${0x7f080000 + i}\n")
            paths.append("    ${0x7f080000 + i} to WebIcon(${viewport}f, listOf($data)),\n")
        }
        val dir = outDir.resolve("com/example/xcommandcenter").apply { mkdirs() }
        dir.resolve("R.kt").writeText(
            "package com.example.xcommandcenter\n\n// Made from app/src/main/res/drawable by :web:makeIcons.\n@Suppress(\"ClassName\")\nobject R {\n    object drawable {\n$ids    }\n}\n\n" +
                "class WebIcon(val viewport: Float, val paths: List<String>)\n\nval webIcons: Map<Int, WebIcon> = mapOf(\n$paths)\n",
        )
    }
}

kotlin {
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        outputModuleName.set("manage-everything")
        browser { commonWebpackConfig { outputFileName = "manage-everything.js" } }
        binaries.executable()
    }
    compilerOptions {
        // As the app: annotations on constructor parameters also go on the property.
        freeCompilerArgs.add("-Xannotation-default-target=param-property")
    }
    sourceSets {
        getByName("wasmJsMain") {
            kotlin.srcDir(shareAppCode.map { shared.get().asFile })
            kotlin.srcDir(makeIcons.map { iconSrc.get().asFile })
            dependencies {
                implementation(compose.runtime)
                implementation(compose.foundation)
                implementation(compose.material3)
                implementation(compose.ui)
                implementation(libs.kotlinx.serialization.json)
            }
        }
    }
}

// The web app's files as the Pi serves them: the optimised app, Skia's runtime and the page (§2.94).
// Kotlin's own browser bundle needs test tools from GitHub, which this build doesn't fetch.
val webDist = tasks.register<Sync>("webDist") {
    dependsOn("compileProductionExecutableKotlinWasmJsOptimize", "wasmJsProcessResources", "processSkikoRuntimeForKWasm")
    from(layout.buildDirectory.dir("compileSync/wasmJs/main/productionExecutable/optimized"))
    from(layout.buildDirectory.dir("compose/skiko-runtime-processed-wasmjs")) { include("skiko.mjs", "skiko.wasm") }
    from(layout.buildDirectory.dir("processedResources/wasmJs/main"))
    into(layout.buildDirectory.dir("web-dist"))
}
