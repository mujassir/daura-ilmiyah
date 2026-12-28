plugins { id("daura.feature") }

dependencies {
    implementation(project(":core:audio"))
    implementation(project(":feature:prayer"))
    api(libs.play.update) // the app puts it together
    implementation(libs.coroutines.play)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.test.junit4)
    debugImplementation(libs.compose.test.manifest)
}
