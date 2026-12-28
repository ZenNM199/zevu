buildscript {
    repositories {
        maven { url = uri("file:///home/hatch/workspace/maven-mirror") }
        google()
        mavenCentral()
    }
    dependencies {
        classpath("com.android.tools.build:gradle:8.13.2")
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.0.21")
    }
}

allprojects {
    configurations.configureEach {
        exclude(group = "androidx.lifecycle", module = "lifecycle-runtime-ktx")
    }
    repositories {
        maven { url = uri("file:///home/hatch/workspace/maven-mirror") }
        google()
        mavenCentral()
    }
}

tasks.register("clean").configure {
    delete("build")
}

