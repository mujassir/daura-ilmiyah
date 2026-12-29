plugins { id("daura.feature") }

dependencies {
    implementation(project(":core:audio"))
    implementation(libs.biometric)
    implementation(libs.fragment)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.test.junit4)
    testImplementation(libs.datastore)
    testImplementation(libs.okhttp)
    debugImplementation(libs.compose.test.manifest)
}
