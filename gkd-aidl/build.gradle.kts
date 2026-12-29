plugins {
    alias(libs.plugins.android.library)
}

// [GKD-HB:本机构建] AIDL.Framework writes GBK dependency data when the input
// path contains Chinese characters. Build the identical source tree through a
// stage in the project's ASCII-only local tool directory on Windows.
val isWindowsBuild = System.getProperty("os.name").startsWith("Windows")
val asciiStage = rootProject.layout.projectDirectory.dir(".local-build-tools/ascii-aidl/src")
val sourceMirror = layout.projectDirectory.dir("src/main/aidl")
if (isWindowsBuild) {
    tasks.register("mirrorAidlForWindows") {
        inputs.dir(sourceMirror)
        outputs.dir(asciiStage)
        doLast {
            // Keep unchanged outputs so AIDL changes only when a real .aidl file changes.
            sourceMirror.asFile.walkTopDown().filter { it.isFile }.forEach { source ->
                val relative = source.relativeTo(sourceMirror.asFile)
                val target = asciiStage.asFile.resolve(relative)
                target.parentFile.mkdirs()
                if (!target.isFile || !target.readBytes().contentEquals(source.readBytes())) {
                    source.copyTo(target, overwrite = true)
                }
            }
        }
    }
    tasks.withType<com.android.build.gradle.tasks.AidlCompile>().configureEach {
        dependsOn("mirrorAidlForWindows")
    }
}

android {
    namespace = "li.gkd.aidl"
    buildFeatures {
        aidl = true
    }
    if (isWindowsBuild) {
        sourceSets.getByName("main").aidl.setSrcDirs(listOf(asciiStage))
    }
}
