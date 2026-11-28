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
    versionCatalogs {
        create("libs") {
            from(files("third_party/VirtualFaceCapture/gradle/libs.versions.toml"))
        }
    }
}

rootProject.name = "Live2DVtuberStudio"

include(":app")
include(":CommonData", ":OpenSeeFaceProcess", ":MediapipeFaceLandmark", ":facecapture-sdk", ":Live2D")

project(":CommonData").projectDir = file("third_party/VirtualFaceCapture/CommonData")
project(":OpenSeeFaceProcess").projectDir = file("third_party/VirtualFaceCapture/OpenSeeFaceProcess")
project(":MediapipeFaceLandmark").projectDir = file("third_party/VirtualFaceCapture/MediapipeFaceLandmark")
project(":facecapture-sdk").projectDir = file("third_party/VirtualFaceCapture/facecapture-sdk")
project(":Live2D").projectDir = file("third_party/VirtualFaceCapture/Live2D")
