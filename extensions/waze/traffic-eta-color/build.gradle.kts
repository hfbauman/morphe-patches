extension {
    name = "extensions/waze/traffic-eta-color.mpe"
}

android {
    namespace = "com.hfbauman.waze.extension.trafficeta"

    compileSdk = 36

    defaultConfig {
        minSdk = 26
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    // Waze ships androidx.car.app unobfuscated; compileOnly links directly without bundling.
    compileOnly("androidx.car.app:app:1.7.0")
}
