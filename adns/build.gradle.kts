plugins {
    alias(libs.plugins.installerx.library)
    alias(libs.plugins.compose.compiler)
}

android {
    namespace = "com.eyalm.adns"
    buildFeatures {
        aidl = true
        buildConfig = true
        compose = true
    }
    defaultConfig {
        consumerProguardFiles("consumer-rules.pro")
        buildConfigField("Boolean", "IS_FOSS", "true")
        buildConfigField("String", "VERSION_NAME", "\"2.1.9\"")
        buildConfigField("int", "VERSION_CODE", "23")
        buildConfigField("String", "APPLICATION_ID", "\"org.grove.guard\"")
    }
    lint { abortOnError = false; checkReleaseBuilds = false }
}

dependencies {
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation(libs.androidx.activity.compose)
    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation("androidx.compose.material3:material3:1.5.0-alpha16")
    implementation("androidx.compose.material:material-icons-core:1.7.8")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.constraintlayout:constraintlayout:2.2.1")
    implementation(libs.rikka.shizuku.api)
    implementation(libs.rikka.shizuku.provider)
    implementation("androidx.graphics:graphics-shapes:1.1.0")
    implementation("androidx.core:core-splashscreen:1.2.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("com.squareup.okhttp3:okhttp:5.4.0")
    implementation("com.squareup.retrofit2:retrofit:3.0.0")
    implementation("com.squareup.retrofit2:converter-gson:3.0.0")
    implementation("com.google.crypto.tink:tink-android:1.22.0")
}
