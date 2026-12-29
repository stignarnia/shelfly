import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.ValueSource
import org.gradle.api.provider.ValueSourceParameters
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.io.File
import java.util.Properties

plugins {
  id("com.android.application")
  id("com.google.devtools.ksp")
  id("dagger.hilt.android.plugin")
}

android {
  compileOptions {
    isCoreLibraryDesugaringEnabled = true
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
  }

  androidResources {
    generateLocaleConfig = true

    // Which locales survive into the APK.
    // Kept in step with the res/values-* directories by scripts/check-config.sh, which fails if either side gains a locale the other lacks.
    localeFilters +=
      listOf(
        "en",
        "ar",
        "de",
        "da",
        "es",
        "fi",
        "fr",
        "it",
        "pl",
        "pt",
        "ro",
        "ru",
        "tr",
        "zh",
        "uk",
      )
  }

  buildFeatures {
    buildConfig = true
    viewBinding = true
  }

  bundle {
    language {
      enableSplit = false
    }
  }

  defaultConfig {
    applicationId = "xyz.stignarnia.shelfly"
    minSdk =
      libs.versions.minSdk
        .get()
        .toInt()
    targetSdk =
      libs.versions.targetSdk
        .get()
        .toInt()
    versionCode =
      libs.versions.versionCode
        .get()
        .toInt()
    versionName = libs.versions.versionName.get()

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  signingConfigs {
    // Both files are gitignored, so a fresh clone has neither.
    // Only declare the release signing config when they are actually present - otherwise every task, debug builds and unit tests included, fails at configuration time.
    val keystorePropertiesFile = rootProject.file("app/keystore.properties")
    val keystoreFile = file("keystore")

    if (keystorePropertiesFile.exists() && keystoreFile.exists()) {
      val keystoreProperties = Properties()
      keystorePropertiesFile.inputStream().use { keystoreProperties.load(it) }

      create("release") {
        storeFile = keystoreFile
        storePassword = keystoreProperties["storePassword"] as String
        keyAlias = keystoreProperties["keyAlias"] as String
        keyPassword = keystoreProperties["keyPassword"] as String
      }
    }
  }

  buildTypes {
    debug {
      applicationIdSuffix = ".debugoss"
      versionNameSuffix = "-debug"
      isMinifyEnabled = false
      // The debug launcher icon is the grey artwork in src/debug/res, which overrides src/main by resource merging.
      // Pointing the manifest at a differently named resource instead would hide both icon sets from lint, since it only ever analyses one variant.
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "r8-rules.pro")
    }
    release {
      isMinifyEnabled = true
      // Safe here because nothing resolves a resource by name at runtime - there is no Resources.getIdentifier call anywhere in the tree.
      isShrinkResources = true
      // Absent when no keystore is configured; the APK then builds unsigned.
      signingConfig = signingConfigs.findByName("release")
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "r8-rules.pro")
    }
  }

  lint {
    checkReleaseBuilds = false
  }

  // https://github.com/trakt/showly/issues/46#issuecomment-2324619155
  dependenciesInfo {
    // Disables dependency metadata when building APKs.
    includeInApk = false
    // Disables dependency metadata when building Android App Bundles.
    includeInBundle = false
  }

  namespace = "xyz.stignarnia.shelfly"
}

// The Hilt extension belongs to the project rather than to android {}, where Groovy's delegation happened to find it.
configure<dagger.hilt.android.plugin.HiltExtension> {
  enableExperimentalClasspathAggregation = true
}

// Stamps every debug build so consecutive ones can be told apart on the device.
// Without it they all report the same version and there is no way to see which build is installed.
//
// The stamp increases rather than being random: versionCode is an int and Android refuses to install a lower one over a higher one, so a random value would fail as soon as it landed below the installed build.
// Seconds since the epoch is monotonic and stays inside Integer.MAX until 2038.
//
// Read through a ValueSource, not directly: with the configuration cache on, a value computed while configuring is stored in the cache entry and replayed, which would hand every later build the same stamp.
abstract class BuildStamp : ValueSource<Long, ValueSourceParameters.None> {
  override fun obtain(): Long = System.currentTimeMillis() / 1000L
}

// Rewrites src/main/res/xml/shortcuts.xml for one variant, with every android:targetPackage set to that variant's package.
// The launcher takes that attribute only as a literal - a @string reference is stored unresolved and the shortcut fails to start - and the debug package carries a suffix, so the checked-in file can only be right for release.
// The checked-in file stays a real resource so that lint and check-config.sh still see the icons and labels it references.
// The rewritten copy wins at merge time because generated resource directories are merged after src/main/res, the same way src/debug/res is.
abstract class GenerateShortcutsTask : DefaultTask() {
  @get:InputFile
  @get:PathSensitive(PathSensitivity.RELATIVE)
  abstract val shortcutsFile: RegularFileProperty

  @get:Input
  abstract val applicationId: Property<String>

  @get:OutputDirectory
  abstract val outputDirectory: DirectoryProperty

  @TaskAction
  fun generate() {
    val original = shortcutsFile.get().asFile.readText()
    val targetPackage = Regex("android:targetPackage=\"[^\"]*\"")
    // Without this a reformatted file would pass through unchanged and ship debug shortcuts that open the release app again.
    check(targetPackage.containsMatchIn(original)) { "No android:targetPackage found in ${shortcutsFile.get().asFile}" }
    val shortcuts = original.replace(targetPackage) { "android:targetPackage=\"${applicationId.get()}\"" }
    outputDirectory.file("xml/shortcuts.xml").get().asFile.apply {
      parentFile.mkdirs()
      writeText(shortcuts)
    }
  }
}

