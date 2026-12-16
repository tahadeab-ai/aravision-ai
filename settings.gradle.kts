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
        }
    }; mavenCentral() }
}
rootProject.name = "AraVision"
include(":app", ":core:common", ":core:database", ":core:opencv", ":core:pdf", ":core:inference", ":feature:scanner", ":feature:library", ":feature:sandbox")
