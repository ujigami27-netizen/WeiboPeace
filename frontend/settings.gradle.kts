pluginManagement {
    repositories {
        google {
            mavenContent {
                includeGroupAndSubgroups("androidx")
                includeGroupAndSubgroups("com.android")
                includeGroupAndSubgroups("com.google")
            }
        }
        mavenCentral()
        // Maven Central 备用主机（同一中央仓的另一 CDN 入口）：主站 repo.maven.apache.org
        // 抽风/限流时（如 kotlin-stdlib 2.4.21 明明存在却 Could not find）自动落到这里，
        // 避免单源抖动整包失败。版本本身没问题，不要为此降 Kotlin。
        maven { url = uri("https://repo1.maven.org/maven2/") }
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google {
            mavenContent {
                includeGroupAndSubgroups("androidx")
                includeGroupAndSubgroups("com.android")
                includeGroupAndSubgroups("com.google")
                // zxing 发布在 Maven Central，不在 Google Maven；不排除的话会被这个仓库拦下来。
                excludeGroup("com.google.zxing")
            }
        }
        mavenCentral()
        // Maven Central 备用主机（同一中央仓的另一 CDN 入口）：主站 repo.maven.apache.org
        // 抽风/限流时（如 kotlin-stdlib 2.4.21 明明存在却 Could not find）自动落到这里，
        // 避免单源抖动整包失败。版本本身没问题，不要为此降 Kotlin。
        maven { url = uri("https://repo1.maven.org/maven2/") }
    }
}

rootProject.name = "mibo"
include(":app")
