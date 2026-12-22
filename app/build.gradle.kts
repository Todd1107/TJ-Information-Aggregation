plugins {
    alias(libs.plugins.compose)
    alias(libs.plugins.android.application)
}

android {
    buildFeatures { compose = true }
    namespace = "com.toddvibeslop.tjinformationaggregation"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.toddvibeslop.tjinformationaggregation"
        minSdk = 29
        targetSdk = 37
        versionCode = 2
        versionName = "alpha-0.1.1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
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
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")
    implementation("androidx.activity:activity-compose:1.12.4")
    implementation("androidx.compose.foundation:foundation:1.10.3")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation("top.yukonga.miuix.kmp:miuix:0.8.8")
    implementation("top.yukonga.miuix.kmp:miuix-icons:0.8.8")
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
}
