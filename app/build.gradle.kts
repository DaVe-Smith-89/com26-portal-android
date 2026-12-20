import groovy.json.JsonSlurper
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// One app per institution: -Pinstitution=<id> picks a folder in institutions/ (default com26) with
// its name, package id, server, colour and icons. Nothing institution-specific lives in the code.
val institution = providers.gradleProperty("institution").getOrElse("com26")
val institutionDir = rootProject.layout.projectDirectory.dir("institutions/$institution")
val settings = providers.fileContents(institutionDir.file("institution.json")).asText
    .map { JsonSlurper().parseText(it) as Map<*, *> }.get()

/**
 * The Firebase project that carries pushes, from institutions/<id>/google-services.json (not in
 * git). It lists an app per package name; a build that isn't in it works without pushes.
 */
val firebase = providers.fileContents(institutionDir.file("google-services.json")).asText
    .map { JsonSlurper().parseText(it) as Map<*, *> }.orNull

fun com.android.build.api.dsl.VariantDimension.firebaseFor(packageName: String) {
    val project = firebase?.get("project_info") as? Map<*, *>
    val client = (firebase?.get("client") as? List<*>).orEmpty().map { it as Map<*, *> }.find {
        ((it["client_info"] as Map<*, *>)["android_client_info"] as? Map<*, *>)?.get("package_name") == packageName
    }
    val app = (client?.get("client_info") as? Map<*, *>)?.get("mobilesdk_app_id")
    val key = ((client?.get("api_key") as? List<*>)?.firstOrNull() as? Map<*, *>)?.get("current_key")
    fun field(name: String, value: Any?) = buildConfigField("String", name, "\"${if (app == null) "" else value ?: ""}\"")
    field("FIREBASE_PROJECT", project?.get("project_id"))
    field("FIREBASE_SENDER", project?.get("project_number"))
    field("FIREBASE_APP", app)
    field("FIREBASE_KEY", key)
}

fun setting(key: String) = settings[key] as? String ?: error("institutions/$institution/institution.json has no \"$key\"")

val appVersion = providers.gradleProperty("portal.version").get()
val (major, minor, patch) = appVersion.split(".").map(String::toInt)

// The key that signs releases, from the environment or keystore.properties (neither is in git). An
// update only installs over a version signed with the same key.
val signing = Properties().apply {
    providers.fileContents(rootProject.layout.projectDirectory.file("keystore.properties")).asText.orNull?.let { load(it.reader()) }
    for (name in listOf("file", "password", "alias", "keyPassword")) {
        providers.environmentVariable("PORTAL_KEY_${name.uppercase()}").orNull?.let { setProperty(name, it) }
    }
}

// Debug and preview builds talk to the portal on this computer (adb reverse tcp:8000 tcp:8000).
val localApi = providers.gradleProperty("apiUrl").getOrElse("http://localhost:8000")
val releaseServer = providers.gradleProperty("apiUrl").getOrElse(setting("apiUrl"))

android {
    namespace = "app.thedoctor.portal"
    compileSdk { version = release(37) { minorApiLevel = 2 } }

    defaultConfig {
        applicationId = setting("package")
        minSdk = 26
        targetSdk = 37
        versionCode = major * 10_000 + minor * 100 + patch
        versionName = appVersion
        resValue("string", "app_name", setting("name"))
        buildConfigField("String", "INSTITUTION", "\"$institution\"")
        buildConfigField("String", "ACCENT", "\"${setting("accent")}\"")
        buildConfigField("String", "GITHUB_REPO", "\"${setting("githubRepo")}\"")
        buildConfigField("String", "API_URL", "\"$releaseServer\"")
    }

    sourceSets.named("main") { res.directories.add(institutionDir.dir("res").asFile.path) }

    signingConfigs {
        if (signing.getProperty("file") != null) {
            create("release") {
                storeFile = file(signing.getProperty("file"))
                storePassword = signing.getProperty("password")
                keyAlias = signing.getProperty("alias") ?: "portal"
                keyPassword = signing.getProperty("keyPassword") ?: signing.getProperty("password")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            firebaseFor("${setting("package")}.debug")
            resValue("string", "app_name", "${setting("name")} debug")
            buildConfigField("String", "API_URL", "\"$localApi\"")
        }
        release {
            signingConfig = signingConfigs.findByName("release")
            firebaseFor(setting("package"))
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        // As fast as a release, for trying on a phone: optimised, but with the local server and debug key.
        create("preview") {
            initWith(getByName("release"))
            applicationIdSuffix = ".preview"
            firebaseFor("${setting("package")}.preview")
            signingConfig = signingConfigs.getByName("debug")
            resValue("string", "app_name", "${setting("name")} preview")
            buildConfigField("String", "API_URL", "\"$localApi\"")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
        resValues = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // English only, so the libraries' translations stay out of the app.
    androidResources { localeFilters += "en" }

    packaging { resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/*.version", "/kotlin/**", "/kotlin-tooling-metadata.json", "/DebugProbesKt.bin") }

    // `./gradlew lint` checks the app; release builds don't repeat it.
    lint { checkReleaseBuilds = false }
}

kotlin {
    compilerOptions {
        optIn.addAll(
            "androidx.compose.foundation.ExperimentalFoundationApi",
            "androidx.compose.material3.ExperimentalMaterial3Api",
            "androidx.compose.material3.ExperimentalMaterial3ExpressiveApi",
        )
    }
}

// A release that can't reach a portal is no use to anyone, so it isn't built.
tasks.matching { it.name == "preReleaseBuild" }.configureEach {
    inputs.property("server", releaseServer)
    doFirst {
        val server = inputs.properties["server"] as String
        check(server.startsWith("https://") && !server.contains("example.com")) {
            "Set \"apiUrl\" in institution.json to the portal's real https:// address before building a release (now: $server)."
        }
    }
}

composeCompiler {
    stabilityConfigurationFiles.add(layout.projectDirectory.file("compose-stability.conf"))
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.profileinstaller)
    implementation(libs.coroutines.android)
    implementation(libs.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.firebase.messaging)

    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
}
