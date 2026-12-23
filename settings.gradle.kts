pluginManagement {
    repositories { google {
        content {
            includeGroupByRegex("androidx[.].*")
            includeGroupByRegex("com[.]android([.].*)?")
            includeGroupByRegex("com[.]google[.]testing[.].*")
            includeGroup("com.google.android.material")
        }
    }; mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google {
        content {
            includeGroupByRegex("androidx[.].*")
            includeGroupByRegex("com[.]android([.].*)?")
            includeGroupByRegex("com[.]google[.]testing[.].*")
            includeGroup("com.google.android.material")
            includeGroup("com.google.mlkit")
            includeGroup("com.google.android.gms")
            includeGroup("com.google.firebase")
            includeGroup("com.google.android.datatransport")
            includeGroup("com.google.android.odml")
            includeGroup("com.google.android.play")
        }
    }
        // Same Maven Central mirror used by the Robolectric CI runtime.
        maven("https://maven-central.storage-download.googleapis.com/maven2") {
            content { includeModule("org.robolectric","nativeruntime-dist-compat") }
        }
        mavenCentral()
        maven("https://jitpack.io") { content { includeGroup("cz.adaptech.tesseract4android") } }
    }
}
rootProject.name = "AraVision"
include(":app", ":core:common", ":core:database", ":core:opencv", ":core:pdf", ":core:inference", ":feature:scanner", ":feature:library", ":feature:sandbox")
