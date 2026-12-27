pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        exclusiveContent {
            forRepository {
                maven { url = uri("https://maven.mozilla.org/maven2/") }
            }
            filter {
                includeGroupByRegex("org\\.mozilla.*")
            }
        }
        mavenCentral()
    }
}

rootProject.name = "Scify"
include(":app")
