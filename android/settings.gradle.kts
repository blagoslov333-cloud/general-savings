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

rootProject.name = "Blagoslov333Money"

include(
    ":core-domain",
    ":receipt-parser",
    ":bridge-contract",
    ":data-room",
    ":capture-ocr",
    ":app",
)
