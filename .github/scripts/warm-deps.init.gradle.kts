// Resolves declared app dependencies once in the shared CI preparation job so
// downstream parallel Admin & Customer APK jobs restore a warm ~/.gradle/caches
// and avoid duplicate simultaneous Maven Central requests (e.g. HTTP 429).
// Intentionally does NOT swallow resolution errors so gradle-retry.py can retry
// transient HTTP 429/502/503/504 or socket timeout failures with backoff.
allprojects {
    tasks.register("warmDependencyCache") {
        group = "help"
        description = "Resolves target compile and runtime dependency classpaths once for caching."
        doLast {
            val targetNames = setOf(
                "devDebugCompileClasspath",
                "devDebugRuntimeClasspath",
                "demoDebugCompileClasspath",
                "demoDebugRuntimeClasspath",
                "devDebugUnitTestCompileClasspath",
                "devDebugUnitTestRuntimeClasspath",
                "demoDebugUnitTestCompileClasspath",
                "demoDebugUnitTestRuntimeClasspath"
            )
            configurations.filter { cfg ->
                cfg.isCanBeResolved && cfg.name in targetNames
            }.sortedBy { it.name }.forEach { cfg ->
                val files = cfg.resolve()
                logger.lifecycle("warmDependencyCache: ${project.path}:${cfg.name} -> ${files.size} artifacts")
            }
        }
    }
}
