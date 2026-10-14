plugins {
    alias(libs.plugins.android.application)
}

android {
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
        release {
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

dependencies {
    implementation(libs.appcompat)
    implementation(libs.constraintlayout)
    testImplementation(libs.junit)
}