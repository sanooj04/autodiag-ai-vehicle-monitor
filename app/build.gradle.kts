plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("com.google.devtools.ksp")
    id("org.jetbrains.kotlin.plugin.compose")
}

ksp { arg("room.schemaLocation", "$projectDir/schemas") }

android {
    sourceSets["androidTest"].assets.srcDir("schemas")
    val signingVars = listOf("AUTODIAG_STORE_FILE","AUTODIAG_STORE_PASSWORD","AUTODIAG_KEY_ALIAS","AUTODIAG_KEY_PASSWORD")
        .map { System.getenv(it) }
    require(signingVars.all { it.isNullOrBlank() } || signingVars.none { it.isNullOrBlank() }) { "Incomplete upload signing configuration" }
    val uploadKey = if (signingVars.none { it.isNullOrBlank() }) signingConfigs.create("upload") {
        storeFile = file(signingVars[0]!!)
        storePassword = signingVars[1]
        keyAlias = signingVars[2]
        keyPassword = signingVars[3]
    } else null
    namespace = "com.autodiagi.vehiclemonitor"
    compileSdk = 36

    defaultConfig {
        val license = System.getenv("AUTODIAG_PLAY_PUBLIC_KEY").orEmpty().filterNot(Char::isWhitespace)
        require(license.matches(Regex("[A-Za-z0-9+/=]*")))
        buildConfigField("String","PLAY_PUBLIC_KEY","\"$license\"")
        applicationId = "com.autodiagi.vehiclemonitor"
        minSdk = 26
        targetSdk = 36
        versionCode = 25
        versionName = "0.9.23-rc1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    buildTypes {
        release {
            signingConfig = uploadKey
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            if (providers.gradleProperty("isolatedTests").isPresent) applicationIdSuffix = ".verification"
            isDebuggable = true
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
        compose = true
        buildConfig = true
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("com.android.billingclient:billing:8.3.0")
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.7.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.7.0")
    implementation("androidx.activity:activity-compose:1.8.2")

    // Compose BOM
    implementation(platform("androidx.compose:compose-bom:2025.05.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3:1.2.0")
    implementation("androidx.compose.material:material-icons-extended")

    // Room
    val roomVersion = "2.6.1"
    implementation("androidx.room:room-runtime:$roomVersion")
    implementation("androidx.room:room-ktx:$roomVersion")
    ksp("androidx.room:room-compiler:$roomVersion")

    // DataStore
    implementation("androidx.datastore:datastore-preferences:1.0.0")

    // WorkManager
    implementation("androidx.work:work-runtime-ktx:2.9.0")

    // Navigation Compose
    implementation("androidx.navigation:navigation-compose:2.7.7")

    // Testing
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.0")
    testImplementation("org.json:json:20240303")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
    androidTestImplementation(platform("androidx.compose:compose-bom:2025.05.00"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
