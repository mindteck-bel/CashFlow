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

rootProject.name = "CashFlow"

include(
    ":app",
    ":core",
    ":core-design-system",
    ":core-ui",
    ":core-security",
    ":core-database",
    ":feature-authentication",
    ":feature-dashboard",
    ":feature-transactions",
    ":feature-sms",
    ":feature-clarification",
    ":feature-subscriptions",
    ":feature-accounts",
    ":feature-insights",
    ":feature-settings",
    ":feature-backup",
)
