plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.fullreader.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.fullreader.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 2
        versionName = "1.1.0"

        vectorDrawables {
            useSupportLibrary = true
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            // Keep the debug build fast to iterate on; R8 only runs for release.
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
        compose = true
        buildConfig = true
    }

    // The bundled track is opened by file descriptor so playback can seek
    // without decompressing or copying the entire audio into memory.
    androidResources { noCompress += "frvoice" }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "/META-INF/INDEX.LIST"
        }
    }
}

// pdfbox-android ships its font metrics/CMaps as Android assets (not classpath
// resources), so JVM unit tests cannot read them. Extract the assets from the
// AAR onto the unit-test classpath so PdfParser's real read path can be probed.
val preparePdfboxTestAssets by tasks.registering {
    val dest = layout.buildDirectory.dir("tmp/pdfbox-test-assets")
    outputs.dir(dest)
    doLast {
        val aar = configurations
            .getByName("debugUnitTestRuntimeClasspath")
            .incoming
            .artifactView {
                componentFilter {
                    it is org.gradle.api.artifacts.component.ModuleComponentIdentifier &&
                        it.module == "pdfbox-android"
                }
            }
            .artifacts
            .artifactFiles
            .firstOrNull { it.name.endsWith(".aar") }
            ?: error("pdfbox-android AAR not found on test runtime classpath")
        copy {
            from(zipTree(aar)) { include("assets/**") }
            into(dest)
        }
    }
}

android.sourceSets.getByName("test") {
    resources.srcDir(layout.buildDirectory.dir("tmp/pdfbox-test-assets/assets"))
}

tasks.matching {
    it.name.contains("UnitTest") || it.name.contains("UnitTestJavaRes")
}.configureEach {
    dependsOn(preparePdfboxTestAssets)
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.navigation:navigation-compose:2.8.5")
    implementation("androidx.datastore:datastore-preferences:1.1.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("io.coil-kt:coil-compose:2.7.0")

    // MediaSession + MediaStyle notification: what makes headphone buttons,
    // Bluetooth, the lock screen and Android Auto able to drive the reading.
    implementation("androidx.media:media:1.7.0")

    // Book format parsers
    implementation("org.jsoup:jsoup:1.18.1")
    implementation("com.positiondev.epublib:epublib-core:3.1") {
        // epublib pulls both kxml2 (which already bundles org.xmlpull.v1) and the
        // legacy xmlpull:xmlpull stub, producing duplicate classes at packaging.
        exclude(group = "xmlpull", module = "xmlpull")
        // Android already ships org.xmlpull.v1 and org.kxml2.io.KXmlParser in the
        // framework. Packaging kxml2's own copy makes R8 fail outright with
        // "Library class android.content.res.XmlResourceParser implements program
        // class org.xmlpull.v1.XmlPullParser", because a framework class would end
        // up implementing an app class.
        exclude(group = "net.sf.kxml", module = "kxml2")
    }
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    // JVM unit tests run without the Android framework, so the parser that the
    // app gets for free at runtime has to be put back on the test classpath.
    testImplementation("net.sf.kxml:kxml2:2.3.0")

    debugImplementation("androidx.compose.ui:ui-tooling")
}
