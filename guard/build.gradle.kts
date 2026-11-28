plugins {
    alias(libs.plugins.installerx.library)
}

android {
    namespace = "org.grove.guard"
    buildFeatures { buildConfig = false }
    lint { abortOnError = false; checkReleaseBuilds = false }
    defaultConfig { consumerProguardFiles("consumer-rules.pro") }
}

dependencies {
    implementation(files("libs/bc-from-hypatia.jar"))
    implementation(libs.rikka.shizuku.api)
}
