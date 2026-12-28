pluginManagement {
    repositories {
        maven { url = uri("file:///home/hatch/workspace/maven-mirror") }
        gradlePluginPortal()
        google()
        mavenCentral()
    }
}
dependencyResolutionManagement {
    repositories {
        maven { url = uri("file:///home/hatch/workspace/maven-mirror") }
        google()
        mavenCentral()
    }
}
