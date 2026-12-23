# Core extension loading cost

## Objective

Measure how much wall clock time Maven adds to a build for loading a core extension, independently of what the extension does, and prepare a report for Apache Maven.

## Result

**Declaring any core extension in `extensions.xml` costs extra start-up work on every build, even for an empty jar. The same jar in `lib/ext` shows no cost that could be told apart from noise.**

On this machine, for an empty extension on a trivial build:

| Install | Maven 3.10.0: wall / CPU | Maven 4.0.0-rc-7: wall / CPU |
| --- | --- | --- |
| `.mvn/extensions.xml` | +367 ms / +1.6 s | +268 ms / +1.7 s |
| `~/.m2/extensions.xml` | +263 ms / +1.4 s | +475 ms / +2.0 s |
| `lib/ext` | +52 ms / +0.2 s (noise) | +60 ms / +0.4 s (noise) |

Values are medians of the per-round differences against the same build without extensions, all measured here. The machine was busy, so the wall clock figures carry a wide spread; they are larger than the CI figures (about 130 to 190 ms) and should not replace them.

## Tested versions and conditions

| Component | Value |
| --- | --- |
| Maven | 3.10.0, 4.0.0-rc-7 |
| Java | 21.0.13.1 (Eclipse Adoptium), no JVM options |
| mvn-ding | `0.2.0-SNAPSHOT`, commit `8f6c25c` |
| CPU | AMD Ryzen 5 5600GT, 12 logical processors |
| Memory | 30 GiB, swap full at the start |
| OS | Linux 7.3.10, amd64 |
| Files | project, user home and Maven copies on `tmpfs` |
| Load | 1 minute load average per round: median 13.7, min 9.1, max 22.6. Other work was running |

## Method

The build is `mvn -B -ntp validate` on a single `pom` packaging project with no modules and no plugins bound to `validate`.

Seven variants, each with its own project directory and its own `user.home`:

| Variant | Extension | Where |
| --- | --- | --- |
| `none` | none | |
| `empty-project` | a jar holding only a manifest | `.mvn/extensions.xml` |
| `empty-user` | the same jar | `~/.m2/extensions.xml` (isolated `user.home`) |
| `empty-libext` | the same jar | `lib/ext` of a copy of the Maven distribution |
| `noop-project` | one `AbstractMavenLifecycleParticipant` that overrides nothing, with its Sisu index | `.mvn/extensions.xml` |
| `ding-project` | mvn-ding | `.mvn/extensions.xml` |
| `ding-libext` | mvn-ding | `lib/ext` |

Every process ran with a cleared environment and fake notification and sound tools on `PATH`. The artifacts were installed in a scratch local repository with the machine's repository as `maven.repo.local.tail`, so nothing was downloaded during the measured runs and no real user settings applied. `-X` output was checked beforehand to confirm that each `extensions.xml` variant created a `coreExtension>` class realm.

Each round ran all 14 builds (7 variants on 2 Maven versions) once, in a new random order. 3 rounds were discarded as warm-up and 30 were measured. Wall time is measured around the `mvn` process; CPU time is the user and system time of the process tree. Differences are taken inside a round, which removes most of the drift of a busy machine.

This differs from `OverheadIT`, which uses a five module reactor with several goals per module, rotates four variants and runs 21 rounds. `OverheadIT` does not cover `~/.m2/extensions.xml`, Maven 4 in the same run, or CPU time.

## Numbers (measured)

All in milliseconds. "Diff" is the per-round difference against `none` on the same Maven version. "Slower" counts the rounds in which the variant took more than `none`.

### Maven 3.10.0, wall

| Variant | Median | p25 | p75 | Min | Max | Diff median | Diff p25 | Diff p75 | Slower |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| `none` | 1772 | 1319 | 2416 | 1015 | 5830 | | | | |
| `empty-project` | 1966 | 1672 | 3035 | 1222 | 5208 | 367 | 59 | 909 | 23/30 |
| `empty-user` | 1934 | 1549 | 2471 | 1322 | 6302 | 263 | 50 | 485 | 24/30 |
| `empty-libext` | 2002 | 1464 | 2666 | 1022 | 5494 | 52 | -304 | 443 | 16/30 |
| `noop-project` | 2231 | 1850 | 3956 | 1271 | 5859 | 589 | 165 | 996 | 26/30 |
| `ding-project` | 2359 | 1661 | 2924 | 1377 | 6502 | 395 | 187 | 856 | 25/30 |
| `ding-libext` | 1767 | 1298 | 2842 | 1047 | 4533 | 93 | -175 | 492 | 20/30 |

