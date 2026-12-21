plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    // Keep Kotlin 2.4.10 on the built-in Kotlin classpath for EzHookTool 1.3.0.
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.lsparanoid) apply false
}

// Injected code runs in the target process, where Context.packageName is the host.
subprojects {
    if (name in setOf("common", "libhook", "core", "provision")) {
        pluginManager.withPlugin("com.android.library") {
            extensions.configure<com.android.build.api.dsl.LibraryExtension> {
                flavorDimensions += "distribution"
                productFlavors {
                    for ((channel, id) in mapOf(
                        "original" to "com.hypermax",
                        "repository" to providers.gradleProperty("repositoryApplicationId").get()
                    )) {
                        create(channel) {
                            dimension = "distribution"
                            if (project.name != "provision") {
                                buildConfigField("String", "APP_MODULE_ID", "\"$id\"")
                            }
                        }
                    }
                }
            }
        }
    }
}
