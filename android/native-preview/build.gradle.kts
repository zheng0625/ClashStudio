plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.10"
}

// Production is opt-in. Keep the signed output separate from the preview APK.
val production = providers.gradleProperty("nativeProduction").orNull == "true"
if (production) layout.buildDirectory.set(layout.projectDirectory.dir("build/production"))

// Share the Java runtime without importing the WebView host or its Vue build.
val syncRuntime = tasks.register<Sync>("syncRuntime") {
    from("../app/src/test/java") {
        exclude("**/SubscriptionQrTest.java")
        into("tests")
    }
    from("../app/src/release/java") { into("java") }
    from("../app/src/main/java") {
        include("**/*.java")
        exclude("**/MainActivity.java", "**/SubscriptionQr.java")
        into("java")
    }
    from(files("../../CHANGELOG.md", "../../LICENSE", "../../THIRD_PARTY_NOTICES.md")) { into("assets") }
    from("../../bin/geodata") {
        include("Country.mmdb", "ASN.mmdb", "geoip.dat", "geosite.dat", "source.json")
        into("assets/geodata")
    }
    into(layout.buildDirectory.dir("shared"))
}

android {
    namespace = "studio.clash.android"
    compileSdk = 37
    defaultConfig {
        applicationId = if (production) "studio.clash.android.validation" else "studio.clash.android.nativepreview"
        buildConfigField("boolean", "NATIVE_UI", "true")
        buildConfigField("boolean", "ALLOW_DEMO", (!production).toString())
        buildConfigField("boolean", "PREVIEW", (!production).toString())
        minSdk = 26
        targetSdk = 37
        versionCode = if (production) 17 else 14
        versionName = if (production) "1.7" else "1.6.1-preview14"
        manifestPlaceholders["appLabel"] = if (production) "Clash Studio" else "Clash Studio · 原生预览"
        ndk { abiFilters += "arm64-v8a" }
    }
    if (production) signingConfigs.create("production") {
        val path = providers.environmentVariable("CLASHSTUDIO_KEYSTORE").orNull
        val password = providers.environmentVariable("CLASHSTUDIO_STORE_PASSWORD").orNull
        require(!path.isNullOrBlank() && !password.isNullOrBlank()) {
            "Set CLASHSTUDIO_KEYSTORE and CLASHSTUDIO_STORE_PASSWORD for production signing."
        }
        storeFile = file(path)
        storePassword = password
        keyAlias = "clashstudio"
        keyPassword = password
    }
    buildTypes {
        if (production) getByName("debug") { applicationIdSuffix = ".development" }
        getByName("release") {
            signingConfig = signingConfigs.getByName(if (production) "production" else "debug")
            isDebuggable = false
            isMinifyEnabled = production
            isShrinkResources = production
            if (production) proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "production.pro")
        }
    }
    sourceSets.getByName("main") {
        manifest.srcFile("../app/src/main/AndroidManifest.xml")
        res.srcDir("../app/src/main/res")
        assets.srcDirs("../app/src/main/assets", layout.buildDirectory.dir("shared/assets").get().asFile)
        java.srcDir(layout.buildDirectory.dir("shared/java").get().asFile)
    }
    for (variant in listOf("debug", "release")) {
        sourceSets.getByName(variant).manifest.srcFile("src/preview/AndroidManifest.xml")
    }
    sourceSets.getByName("test") {
        resources.srcDir("../../tests/fixtures")
        java.srcDir(layout.buildDirectory.dir("shared/tests").get().asFile)
    }
    if (providers.gradleProperty("previewStartupTest").isPresent) {
        testOptions.unitTests.isIncludeAndroidResources = true
        sourceSets.getByName("test").java.srcDir("src/startupTest/java")
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging { jniLibs { useLegacyPackaging = true } }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
tasks.named("preBuild") { dependsOn(syncRuntime) }
if (production) {
    val verifyYamlPackages = tasks.register("verifyYamlPackages") {
        dependsOn("minifyReleaseWithR8")
        val mapping = layout.buildDirectory.file("outputs/mapping/release/mapping.txt")
        inputs.file(mapping)
        doLast {
            val required = mutableSetOf("org.yaml.snakeyaml.TypeDescription",
                "org.yaml.snakeyaml.introspector.PropertySubstitute")
            mapping.get().asFile.forEachLine { line ->
                if (line.startsWith("org.yaml.snakeyaml.")) {
                    val name = line.substringBefore(" -> ")
                    if (line == "$name -> $name:") required.remove(name)
                }
            }
            check(required.isEmpty()) { "SnakeYAML logger classes lost their package names: $required" }
        }
    }
    tasks.matching { it.name == "assembleRelease" }.configureEach { dependsOn(verifyYamlPackages) }
}
dependencies {
    implementation(files("../app/libs/libmihomo-android-v0.3.23.aar").builtBy(":app:prepareMihomo"))
    implementation("org.yaml:snakeyaml:2.7")
    implementation("com.google.zxing:core:3.5.3")
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel:2.9.4")
    implementation("androidx.compose.material3:material3:1.4.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20260814")
    if (providers.gradleProperty("previewStartupTest").isPresent) {
        testImplementation("org.robolectric:robolectric:4.16.1")
    }
}




