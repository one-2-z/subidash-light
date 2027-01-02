plugins {
    // AGP already puts the Kotlin Gradle plugin on the parent classpath.
    id("org.jetbrains.kotlin.jvm")
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    sourceSets {
        getByName("main").kotlin.srcDir("upstream/app/src/main/java")
        getByName("test").kotlin.srcDir("upstream/app/src/test/java")
    }
}

dependencies {
    // Android provides XmlPullParser. Only the JVM tests need a parser implementation.
    compileOnly("net.sf.kxml:kxml2:2.3.0")
    testImplementation("net.sf.kxml:kxml2:2.3.0")
    testImplementation("junit:junit:4.13.2")
}
