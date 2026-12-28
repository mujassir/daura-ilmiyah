plugins { id("daura.feature") }

val server = providers.gradleProperty("daura.quizApiUrl")
val local = providers.gradleProperty("daura.quizApiUrlDebug")

android {
    buildFeatures.buildConfig = true
    defaultConfig.buildConfigField("String", "QUIZ_API_URL", "\"${server.get()}\"")
    // A server on this computer, for debug builds only.
    buildTypes { debug { local.orNull?.takeIf { it.isNotBlank() }?.let { buildConfigField("String", "QUIZ_API_URL", "\"$it\"") } } }
}

dependencies {
    implementation(project(":core:media"))
    implementation(libs.work)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.test.junit4)
    testImplementation(libs.datastore)
    testImplementation(libs.room.runtime)
    testImplementation(libs.okhttp.mockwebserver)
    debugImplementation(libs.compose.test.manifest)
}