// Generates Fastlane and F-Droid changelogs under fastlane/metadata/android/<locale>/changelogs/<versionCode>.txt from app/src/main/assets/release_notes*.txt.
// The in-app release notes assets remain the single source of truth.
// The first line with the version heading is stripped so store changelogs stay within character limits.
abstract class ExportFastlaneChangelogsTask : DefaultTask() {
  @get:InputDirectory
  @get:PathSensitive(PathSensitivity.RELATIVE)
  abstract val assetsDirectory: DirectoryProperty

  @get:Input
  abstract val versionCode: Property<String>

  @get:OutputDirectory
  abstract val fastlaneMetadataDirectory: DirectoryProperty

  @TaskAction
  fun export() {
    val code = versionCode.get()
    val localeMapping =
      mapOf(
        "release_notes.txt" to "en-US",
        "release_notes-ar.txt" to "ar",
        "release_notes-da.txt" to "da-DK",
        "release_notes-de.txt" to "de-DE",
        "release_notes-es.txt" to "es-ES",
        "release_notes-fi.txt" to "fi-FI",
        "release_notes-fr.txt" to "fr-FR",
        "release_notes-it.txt" to "it-IT",
        "release_notes-pl.txt" to "pl-PL",
        "release_notes-pt.txt" to "pt-BR",
        "release_notes-ro.txt" to "ro",
        "release_notes-ru.txt" to "ru-RU",
        "release_notes-tr.txt" to "tr-TR",
        "release_notes-uk.txt" to "uk",
        "release_notes-zh.txt" to "zh-CN",
      )

    val assetsDir = assetsDirectory.get().asFile
    val metadataDir = fastlaneMetadataDirectory.get().asFile

    localeMapping.forEach { (assetName, fastlaneLocale) ->
      val assetFile = File(assetsDir, assetName)
      check(assetFile.exists()) { "Missing release notes asset: ${assetFile.path}" }
      val lines = assetFile.readLines()
      val changelogContent =
        lines
          .drop(1)
          .dropWhile { it.isBlank() }
          .joinToString("\n")
          .trim()
      check(changelogContent.isNotEmpty()) { "No changelog notes found in ${assetFile.path}" }
      check(changelogContent.length <= 500) {
        "Changelog for $fastlaneLocale exceeds 500 characters (${changelogContent.length} chars) in ${assetFile.path}"
      }

      val changelogDir = File(metadataDir, "$fastlaneLocale/changelogs")
      changelogDir.mkdirs()
      val targetFile = File(changelogDir, "$code.txt")
      targetFile.writeText(changelogContent + "\n")
    }
  }
}

extensions.configure<com.android.build.api.variant.ApplicationAndroidComponentsExtension>("androidComponents") {
  onVariants(selector().withBuildType("debug")) { variant ->
    val releaseName = libs.versions.versionName.get()
    val stamp = providers.of(BuildStamp::class.java) {}
    variant.outputs.forEach { output ->
      output.versionCode.set(stamp.map { it.toInt() })
      output.versionName.set(stamp.map { "$releaseName-debug-$it" })
    }
  }

  onVariants { variant ->
    val generateShortcuts =
      tasks.register<GenerateShortcutsTask>("generate${variant.name.replaceFirstChar { it.uppercase() }}Shortcuts") {
        shortcutsFile.set(layout.projectDirectory.file("src/main/res/xml/shortcuts.xml"))
        applicationId.set(variant.applicationId)
      }
    variant.sources.res?.addGeneratedSourceDirectory(generateShortcuts, GenerateShortcutsTask::outputDirectory)
  }
}

val exportFastlaneChangelogs =
  tasks.register<ExportFastlaneChangelogsTask>("exportFastlaneChangelogs") {
    assetsDirectory.set(layout.projectDirectory.dir("src/main/assets"))
    versionCode.set(libs.versions.versionCode)
    fastlaneMetadataDirectory.set(layout.projectDirectory.dir("../fastlane/metadata/android"))
  }

tasks.named("preBuild").configure {
  dependsOn(exportFastlaneChangelogs)
}

dependencies {
  implementation(project(":common"))
  implementation(project(":data-remote"))
  implementation(project(":data-local"))
  implementation(project(":repository"))
  implementation(project(":ui-base"))
  implementation(project(":ui-backup"))
  implementation(project(":ui-model"))
  implementation(project(":ui-navigation"))
  implementation(project(":ui-discover"))
  implementation(project(":ui-discover-movies"))
  implementation(project(":ui-episodes"))
  implementation(project(":ui-lists"))
  implementation(project(":ui-show"))
  implementation(project(":ui-movie"))
  implementation(project(":ui-gallery"))
  implementation(project(":ui-my-shows"))
  implementation(project(":ui-my-movies"))
  implementation(project(":ui-search"))
  implementation(project(":ui-statistics"))
  implementation(project(":ui-statistics-movies"))
  implementation(project(":ui-settings"))
  implementation(project(":ui-progress"))
  implementation(project(":ui-progress-movies"))
  implementation(project(":ui-widgets"))

  implementation(libs.hilt.android)
  ksp(libs.hilt.compiler)
  // Hilt reads Kotlin metadata through this library and rejects classes newer than the version it ships with, so it is held at the Kotlin version instead.
  ksp(libs.kotlin.metadata)
  implementation(libs.hilt.work)
  ksp(libs.hilt.work.compiler)

  testImplementation(libs.bundles.testing)
  androidTestImplementation(libs.android.test.runner)

  coreLibraryDesugaring(libs.android.desugar)
}
