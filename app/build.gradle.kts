plugins {
    id("com.android.application") version "8.2.0"
    id("org.jetbrains.kotlin.android") version "1.9.24"
}

android {
    namespace = "com.jarvis.pixel"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.jarvis.pixel"
        minSdk = 26
        targetSdk = 34
        versionCode = 21
        versionName = "4.0"
    }

    buildFeatures {
        compose = true
    }

    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.14"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

// Temporary diagnostic: capture build log + failure and push to a
// diagnostic branch (workflow only triggers on main). Remove after fix.
val diagnosticLog = StringBuilder()
try {
    val gradleInternal = gradle as org.gradle.api.internal.GradleInternal
    val loggingManager = gradleInternal.services.get(
        org.gradle.internal.logging.LoggingManagerInternal::class.java
    )
    loggingManager.addOutputEventListener { event ->
        try {
            val message = event.javaClass.getMethod("getMessage").invoke(event)?.toString()
            if (!message.isNullOrBlank()) {
                synchronized(diagnosticLog) { diagnosticLog.append(message).append('\n') }
            }
        } catch (_: Exception) {
        }
    }
} catch (_: Exception) {
}
gradle.buildFinished {
    val failure = this.failure
    if (failure != null) {
        try {
            val root = rootProject.projectDir
            val report = java.io.File(root, "build-diagnostic.txt")
            val stack = java.io.StringWriter()
            failure.printStackTrace(java.io.PrintWriter(stack))
            synchronized(diagnosticLog) {
                report.writeText(
                    "FAILURE STACK:\n" + stack.toString() +
                        "\n\nCAPTURED LOG (last 60000 chars):\n" +
                        diagnosticLog.toString().takeLast(60000)
                )
            }
            fun git(vararg args: String) {
                ProcessBuilder(listOf("git") + args.toList())
                    .directory(root).redirectErrorStream(true).start()
                    .apply { inputStream.readBytes(); waitFor() }
            }
            git("config", "user.email", "diagnostic@jarvis.local")
            git("config", "user.name", "JARVIS diagnostic")
            git("add", "-f", "build-diagnostic.txt")
            git("commit", "-m", "Build diagnostic log")
            git("push", "--force", "origin", "HEAD:refs/heads/build-diagnostic")
        } catch (_: Exception) {
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.1")
    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
}
