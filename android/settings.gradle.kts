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
rootProject.name = "Bastion"
include(":app")
include(":core:model")
include(":core:ui")
include(":core:testing")
include(":core:network")
include(":core:data")
include(":core:domain")
include(":feature:login")
include(":feature:home")
include(":feature:tenants")
include(":feature:tenant-detail")
include(":feature:calendar")
include(":feature:files")
include(":feature:works")
include(":feature:property")
include(":feature:finance")
include(":feature:security")
include(":feature:design")
include(":feature:timeline")
