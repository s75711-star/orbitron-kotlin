plugins {
    kotlin("multiplatform") version "2.4.0"
}

group = "com.orbitron"
version = "1.0.0"

kotlin {
    js {
        browser {
            commonWebpackConfig {
                outputFileName = "orbitron-kotlin.js"
            }
            binaries.executable()
        }
    }

    sourceSets {
        jsMain.dependencies {
            // Uses Kotlin/JS standard library + org.w3c.* browser APIs (no extra deps required).
        }
    }
}
