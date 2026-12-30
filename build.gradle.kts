import com.android.build.api.dsl.ApplicationExtension
import java.util.Properties

plugins {
    id("com.android.application") version "8.7.3" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
}

fun props(path: String) = Properties().apply { rootDir.resolve(path).reader().use { load(it) } }

val key = props("signing/key.properties")
val updatesRepo = props("store.properties").getProperty("repo", "").trim()
    .ifEmpty { System.getenv("GITHUB_REPOSITORY") ?: "" }
// رقم البناء من الوقت: كل نسخة جديدة رقمها أكبر من اللي قبلها
val buildCode = (System.currentTimeMillis() / 60000).toInt()

subprojects {
    plugins.withId("com.android.application") {
        extensions.configure<ApplicationExtension> {
            compileSdk = 35
            defaultConfig {
                minSdk = 26
                targetSdk = 35
                versionCode = buildCode
                versionName = "1.0.0"
            }
            // توقيع ثابت للتلاتة: بدونه أندرويد بيرفض التحديث فوق النسخة القديمة
            val release = signingConfigs.create("sham") {
                storeFile = rootDir.resolve("signing/release.jks")
                storePassword = key.getProperty("password")
                keyAlias = key.getProperty("alias")
                keyPassword = key.getProperty("password")
            }
            buildTypes.getByName("release").signingConfig = release
            compileOptions {
                sourceCompatibility = JavaVersion.VERSION_17
                targetCompatibility = JavaVersion.VERSION_17
            }
            lint { checkReleaseBuilds = false; abortOnError = false }
            buildFeatures { buildConfig = true }
            defaultConfig.buildConfigField("String", "REPO", "\"$updatesRepo\"")
            sourceSets.getByName("main").java.srcDir(rootDir.resolve("common/java"))
        }
        tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
            compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
        }
    }
}
