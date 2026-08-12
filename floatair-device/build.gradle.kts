plugins {
    id("com.android.library")
}

android {
    namespace = "com.jytekai.floatair.device"
    compileSdk = 34

    defaultConfig {
        minSdk = 24
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        consumerProguardFiles("proguard-rules.pro")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }
}

dependencies {

    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation("com.google.android.material:material:1.12.0")
    implementation("com.google.code.gson:gson:2.9.0")
    implementation("org.msgpack:msgpack-core:0.9.7")
    implementation("org.msgpack:jackson-dataformat-msgpack:0.9.7")
    implementation("com.fasterxml.jackson.core:jackson-databind:2.15.2")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")

    compileOnly(files("../app/libs/VenusSDK_v1.8.4-v20250709.01_1b524cb_release.aar"))
}
