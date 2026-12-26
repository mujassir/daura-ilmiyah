plugins { id("daura.feature") }

dependencies {
    implementation(project(":core:share"))
    implementation(project(":core:audio"))
    implementation(project(":feature:prayer"))
    implementation(project(":feature:quran"))
}
