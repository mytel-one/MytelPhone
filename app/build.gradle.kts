import com.android.build.gradle.internal.tasks.factory.dependsOn
import com.google.firebase.crashlytics.buildtools.gradle.CrashlyticsExtension
import com.google.firebase.crashlytics.buildtools.gradle.CrashlyticsPlugin
import com.google.gms.googleservices.GoogleServicesPlugin
import java.io.BufferedReader
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipFile
import java.util.Properties
import java.util.concurrent.TimeUnit

plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.kapt)
    alias(libs.plugins.ktlint)
    alias(libs.plugins.jetbrainsKotlinAndroid)
    alias(libs.plugins.navigation)
}

val packageName = "one.mytel.softphone"
val mytelVersion = "3.2.4"
val mytelSdkVersion = "3.2.4"
val arm64DeviceTest = providers.gradleProperty("mytel.arm64DeviceTest").orElse("false").get().toBooleanStrict()
val localSdkAar = providers.gradleProperty("mytel.sdkAar")
val checkedSdk = configurations.create("checkedMyTelSipSdk") {
    isCanBeConsumed = false
    isCanBeResolved = true
    isTransitive = false
}
val useDifferentPackageNameForDebugBuild = providers.gradleProperty("mytel.debugSideBySide")
    .map(String::toBoolean)
    .orElse(false)
    .get()

val sdkPath = providers.gradleProperty("LinphoneSdkBuildDir").get()
val googleServices = File(projectDir.absolutePath + "/google-services.json")
val linphoneLibs = File("$sdkPath/libs/")
val linphoneDebugLibs = File("$sdkPath/libs-debug/")
val firebaseCloudMessagingAvailable = googleServices.exists()
val crashlyticsAvailable = googleServices.exists() && linphoneLibs.exists() && linphoneDebugLibs.exists()

if (firebaseCloudMessagingAvailable) {
    println("google-services.json found, enabling Firebase CloudMessaging feature")
    apply<GoogleServicesPlugin>()
} else {
    println("google-services.json not found, disabling Firebase CloudMessaging feature")
}
if (crashlyticsAvailable) {
    println("google-services.json found and Linphone SDK libs-debug folder found, enabling Crashlytics feature")
    apply<CrashlyticsPlugin>()
} else {
    println("Crashlytics has been disabled because either google-services.json file wasn't found or local Linphone SDK build folder isn't configured")
}

var gitVersion = "1.3.0"
var gitBranch = ""

fun gitCommand(vararg args: String): String? {
    return try {
        val process = ProcessBuilder()
            .command("git", *args)
            .directory(project.rootDir)
            .start()
        val finished = process.waitFor(5, TimeUnit.SECONDS)
        if (!finished || process.exitValue() != 0) {
            null
        } else {
            process.inputStream.bufferedReader().use(BufferedReader::readText).trim().ifEmpty { null }
        }
    } catch (e: Exception) {
        null
    }
}

run {
    val gitDescribe = gitCommand("describe", "--abbrev=0")
    val gitCommitHash = gitCommand("rev-parse", "--short", "HEAD")
    gitBranch = gitCommand("name-rev", "--name-only", "HEAD") ?: ""

    gitVersion = if (gitDescribe != null) {
        val gitCommitsCount = gitCommand("rev-list", "$gitDescribe..HEAD", "--count")
        if (gitCommitsCount == "0") {
            gitDescribe
        } else {
            "$gitDescribe.${gitCommitsCount ?: "0"}+$gitCommitHash"
        }
    } else {
        // No tag in this clone (shallow checkout or fresh repository):
        // fall back to a versionName-based scheme so file names are never empty.
        val commitCount = gitCommand("rev-list", "--count", "HEAD") ?: "0"
        "2.0.0.$commitCount" + (gitCommitHash?.let { "+$it" } ?: "")
    }
    println("Computed git version: $gitVersion")
}

configurations {
    implementation { isCanBeResolved = true }
}

