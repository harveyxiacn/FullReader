plugins {
    id("org.jetbrains.kotlin.jvm")
}

kotlin {
    jvmToolchain(17)
    // Compile the very same pure Kotlin sources as Android. Do not copy
    // e-book cleanup rules or dialogue/offset calculations into Python.
    sourceSets.main {
        kotlin.srcDir(rootProject.file("app/src/main/java"))
        kotlin.include(
            "com/fullreader/studio/**",
            "com/fullreader/app/data/books/Book.kt",
            "com/fullreader/app/data/format/*.kt",
            "com/fullreader/app/tts/studio/StudioScript.kt",
            "com/fullreader/app/tts/studio/VoicePack.kt",
        )
        kotlin.exclude("**/BookParser.kt", "**/PdfParser.kt")
        listOf("AloudBuilder", "DialogueSplitter", "EmotionAnalyzer", "RoleTracker",
            "SentenceSplitter", "TextNormalizer", "TtsModels").forEach {
            kotlin.include("com/fullreader/app/tts/$it.kt")
        }
    }
}

dependencies {
    implementation("org.json:json:20240303")
    implementation("org.jsoup:jsoup:1.18.1")
    implementation("com.positiondev.epublib:epublib-core:3.1") {
        exclude(group = "xmlpull", module = "xmlpull")
    }
    implementation("org.apache.pdfbox:pdfbox:2.0.37")
    testImplementation("junit:junit:4.13.2")
}

tasks.register<Sync>("installReader") {
    from(tasks.jar)
    from(configurations.runtimeClasspath)
    into(layout.buildDirectory.dir("reader"))
}
