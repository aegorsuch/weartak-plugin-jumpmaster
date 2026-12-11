plugins {
    id("com.android.application") version "8.7.2"
    id("org.jetbrains.kotlin.android") version "2.0.21"
}

android {
    namespace = "com.weartak.plugin.appteamplate"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.weartak.plugin.jumpmaster"
        minSdk = 30
        targetSdk = 34
        val baseVersionCode = 1
        val baseVersionName = "0.1.0-dev"
        val pipelineIid = System.getenv("CI_PIPELINE_IID")
        if (pipelineIid == null) {
            versionCode = baseVersionCode
            versionName = baseVersionName
        } else {
            val iid = pipelineIid.toIntOrNull()
                ?: throw GradleException("CI_PIPELINE_IID must be a positive integer.")
            if (iid !in 1..9999) {
                throw GradleException("CI_PIPELINE_IID must be between 1 and 9999.")
            }
            val sha = System.getenv("CI_COMMIT_SHORT_SHA")
            if (sha == null || !sha.matches(Regex("[0-9a-fA-F]{7,64}"))) {
                throw GradleException("CI_COMMIT_SHORT_SHA must be a hexadecimal commit identifier.")
            }
            versionCode = baseVersionCode * 10000 + iid
            versionName = "$baseVersionName-p$iid+$sha"
        }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".dev"
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        buildConfig = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all { test ->
            // Robolectric fetches android-all jars inside the test JVM, bypassing Gradle repositories.
            if (gradle.extra.has("takArtifactoryUrl")) {
                test.systemProperty("robolectric.dependency.repo.id", "takArtifactory")
                test.systemProperty("robolectric.dependency.repo.url", gradle.extra["takArtifactoryUrl"]!!)
                test.systemProperty("robolectric.dependency.repo.username", gradle.extra["takArtifactoryUser"]!!)
                test.systemProperty("robolectric.dependency.repo.password", gradle.extra["takArtifactoryPassword"]!!)
            }
        }
    }
}

apply(from = rootProject.file("gradle/weartak-sideload-debug.gradle"))
apply(from = rootProject.file("gradle/weartak-sideload-production.gradle"))

dependencies {
    debugImplementation(files("libs/weartak-plugin-sdk-debug.aar"))
    releaseImplementation(files("libs/weartak-plugin-sdk-release.aar"))
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.13")
}
