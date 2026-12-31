// The picture an ayah, a hadith or a dua is shared as, and the preview where it is made (docs/share-preview.md).
plugins { id("daura.compose") }

dependencies {
    implementation(project(":core:design"))
    implementation(project(":core:data"))
    implementation(project(":core:audio"))
    implementation(project(":core:media"))
    api(project(":core:content"))
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.test.junit4)
    testImplementation(libs.datastore)
    testImplementation(libs.room.runtime)
    testImplementation(libs.okhttp)
    debugImplementation(libs.compose.test.manifest)
}
