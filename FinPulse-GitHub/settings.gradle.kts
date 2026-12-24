pluginManagement { includeBuild("build-logic"); repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS); repositories { google(); mavenCentral() } }
rootProject.name = "FinPulse"
include(":app", ":core:model", ":core:database", ":core:network", ":core:ui", ":feature:dashboard", ":feature:transactions", ":feature:budgets", ":feature:analytics", ":feature:settings")
