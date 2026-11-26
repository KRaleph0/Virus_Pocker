import java.util.Base64
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
}

val googleWebClientId: String = run {
    val props = Properties()
    val file = rootProject.file("local.properties")
    if (file.isFile) file.inputStream().use { props.load(it) }
    val id = props.getProperty("google.webClientId") ?: System.getenv("GOOGLE_WEB_CLIENT_ID") ?: ""
    require(id.isEmpty() || id.matches(Regex("""[A-Za-z0-9.-]+\.apps\.googleusercontent\.com"""))) {
        "google.webClientId 형식이 올바르지 않습니다 (…apps.googleusercontent.com)"
    }
    id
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
        versionCode = 4
        versionName = "0.1.3"
        // 구글 로그인용 OAuth "웹" 클라이언트 ID (서버의 VP_GOOGLE_CLIENT_ID와 같은 값).
        // 비밀 값은 아니지만 계정마다 달라 local.properties의 google.webClientId에 둔다. 비어 있으면 구글 로그인 버튼이 안내만 한다.
        buildConfigField("String", "GOOGLE_WEB_CLIENT_ID", "\"$googleWebClientId\"")
    }

    buildTypes {
        debug {
            // 가짜 인증 정보로 촬영하는 전용 QA 빌드에서만 명시적으로 허용한다.
            val qaWalletCapture = providers.gradleProperty("vpQaWalletCapture").getOrElse("false")
            require(qaWalletCapture in listOf("true", "false")) { "vpQaWalletCapture는 true 또는 false여야 합니다" }
            buildConfigField("boolean", "QA_WALLET_CAPTURE", qaWalletCapture)
            val debugUrl = providers.gradleProperty("vpServerUrl").getOrElse("wss://poker.dreamlens.cc/ws")
            if (debugUrl != "wss://poker.dreamlens.cc/ws") {
                // 로컬 검증 앱은 운영 접속용 앱의 세션·지갑과 저장 공간을 공유하지 않는다.
                // 화면 표기(app_name)는 운영 앱과 동일하게 "바이러스 포커"를 유지한다.
                applicationIdSuffix = ".local"
            }
            require(debugUrl.matches(Regex("wss?://[A-Za-z0-9.:/_-]+"))) { "올바른 WebSocket 주소가 필요합니다" }
            buildConfigField("String", "SERVER_URL", "\"$debugUrl\"")
        }
        release {
            buildConfigField("boolean", "QA_WALLET_CAPTURE", "false")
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

// ---- 외부 픽셀 에셋 (재배포 금지 에셋 — 저장소에 넣지 않고 빌드할 때 각자 PC의 팩에서 복사) ----
// 픽셀 UI 팩(유료): 목록 client/pixelui-assets.txt, 경로 local.properties의 pixelui.dir → R.drawable.pixel_<이름>
// 픽셀 앱 아이콘 팩(ReffPixels, 비상업 개인용): 목록 client/appicon-assets.txt, 경로 appicons.dir → R.drawable.appicon_<이름>
// 이펙트 팩(unTied Games Super Pixel Effects Gigapack, 유료): 목록 client/effects-assets.txt, 경로 effects.dir → R.drawable.fx_<이름>

abstract class CopyPixelUiTask : DefaultTask() {
    @get:InputFile
    abstract val assetList: RegularFileProperty

    @get:Input
    abstract val packDir: Property<String>

    /** 팩 폴더 안에서 목록의 경로가 시작하는 하위 폴더 ("" = 팩 폴더 바로 아래). */
    @get:Input
    abstract val subDir: Property<String>

    /** 만들어지는 리소스 이름 앞부분 (pixel_ / appicon_ / fx_). */
    @get:Input
    abstract val prefix: Property<String>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copy() {
        val out = outputDir.get().asFile.resolve("drawable-nodpi")
        out.deleteRecursively()
        out.mkdirs()
        val pack = packDir.get().takeIf { it.isNotBlank() }?.let { File(it, subDir.get()) }
        val packOk = pack != null && pack.isDirectory
        if (!packOk) {
            logger.warn("${prefix.get()} 에셋 팩을 찾지 못해 빈 이미지로 대신합니다 (client/local.properties 경로 확인)")
        }
        val placeholder = Base64.getDecoder().decode(PLACEHOLDER_PNG)
        assetList.get().asFile.readLines(Charsets.UTF_8)
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .forEach { line ->
                val (name, rel) = line.split("=", limit = 2).map { it.trim() }
                val target = out.resolve("${prefix.get()}$name.png")
                val src = if (packOk) File(pack, rel) else null
                if (src != null && src.isFile) {
                    src.copyTo(target, overwrite = true)
                } else {
                    if (packOk) logger.warn("팩에 파일이 없습니다: $rel")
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

fun localPath(key: String, env: String): String {
    val props = Properties()
    val file = rootProject.file("local.properties")
    if (file.isFile) file.inputStream().use { props.load(it) }
    return props.getProperty(key) ?: System.getenv(env) ?: ""
}

val copyPixelUi = tasks.register<CopyPixelUiTask>("copyPixelUi") {
    assetList.set(rootProject.layout.projectDirectory.file("pixelui-assets.txt"))
    packDir.set(localPath("pixelui.dir", "PIXELUI_DIR"))
    subDir.set("Sprites")
    prefix.set("pixel_")
    outputs.upToDateWhen { false }  // 팩 폴더 내용이 바뀌어도 반영되게 매번 복사 (파일 몇 개라 가벼움)
}

val copyAppIcons = tasks.register<CopyPixelUiTask>("copyAppIcons") {
    assetList.set(rootProject.layout.projectDirectory.file("appicon-assets.txt"))
    packDir.set(localPath("appicons.dir", "APPICONS_DIR"))
    subDir.set("")
    prefix.set("appicon_")
    outputs.upToDateWhen { false }
}

val copyEffects = tasks.register<CopyPixelUiTask>("copyEffects") {
    assetList.set(rootProject.layout.projectDirectory.file("effects-assets.txt"))
    packDir.set(localPath("effects.dir", "EFFECTS_DIR"))
    subDir.set("spritesheet")
    prefix.set("fx_")
    outputs.upToDateWhen { false }
}

androidComponents {
    onVariants { variant ->
        variant.sources.res?.addGeneratedSourceDirectory(copyPixelUi, CopyPixelUiTask::outputDir)
        variant.sources.res?.addGeneratedSourceDirectory(copyAppIcons, CopyPixelUiTask::outputDir)
        variant.sources.res?.addGeneratedSourceDirectory(copyEffects, CopyPixelUiTask::outputDir)
    }
}

dependencies {
    implementation(libs.appcompat)
    implementation(libs.constraintlayout)
    implementation(libs.okhttp)  // 서버 WebSocket 연결
    implementation(libs.credentials)  // 구글 로그인 (Credential Manager)
    implementation(libs.credentials.play.services)
    implementation(libs.googleid)
    testImplementation(libs.junit)
    testImplementation(libs.orgjson)  // 단위 테스트용 org.json (android.jar의 org.json은 빈 껍데기)
}
