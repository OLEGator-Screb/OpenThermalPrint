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
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "OpenThermalPrint"

include(":app")
include(":core:model")
include(":core:common")
include(":core:designsystem")
include(":core:haptics")
include(":core:i18n")
include(":core:printing")
include(":core:logging")
include(":core:data")
include(":feature:printers")
include(":feature:print")
include(":feature:plugins")
include(":feature:history")
include(":feature:settings")
include(":sdk:plugin-api")
include(":samples:sample-plugin")
include(":samples:flashtoy-ypl-plugin")
