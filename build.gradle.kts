plugins {
    id("com.android.application") version "8.13.0" apply false
    id("com.android.library") version "8.13.0" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
}

// Shared values required by the pinned VirtualFaceCapture Android modules.
extra["compileSdkVersion"] = 36
extra["minSdkVersion"] = 24
extra["targetSdkVersion"] = 36
extra["ndkVer"] = "28.2.13676358"
extra["kotlin_ktx"] = "1.9.0"