val verifyMyTelSipSdk = tasks.register("verifyMyTelSipSdk") {
    val artifactPins = rootProject.file("native-sdk/artifacts.sha256.properties")
    val enginePins = rootProject.file("native-sdk/engines.sha256.properties")
    inputs.file(artifactPins)
    inputs.file(enginePins)
    inputs.files(checkedSdk)
    inputs.property("arm64DeviceTest", arm64DeviceTest)
    doLast {
        fun sha256(stream: InputStream): String {
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(64 * 1024)
            var count = stream.read(buffer)
            while (count >= 0) {
                digest.update(buffer, 0, count)
                count = stream.read(buffer)
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
        val expectedArtifact = Properties().apply { artifactPins.inputStream().use { load(it) } }
        val buildScope = if (arm64DeviceTest) "arm64DeviceTest" else "universal"
        val archive = checkedSdk.singleFile
        check(archive.inputStream().buffered().use { sha256(it) } == expectedArtifact.getProperty(buildScope)) {
            "The Android SIP SDK archive differs from its verified MyTel SHA-256."
        }
        val expected = Properties().apply { enginePins.inputStream().use { load(it) } }
        val abis = if (arm64DeviceTest) setOf("arm64-v8a") else setOf("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
        ZipFile(archive).use { sdk ->
            val nativeEntries = sdk.entries().asSequence().filter { it.name.startsWith("jni/") && it.name.endsWith(".so") }.toList()
            check(nativeEntries.map { it.name.substringAfter("jni/").substringBefore("/") }.toSet() == abis) {
                "The selected SIP SDK does not contain exactly the requested Android ABIs."
            }
            for (abi in abis) {
                val engine = nativeEntries.single { it.name == "jni/$abi/liblinphone.so" }
                val actual = sdk.getInputStream(engine).use { sha256(it) }
                check(expected.getProperty(abi) == actual) { "The SIP engine for $abi differs from the verified MyTel build." }
            }
        }
    }
}
project.tasks.preBuild.dependsOn(verifyMyTelSipSdk)

androidComponents.beforeVariants { variant ->
    if (arm64DeviceTest && variant.buildType != "deviceTest") variant.enable = false
}

android {
    namespace = "org.linphone"
    compileSdk = 37

    defaultConfig {
        applicationId = packageName
        minSdk = 24
        targetSdk = 37
        versionCode = 30204
        versionName = mytelVersion

        // Match the declared English-only interface. Message/contact text
        // remains Unicode; unused inherited UI translations are not shipped.
        resourceConfigurations += "en"

        manifestPlaceholders["appAuthRedirectScheme"] = packageName

        ndk {
            //noinspection ChromeOsAbiSupport
            abiFilters += if (arm64DeviceTest) listOf("arm64-v8a") else listOf("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
        }
    }

    applicationVariants.all {
        val variant = this
        variant.outputs
            .map { it as com.android.build.gradle.internal.api.BaseVariantOutputImpl }
            .forEach { output ->
                output.outputFileName = "MytellPhone-${variant.buildType.name}-v$mytelVersion.apk"
            }
    }

    // MyTel: keystore.properties is deliberately not committed; a clean
    // checkout can build debug APKs. Release packaging requires the production key.
    val keystorePropertiesFile = rootProject.file(providers.gradleProperty("mytel.signingProperties").orElse("keystore.properties").get())
    val keystoreProperties = Properties()
    if (keystorePropertiesFile.exists()) {
        keystorePropertiesFile.inputStream().use { keystoreProperties.load(it) }
    } else {
        println("Release signing is unavailable; debug builds remain available")
    }

    signingConfigs {
        create("release") {
            val keyStorePath = keystoreProperties["storeFile"] as? String
            val keyStore = keyStorePath?.let { keystorePropertiesFile.parentFile.resolve("app").resolve(it) }
            if (keyStore != null && keyStore.exists() && keystorePropertiesFile.exists()) {
                storeFile = keyStore
                storePassword = keystoreProperties["storePassword"] as String
                keyAlias = keystoreProperties["keyAlias"] as String
                keyPassword = keystoreProperties["keyPassword"] as String
                println("Release signing configured")
            } else {
                tasks.matching { it.name == "packageRelease" || it.name == "validateSigningRelease" }.configureEach {
                    doFirst {
                        error("Release signing requires the existing production keystore and private keystore.properties. Use assembleDebug for development.")
                    }
                }
            }
        }
    }

    buildTypes {
        getByName("debug") {
            if (useDifferentPackageNameForDebugBuild) {
                applicationIdSuffix = ".debug"
            }
            isDebuggable = true
            isJniDebuggable = true

            val appVersion = mytelVersion
            val appBranch = gitBranch
            println("Debug flavor app version is [$appVersion], app branch is [$appBranch]")
            resValue("string", "linphone_app_version", appVersion)
            resValue("string", "linphone_app_branch", appBranch)
            if (useDifferentPackageNameForDebugBuild) {
                resValue("string", "file_provider", "$packageName.debug.fileprovider")
            } else {
                resValue("string", "file_provider", "$packageName.fileprovider")
            }
            resValue("string", "linphone_openid_callback_scheme", packageName)

            if (crashlyticsAvailable) {
                val path = File("$sdkPath/libs-debug/").toString()
                configure<CrashlyticsExtension> {
                    nativeSymbolUploadEnabled = true
                    unstrippedNativeLibsDir = path
                }
            }
            buildConfigField("Boolean", "CRASHLYTICS_ENABLED", crashlyticsAvailable.toString())
        }

        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = signingConfigs.getByName("release")

            val appVersion = mytelVersion
            val appBranch = "v$mytelVersion"
            println("Release flavor app version is [$appVersion], app branch is [$appBranch]")
            resValue("string", "linphone_app_version", appVersion)
            resValue("string", "linphone_app_branch", appBranch)
            resValue("string", "file_provider", "$packageName.fileprovider")
            resValue("string", "linphone_openid_callback_scheme", packageName)

            if (crashlyticsAvailable) {
                val path = File("$sdkPath/libs-debug/").toString()
                configure<CrashlyticsExtension> {
                    nativeSymbolUploadEnabled = true
                    unstrippedNativeLibsDir = path
                }
            }
            buildConfigField("Boolean", "CRASHLYTICS_ENABLED", crashlyticsAvailable.toString())
        }
        if (arm64DeviceTest) {
            create("deviceTest") {
                initWith(getByName("release"))
                isMinifyEnabled = false
                isShrinkResources = false
                matchingFallbacks += "release"
            }
        }
    }

    compileOptions {
        // Keep java.time available on Android 7/8 without changing date semantics.
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        dataBinding = true
        buildConfig = true
        resValues = true
    }

    lint {
        abortOnError = true
    }

    packaging {
        jniLibs {
            // CafeBazaar's official signer embeds bundletool 1.11, which only
            // ZIP-aligns stored native libraries to 4 KB. Extract compressed
            // libraries at install time; the SDK's ELF 16 KB alignment remains.
            // The verified engine is already stripped. Preserve its published ELF digest.
            keepDebugSymbols += "**/liblinphone.so"
            useLegacyPackaging = true
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation(libs.bcprov)
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
    implementation(libs.androidx.annotations)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.constraint.layout)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.splashscreen)
    implementation(libs.androidx.telecom)
    implementation(libs.androidx.media)
    implementation(libs.androidx.recyclerview)
    implementation(libs.androidx.swiperefreshlayout)
    implementation(libs.androidx.slidingpanelayout)
    implementation(libs.androidx.window)
    implementation(libs.androidx.gridlayout)
    implementation(libs.androidx.security.crypto.ktx)
    implementation(libs.androidx.navigation.fragment.ktx)
    implementation(libs.androidx.navigation.ui.ktx)
    implementation(libs.androidx.emoji2)
    implementation(libs.androidx.car)

    // https://github.com/google/flexbox-layout/blob/main/LICENSE Apache v2.0
    implementation(libs.google.flexbox)
    // https://github.com/material-components/material-components-android/blob/master/LICENSE Apache v2.0
    implementation(libs.google.material)
    // To be able to parse native crash tombstone and print them with SDK logs the next time the app will start
    implementation(libs.google.protobuf)

    implementation(platform(libs.google.firebase.bom))
    implementation(libs.google.firebase.messaging)
    if (crashlyticsAvailable) {
        implementation(libs.google.firebase.crashlytics)
    } else {
        compileOnly(libs.google.firebase.crashlytics)
    }

    // https://github.com/coil-kt/coil/blob/main/LICENSE.txt Apache v2.0
    implementation(libs.coil)
    implementation(libs.coil.gif)
    implementation(libs.coil.svg)
    implementation(libs.coil.video)
    // https://github.com/tommybuonomo/dotsindicator/blob/master/LICENSE Apache v2.0
    implementation(libs.dots.indicator)
    // https://github.com/Baseflow/PhotoView/blob/master/LICENSE Apache v2.0
    implementation(libs.photoview)
    // https://github.com/openid/AppAuth-Android/blob/master/LICENSE Apache v2.0
    implementation(libs.openid.appauth)

    val sipSdk = if (localSdkAar.isPresent) {
        files(rootProject.file(localSdkAar.get()))
    } else {
        "one.mytel.sdk:sip-android:$mytelSdkVersion@aar"
    }
    implementation(sipSdk)
    add(checkedSdk.name, sipSdk)

    testImplementation(libs.junit)
    testImplementation(libs.mockk)
    testImplementation(libs.org.json)
}

configure<org.jlleitschuh.gradle.ktlint.KtlintExtension> {
    android.set(true)
    ignoreFailures.set(true)
    additionalEditorconfig.set(
        mapOf(
            "max_line_length" to "120",
            "ktlint_standard_max-line-length" to "disabled",
            "ktlint_standard_function-signature" to "disabled",
            "ktlint_standard_no-blank-line-before-rbrace" to "disabled",
            "ktlint_standard_no-empty-class-body" to "disabled",
            "ktlint_standard_annotation-spacing" to "disabled",
            "ktlint_standard_class-signature" to "disabled",
            "ktlint_standard_function-expression-body" to "disabled",
            "ktlint_standard_function-type-modifier-spacing" to "disabled",
            "ktlint_standard_if-else-wrapping" to "disabled",
            "ktlint_standard_argument-list-wrapping" to "disabled",
            "ktlint_standard_trailing-comma-on-call-site" to "disabled",
            "ktlint_standard_trailing-comma-on-declaration-site" to "disabled",
            "ktlint_standard_no-empty-first-line-in-class-body" to "disabled",
            "ktlint_standard_no-empty-first-line-in-method-block" to "disabled",
            "ktlint_standard_no-trailing-spaces" to "disabled",
            "ktlint_standard_no-blank-line-in-list" to "disabled",
            "ktlint_standard_no-multi-spaces" to "disabled",
            "ktlint_standard_try-catch-finally-spacing" to "disabled",
            "ktlint_standard_block-comment-initial-star-alignment" to "disabled",
            "ktlint_standard_spacing-between-declarations-with-comments" to "disabled",
            "ktlint_standard_no-consecutive-comments" to "disabled",
            "ktlint_standard_multiline-expression-wrapping" to "disabled",
            "ktlint_standard_parameter-list-wrapping" to "disabled",
            "ktlint_standard_comment-wrapping" to "disabled",
            "ktlint_standard_discouraged-comment-location" to "disabled",
            "ktlint_standard_string-template-indent" to "disabled",
            "ktlint_standard_parameter-list-spacing" to "disabled",
            "ktlint_standard_statement-wrapping" to "disabled",
            "ktlint_standard_import-ordering" to "disabled",
            "ktlint_standard_paren-spacing" to "disabled",
            "ktlint_standard_curly-spacing" to "disabled",
            "ktlint_standard_indent" to "disabled",
        )
    )
}
// Validation must not rewrite source files as a side effect of a build.

if (crashlyticsAvailable) {
    afterEvaluate {
        tasks.getByName("assembleDebug").finalizedBy(
            tasks.getByName("uploadCrashlyticsSymbolFileDebug"),
        )
        tasks.getByName("packageDebug").finalizedBy(
            tasks.getByName("uploadCrashlyticsSymbolFileDebug"),
        )
        tasks.getByName("assembleRelease").finalizedBy(
            tasks.getByName("uploadCrashlyticsSymbolFileRelease"),
        )
        tasks.getByName("packageRelease").finalizedBy(
            tasks.getByName("uploadCrashlyticsSymbolFileRelease"),
        )
    }
}
