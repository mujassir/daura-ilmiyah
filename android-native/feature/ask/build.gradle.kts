import com.android.build.api.variant.LibraryAndroidComponentsExtension

plugins { id("daura.feature") }

android {
    buildFeatures.buildConfig = true
    defaultConfig.buildConfigField("String", "ASK_API_URL", "\"${providers.gradleProperty("daura.askApiUrl").get()}\"")
}

/** The Urdu words in Latin letters. The iPhone app keeps them beside its code, not among the resources that `core:content` copies. */
abstract class CopyRomanUrdu : DefaultTask() {
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val from: RegularFileProperty
    @get:OutputDirectory abstract val into: DirectoryProperty
    @TaskAction fun copy() { from.get().asFile.copyTo(into.get().file("ask-roman-urdu.txt").asFile, overwrite = true) }
}
val copyRomanUrdu = tasks.register<CopyRomanUrdu>("copyRomanUrdu") { from = rootProject.layout.projectDirectory.file("../ios/Daura/AskRomanUrdu.txt") }
extensions.getByType<LibraryAndroidComponentsExtension>().onVariants { it.sources.assets?.addGeneratedSourceDirectory(copyRomanUrdu, CopyRomanUrdu::into) }

dependencies {
    implementation(project(":core:audio"))
    implementation(project(":core:media"))
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.test.junit4)
    testImplementation(libs.datastore)
    testImplementation(libs.room.runtime)
    testImplementation(libs.okhttp.mockwebserver)
    debugImplementation(libs.compose.test.manifest)
}
