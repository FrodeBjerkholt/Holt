<p><a href="../README.md">Holt</a> · <a href="building.md">Build and run</a> · <a href="features.md">Features</a> · <a href="uci.md">UCI</a> · <a href="tools.md">Tools</a> · <a href="development.md">Development</a> · <a href="credits.md">Credits</a></p>

# Building and running

Holt is built with Maven and needs JDK 27, for Maven itself too: `.mvn/jvm.config` gives Maven's JVM an option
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

## Large pages

Large pages are worth asking for. With `-XX:+UseLargePages` the virtual machine keeps the heap, where the network and
the transposition table live, and its compiled code on pages of two megabytes instead of four kilobytes, so far fewer
memory lookups miss the processor's table of pages. Holt then searches about five percent more nodes a second and
visits exactly the same nodes: bench to depth 14 went from 673,523 to 709,447 nodes a second and to depth 16 from
821,552 to 862,710, eight alternating pairs each, in December 2026.

```bash
java -Xmx512m -XX:+UseSerialGC -XX:+UseLargePages --add-modules jdk.incubator.vector -jar target/holt-DEV-SNAPSHOT.jar
```

Give the heap a size with it. On Windows, large pages are taken whole when the virtual machine starts, so without
`-Xmx` it would ask for a quarter of the machine's memory at once; even with `-Xmx512m` the process holds about 800 MB
from the start, as the space for compiled code is taken whole too. With the serial collector, 512 MB holds the network
and a transposition table of up to about 320 MB; for a larger `Hash`, raise `-Xmx` with it.

Several Holts at once, as in a match, may not all get them. The desktop the matches are played on, with 32 GB of
memory, was given about 5 GB in large pages at a time however much was free, and the engines started after that ran on
small pages. Less memory for each makes room for more: `-Xmx160m -Xmn40m -XX:ReservedCodeCacheSize=48m` is enough at a
`Hash` of 64, set before the first `isready` as GUIs do, since the default of 256 is made only where no `Hash` came
first, and `-Xmx300m -XX:ReservedCodeCacheSize=48m` at 128. Of 28 Holts at once, 26 then got large pages, where 8
did with `-Xmx512m` alone.

### Setting it up on Windows

Windows lets a program lock large pages in memory only if the user has the right to, and no one has it unless it is
given. It takes a minute, once:

1. Press Win+R, type `secpol.msc` and press Enter. This opens Local Security Policy, which comes with Windows Pro,
   Enterprise and Education; Windows Home does not have it.
2. Open **Local Policies**, then **User Rights Assignment**.
3. Double-click **Lock pages in memory** (in a Norwegian Windows, **Låse sider i minnet**).
4. Choose **Add User or Group…**, type your user name, press **Check Names** and then **OK** twice.
5. Sign out and in again, or restart. The right comes with the sign-in, so programs started before it do not have it.

To see that it took, run `whoami /priv` in a new terminal: **SeLockMemoryPrivilege** should be in the list. It is
shown as disabled, which is how Windows lists a right a program has yet to switch on; the virtual machine switches it
on itself. Then ask the virtual machine what it got:

```bash
java -Xmx512m -XX:+UseLargePages -Xlog:pagesize -version
```

The line for the heap should say `page_size=2M`. Without the right the virtual machine warns that it cannot use large
pages and goes on with small ones, so a command with the flag always runs, only not faster. Large pages must also be
found free and unbroken in memory: on a machine that has been up a long time the request can fail even with the right,
and `page_size=4K` then usually means that a restart is needed.

Holt says when it went on without large pages, where a GUI shows it. At the first `isready` it sends
`info string large pages were asked for and not given: ...` with the steps above in short when the virtual machine went
on without them, and an engine started on Windows without the flag is told to add it. It knows the right was missing
because the virtual machine then turns the flag off again; pages not found free leave the flag on, and that case is
not seen.

In a GUI, put `-XX:+UseLargePages` beside `-Xmx` in the engine's command, before `-jar`. A release package has no
command of its own: there the line `java-options=-XX:+UseLargePages` goes at the end of `Holt\app\Holt.cfg`, the
launcher's settings file, as the engine says at its first `isready`.

### Linux and macOS

On Linux, `-XX:+UseTransparentHugePages` in place of `-XX:+UseLargePages` asks the kernel for huge pages without any
set-up, as long as `/sys/kernel/mm/transparent_hugepage/enabled` is `madvise` or `always`, which it is on most
distributions. It has not been measured with Holt. On macOS the virtual machine does not support large pages for the
heap; it warns on the error stream that the flag is not supported and goes on. At the first `isready` on Linux where
none are in use, Holt names the transparent huge pages, or the kernel setting where it is `never`; it says nothing
where it is `always`, since the kernel then gives them unasked, and nothing on macOS.

## Releases

A release is made by pushing a tag of numbers and dots after a `v`, such as `v1.0`. The
[release workflow](../.github/workflows/release.yml) builds the jar with `-Drevision=1.0`, so that it is
`holt-1.0.jar` and its manifest carries the version, which the engine names to the GUI as `id name Holt 1.0`; a
build without the switch is a development build and says `Holt DEV-SNAPSHOT`. For Windows and Linux it then packs the
engine with `jpackage` beside a runtime of the modules the jar uses, started with
`--add-modules jdk.incubator.vector -XX:+UseSerialGC -Xmx3g -Xmn128m -XX:+DisplayVMOutputToStderr`, so that a tester
needs no Java and types no flags. Large pages are left out of it, since on Windows they take the whole heap when the
engine starts. The table is one array, which the serial collector has to place whole in the old generation, two thirds
of the heap unless the young one is set; with the young generation held at 128 MB the heap of three gigabytes takes a
`Hash` of up to 2048 MB, the most CCRL's rules give four CPUs on the 40/15 list, set as often as a GUI likes, since
the old table is let go before the new one is made. The young generation of 128 MB was collected six times in a
fifteen-second search on four threads, all in its first two seconds.

Each package plays a UCI session through its launcher before it is kept ([`tools/release/smoke.sh`](../tools/release/smoke.sh)):
it must name the version, take `Hash` at 256, 1024 and twice 2048 MB, answer `isready`, and visit the same nodes in
`bench` as the plain jar on the same machine. The packages, the jar and their SHA-256 sums go into a draft release, with the bench
signature in its notes, to be written and published by hand. Started by hand from the Actions tab with a version, the
workflow builds and checks the packages and only keeps them with the run, to be tried before a tag is pushed: each is
downloaded from the run's page as the zip or tarball itself.