### Maven 4.0.0-rc-7, wall

| Variant | Median | p25 | p75 | Min | Max | Diff median | Diff p25 | Diff p75 | Slower |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| `none` | 2849 | 2148 | 4249 | 1543 | 7580 | | | | |
| `empty-project` | 3076 | 2425 | 4433 | 2085 | 9033 | 268 | -289 | 896 | 18/30 |
| `empty-user` | 3594 | 2514 | 5507 | 1866 | 11548 | 475 | 133 | 1321 | 25/30 |
| `empty-libext` | 3072 | 2096 | 4635 | 1624 | 10325 | 60 | -636 | 1034 | 16/30 |
| `noop-project` | 3087 | 2457 | 4184 | 2108 | 7564 | 446 | -325 | 780 | 19/30 |
| `ding-project` | 3163 | 2603 | 4579 | 1905 | 7844 | 467 | -172 | 938 | 22/30 |
| `ding-libext` | 3452 | 2191 | 4651 | 1935 | 6210 | 235 | -251 | 1174 | 19/30 |

### CPU time, both versions

| Variant | 3.10.0 median | Diff median (p25 to p75) | Slower | 4.0.0-rc-7 median | Diff median (p25 to p75) | Slower |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| `none` | 3940 | | | 6934 | | |
| `empty-project` | 5624 | 1616 (1035 to 2259) | 29/30 | 8880 | 1681 (606 to 2593) | 26/30 |
| `empty-user` | 5209 | 1416 (902 to 1780) | 29/30 | 9738 | 2046 (1251 to 3486) | 28/30 |
| `empty-libext` | 4217 | 159 (-411 to 624) | 17/30 | 7604 | 354 (-881 to 1789) | 18/30 |
| `noop-project` | 5864 | 1961 (1228 to 2620) | 30/30 | 8392 | 1982 (172 to 2780) | 24/30 |
| `ding-project` | 6227 | 1801 (1435 to 2782) | 29/30 | 8843 | 2010 (1006 to 3018) | 26/30 |
| `ding-libext` | 4193 | 315 (-274 to 669) | 20/30 | 7849 | 562 (-118 to 1849) | 22/30 |

### Classes loaded

One run each with `-Xlog:class+load`. Unlike the timings, these barely depend on load.

| Variant | 3.10.0 | 4.0.0-rc-7 |
| --- | ---: | ---: |
| `none` | 4269 | 6339 |
| `empty-project` | 4481 | 6586 |
| `empty-user` | 4481 | 6585 |
| `empty-libext` | 4269 | 6340 |

## Analysis

- **The cost belongs to the mechanism, not to the extension.** An empty jar pays it. mvn-ding in `.mvn/extensions.xml` is within the noise of the empty jar.
- **It is mostly extra CPU.** CPU time grows by several times as much as wall time, which suggests that JIT and other JVM threads absorb part of it on a machine with free cores. On a single core CI container the wall clock cost may be closer to the CPU figure. That was not measured.
- **Few extra classes are involved** (about 200 to 250), so class loading alone is unlikely to explain it.
- **What the code does (read, not profiled).** In 3.10.0, `MavenCli.loadCoreExtensions` returns early when no `extensions.xml` declares anything. Otherwise it creates a first `DefaultPlexusContainer` with classpath index scanning, configures and populates an execution request, looks up `BootstrapCoreExtensionManager` to resolve the artifacts, and disposes the container. `MavenCli.container` then builds the real one. In 4.0.0-rc-7, `PlexusContainerCapsuleFactory.loadCoreExtensions` does the same and also builds the settings first. `lib/ext` is part of the classpath from the start and takes none of this path, which matches the measurements.
- **Not established:** how the cost splits between the throwaway container, settings handling, resolver session set-up and resolution.

## Existing upstream reports

Searched `apache/maven` issues and pull requests on GitHub (which include the migrated Jira `MNG` issues) with the GitHub search API, with terms such as `extensions.xml`, `core extension slow`, `core extension performance`, `core extensions startup overhead`, `BootstrapCoreExtensionManager` and `lib/ext faster`, plus one web search. **No report about the cost of loading core extensions was found.** The search was by keyword, so an equivalent report under other words cannot be ruled out. Nothing was filed or commented.

