<p><a href="../README.md">Holt</a> · <a href="building.md">Build and run</a> · <a href="features.md">Features</a> · <a href="uci.md">UCI</a> · <a href="tools.md">Tools</a> · <a href="development.md">Development</a> · <a href="credits.md">Credits</a></p>

# Building and running

Holt is built with Maven and needs JDK 26, for Maven itself too: `.mvn/jvm.config` gives Maven's JVM an option
(`--sun-misc-unsafe-memory-access=allow`) that older JDKs do not know, so that the Kotlin compiler can use
`sun.misc.Unsafe` without a warning on every build.

```bash
mvn package
```

This builds a shaded jar under `target/` holding the engine, the Kotlin runtime and the network it plays with:

```bash
java --add-modules jdk.incubator.vector -jar target/holt-DEV-SNAPSHOT.jar
```

**`--add-modules jdk.incubator.vector` is required.** The network is computed with the
[Vector API](https://openjdk.org/jeps/529), which is still an incubator module, and a jar cannot ask for one on its
own behalf. The flag belongs on every command that runs Holt, including the engine entry in a GUI and the [tools](tools.md)
below. Started without it, Holt says so and stops rather than failing later with the clock running.
