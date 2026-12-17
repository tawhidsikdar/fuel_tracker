package app.fueltracker

import java.io.File

/**
 * Finds a Fuelio fixture in `:core`'s test resources. The app tests do not have those on their classpath, and the
 * working directory differs between Gradle and an IDE, so this walks up from the working directory.
 */
object FuelioFixtures {
    fun file(name: String): File? {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val f = File(dir, "core/src/test/resources/fuelio/$name")
            if (f.isFile) return f
            dir = dir.parentFile
        }
        return null
    }

    fun text(name: String): String = requireNotNull(file(name)) { "Fixture $name not found" }.readText()
}