Related, but about other things:

- [apache/maven#8493](https://github.com/apache/maven/issues/8493) (MNG-6773): slow extension key creation under a lock, for project extensions during the build.
- [apache/maven#13056](https://github.com/apache/maven/issues/13056): `mvn --version` should not boot the whole runtime.
- [apache/maven#13223](https://github.com/apache/maven/issues/13223): classloader plans for Maven 4.1, a possible place to mention this.

## Draft upstream report

This is a draft for the maintainer to review. **It has not been filed.** Before filing, rerun on an idle machine and on the latest 3.10 patch release (3.10.3 at the time of writing).

---

**Title:** Declaring any core extension adds noticeable start-up cost to every build, even for an empty jar

**Affected:** 3.10.0 and 4.0.0-rc-7 (measured). Linux, Java 21.

**Summary**

A core extension declared in `.mvn/extensions.xml` or `~/.m2/extensions.xml` makes every build start more slowly, even when the jar contains nothing and is already in the local repository. The same jar in `lib/ext` has no measurable cost. Tools that run many short builds, such as coding agents, IDE integrations and scripts, pay this on each one.

**Reproduction**

```sh
mkdir empty-ext project project/.mvn && cd empty-ext
printf 'Manifest-Version: 1.0\n' > manifest.txt
jar --create --file empty-1.jar --manifest manifest.txt
mvn -q install:install-file -Dfile=empty-1.jar -DgroupId=repro -DartifactId=empty -Dversion=1 -Dpackaging=jar
cd ../project
cat > pom.xml <<'XML'
<project xmlns="http://maven.apache.org/POM/4.0.0">
  <modelVersion>4.0.0</modelVersion>
  <groupId>repro</groupId>
  <artifactId>trivial</artifactId>
  <version>1</version>
  <packaging>pom</packaging>
</project>
XML
for i in $(seq 20); do bash -c 'TIMEFORMAT="without %R %U %S"; time mvn -q validate'; done
cat > .mvn/extensions.xml <<'XML'
<extensions>
  <extension>
    <groupId>repro</groupId>
    <artifactId>empty</artifactId>
    <version>1</version>
  </extension>
</extensions>
XML
for i in $(seq 20); do bash -c 'TIMEFORMAT="with    %R %U %S"; time mvn -q validate'; done
```

**Measurements**

30 measured rounds after 3 warm-ups, all variants in random order inside each round, medians of the differences inside a round against the build without extensions. AMD Ryzen 5 5600GT (12 logical processors), Java 21.0.13.1, loaded machine (load average 9 to 23), so wall clock spread is wide.

| Install of the empty jar | 3.10.0 wall / CPU | 4.0.0-rc-7 wall / CPU |
| --- | --- | --- |
| `.mvn/extensions.xml` | +367 ms / +1.6 s | +268 ms / +1.7 s |
| `~/.m2/extensions.xml` | +263 ms / +1.4 s | +475 ms / +2.0 s |
| `lib/ext` | +52 ms / +0.2 s | +60 ms / +0.4 s |

The `lib/ext` differences are within the noise. A separate CI benchmark on Maven 3.10 on shared runners measured about 130 to 190 ms median for `.mvn/extensions.xml` and about 12 ms for `lib/ext`, for a small real extension.

**Where it seems to come from (from reading the sources, not from profiling)**

When an `extensions.xml` declares something, `MavenCli.loadCoreExtensions` (3.10) and `PlexusContainerCapsuleFactory.loadCoreExtensions` (4.0) create a temporary Plexus container, populate an execution request, resolve the extensions with `BootstrapCoreExtensionManager` and dispose the container. The real container is created afterwards.

**Possible directions**

- Reuse the work between the two containers, or resolve core extensions without a full container.
- Cache the resolved classpath of core extensions for releases, keyed on the `extensions.xml` files and the relevant settings, and skip the temporary container when the cache is valid.

We are glad to run further measurements or try a patch.

---

## Limitations

- The machine was loaded and short on memory. Wall clock differences have a wide spread, and some 25th percentiles are negative.
- Linux only, one JDK, warm local repository and file system cache.
- The global `conf/extensions.xml` was not measured.
- The reproduction commands were run with 5 iterations per case as a check of the script itself, not as a measurement.
- No profiler was used to attribute the time.
- The README overhead numbers were left as they are: the CI figures come from a steadier setup than this run.
