pluginManagement {
    repositories {
        google()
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

rootProject.name = "finance-controller"

include(":app")
include(":core:domain")
include(":core:database")
include(":core:data")
include(":core:network")
include(":core:designsystem")
include(":feature:transactions")
include(":feature:sankey")
include(":feature:planning")
include(":feature:widgets")
include(":server")
