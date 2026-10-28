import java.util.Base64
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
}

android {
    buildFeatures {
        buildConfig = true
        resValues = true
    }
    namespace = "com.viruspoker"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.viruspoker"
        minSdk = 24
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
    }

    buildTypes {
        debug {
            val debugUrl = providers.gradleProperty("vpServerUrl").getOrElse("wss://poker.dreamlens.cc/ws")
            if (debugUrl != "wss://poker.dreamlens.cc/ws") {
                // 로컬 검증 앱은 운영 접속용 앱의 세션·지갑과 저장 공간을 공유하지 않는다.
                applicationIdSuffix = ".local"
                resValue("string", "app_name", "바이러스 포커 · 로컬")
            }
            require(debugUrl.matches(Regex("wss?://[A-Za-z0-9.:/_-]+"))) { "올바른 WebSocket 주소가 필요합니다" }
            buildConfigField("String", "SERVER_URL", "\"$debugUrl\"")
        }
        release {
            buildConfigField("String", "SERVER_URL", "\"wss://poker.dreamlens.cc/ws\"")
            optimization {
                enable = false
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

// ---- 픽셀 UI 에셋 (유료 구매 에셋 — 저장소에 넣지 않고 빌드할 때 로컬 팩에서 복사) ----
// 사용할 파일 목록은 client/pixelui-assets.txt, 팩 경로는 local.properties의 pixelui.dir

abstract class CopyPixelUiTask : DefaultTask() {
    @get:InputFile
    abstract val assetList: RegularFileProperty

    @get:Input
    abstract val packDir: Property<String>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copy() {
        val out = outputDir.get().asFile.resolve("drawable-nodpi")
        out.deleteRecursively()
        out.mkdirs()
        val pack = packDir.get().takeIf { it.isNotBlank() }?.let { File(it, "Sprites") }
        val packOk = pack != null && pack.isDirectory
        if (!packOk) {
            logger.warn("픽셀 UI 팩을 찾지 못해 빈 이미지로 대신합니다 (client/local.properties의 pixelui.dir 확인)")
        }
        val placeholder = Base64.getDecoder().decode(PLACEHOLDER_PNG)
        assetList.get().asFile.readLines(Charsets.UTF_8)
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .forEach { line ->
                val (name, rel) = line.split("=", limit = 2).map { it.trim() }
                val target = out.resolve("pixel_$name.png")
                val src = if (packOk) File(pack, rel) else null
                if (src != null && src.isFile) {
                    src.copyTo(target, overwrite = true)
                } else {
                    if (packOk) logger.warn("픽셀 UI 파일이 팩에 없습니다: $rel")
                    target.writeBytes(placeholder)
                }
            }
    }

    companion object {
        /** 1x1 투명 PNG — 팩이 없을 때 대신 넣는 빈 이미지 */
        const val PLACEHOLDER_PNG =
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR4nGNgYGBgAAAABQABpfZFQAAAAABJRU5ErkJggg=="
    }
}

val pixelUiDir: String = run {
    val props = Properties()
    val file = rootProject.file("local.properties")
    if (file.isFile) file.inputStream().use { props.load(it) }
    props.getProperty("pixelui.dir") ?: System.getenv("PIXELUI_DIR") ?: ""
}

val copyPixelUi = tasks.register<CopyPixelUiTask>("copyPixelUi") {
    assetList.set(rootProject.layout.projectDirectory.file("pixelui-assets.txt"))
    packDir.set(pixelUiDir)
    outputs.upToDateWhen { false }  // 팩 폴더 내용이 바뀌어도 반영되게 매번 복사 (파일 몇 개라 가벼움)
}

androidComponents {
    onVariants { variant ->
        variant.sources.res?.addGeneratedSourceDirectory(copyPixelUi, CopyPixelUiTask::outputDir)
    }
}

dependencies {
    implementation(libs.appcompat)
    implementation(libs.constraintlayout)
    implementation(libs.okhttp)  // 서버 WebSocket 연결
    testImplementation(libs.junit)
    testImplementation(libs.orgjson)  // 단위 테스트용 org.json (android.jar의 org.json은 빈 껍데기)
}
