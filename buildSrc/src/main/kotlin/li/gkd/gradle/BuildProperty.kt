package li.gkd.gradle

import org.gradle.api.Project
import org.gradle.api.provider.Provider

fun Project.buildProperty(name: String): Provider<String> {
    val signingPropertiesFile = rootProject.file("signing.local.properties")
    val localSigningValue = if (signingPropertiesFile.isFile) {
        java.util.Properties().also { properties ->
            signingPropertiesFile.inputStream().use(properties::load)
        }.getProperty(name)?.takeIf { it.isNotBlank() }
    } else {
        null
    }
    val environmentValue = providers.environmentVariable(name).filter { it.isNotBlank() }
    val gradleValue = providers.gradleProperty(name).filter { it.isNotBlank() }
    return if (localSigningValue == null) environmentValue.orElse(gradleValue)
    else environmentValue.orElse(gradleValue).orElse(localSigningValue)
}
