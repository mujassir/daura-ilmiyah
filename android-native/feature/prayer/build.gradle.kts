import com.android.build.api.variant.LibraryAndroidComponentsExtension

plugins { id("daura.feature") }

/** The covers of the hadith books. The iPhone app keeps them in its asset catalog, at 3x, which is xxhdpi here. */
abstract class CopyBookCovers : DefaultTask() {
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE) abstract val from: DirectoryProperty
    @get:OutputDirectory abstract val into: DirectoryProperty
    @TaskAction fun copy() {
        val folder = into.get().asFile.apply { deleteRecursively() }.resolve("drawable-xxhdpi")
        from.get().asFile.walk().filter { it.extension == "png" }.forEach { it.copyTo(folder.resolve("hadith_book_${it.name}")) }
    }
}
val copyBookCovers = tasks.register<CopyBookCovers>("copyBookCovers") { from = rootProject.layout.projectDirectory.dir("../ios/Daura/Assets.xcassets/HadithBooks") }
extensions.getByType<LibraryAndroidComponentsExtension>().onVariants { it.sources.res?.addGeneratedSourceDirectory(copyBookCovers, CopyBookCovers::into) }

dependencies {
    implementation(project(":core:share"))
    implementation(project(":core:audio"))
    implementation(libs.play.location)
    implementation(libs.coroutines.play)
    implementation(libs.work)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.test.junit4)
    testImplementation(libs.datastore)
    testImplementation(libs.room.runtime)
    testImplementation(libs.okhttp)
    debugImplementation(libs.compose.test.manifest)
}
