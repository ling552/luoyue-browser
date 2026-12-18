import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.seleneling.browser"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.seleneling.browser"
        minSdk = 26
        targetSdk = 37
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionCode = 42
        versionName = "0.3.26"

        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    // 0.3.18：发布版改用专用发布密钥签名。之前 release 一直用 debug 签名配置，而沙箱里
    // ~/.android/debug.keystore 不持久、每次构建都自动生成一把新密钥，导致 v0.3.15/16/17
    // 三个包签名各不相同，手机上无法覆盖更新（签名不一致）。密钥文件放在仓库外；本地构建
    // 从 ~/.gradle/gradle.properties（luoyueRelease*）读，CI（GitHub Actions）从环境
    // 变量（LUOYUE_RELEASE_*，密钥以 Secret 存 GitHub）读；都没有时回退到 debug 签名。
    fun signingValue(propName: String, envName: String): String? =
        (project.findProperty(propName) as String?)?.takeIf { it.isNotBlank() }
            ?: System.getenv(envName)?.takeIf { it.isNotBlank() }
    val releaseStoreFile = signingValue("luoyueReleaseStoreFile", "LUOYUE_RELEASE_STORE_FILE")
        ?.let { project.file(it) }?.takeIf { it.exists() }
    val releaseStorePassword = signingValue("luoyueReleaseStorePassword", "LUOYUE_RELEASE_STORE_PASSWORD")
    val releaseKeyAlias = signingValue("luoyueReleaseKeyAlias", "LUOYUE_RELEASE_KEY_ALIAS") ?: "luoyue"
    val releaseKeyPassword = signingValue("luoyueReleaseKeyPassword", "LUOYUE_RELEASE_KEY_PASSWORD")
    val hasReleaseKeystore = releaseStoreFile != null &&
        !releaseStorePassword.isNullOrBlank() && !releaseKeyPassword.isNullOrBlank()
    if (hasReleaseKeystore) {
        signingConfigs {
            create("release") {
                storeFile = releaseStoreFile
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        debug {
            ndk { abiFilters += listOf("x86_64") }
        }
        release {
            isMinifyEnabled = false
            isShrinkResources = false
            signingConfig = if (hasReleaseKeystore) signingConfigs.getByName("release")
            else signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            // 截图测试（Robolectric + Roborazzi）较慢，默认跳过；需要时加 -Pscreenshots
            if (!project.hasProperty("screenshots")) it.exclude("**/screenshot/**")
            it.maxHeapSize = "1024M"
            it.systemProperty("roborazzi.test.record", "true")
            it.systemProperty("screenshot.dir", rootProject.file("design-mocks/impl-screenshots").absolutePath)
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.process)

    implementation(libs.androidx.webkit)
    // 0.3.7：密码保险箱的系统指纹 / 锁屏验证（BiometricPrompt 需要 FragmentActivity）
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.fragment)
    implementation(libs.androidx.documentfile)
    implementation(libs.kotlinx.coroutines.android)
    // 0.3.8：扫码（二维码/条形码）离线解码，纯 Java，不依赖 Google Play 服务
    implementation(libs.zxing.core)
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)

    debugImplementation(libs.androidx.compose.ui.tooling)

    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("junit:junit:4.13.2")

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.roborazzi)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
