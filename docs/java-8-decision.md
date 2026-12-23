# Java 8 support

## Question

The baseline is Java 17. Maven 3.10 still runs on Java 8, and on a runtime older than the baseline Maven builds without the extension and says nothing. Is supporting Java 8 worth it?

## Decision

**No. Keep Java 17 as the baseline.** State the baseline and the silent failure in the README, and consider a small follow-up that makes the unsupported case visible.

- Maven 4 itself requires Java 17, so Java 8 support would only ever apply to Maven 3.10.
- It would mean rewriting a large part of the main code to an older language and API level and keeping it there.
- The real problem is the silence, and that can be fixed with one class compiled for Java 8.

## What Maven requires

The extension runs inside Maven's JVM, so Maven's own minimum is the floor. The JDK a project compiles for does not matter: toolchains and `--release` are independent of it.

| Maven | Java needed to run it | Source |
| --- | --- | --- |
| 3.10 | 8 | [Download page](https://maven.apache.org/download.cgi), [3.10.0 release notes](https://maven.apache.org/docs/3.10.0/release-notes.html) |
| 4.0.0-rc-7 | 17 | [Download page](https://maven.apache.org/download.cgi), [What's new in Maven 4](https://maven.apache.org/whatsnewinmaven4.html) |

## How many users this affects

There is no figure for the Java version that runs Maven. The closest public data counts applications or services in production, which is a different thing: an application can run on Java 8 while its build runs on a newer JDK, and the other way round. The figures also come from the customers of monitoring vendors.

| Source | Java 8 share | What is counted |
| --- | --- | --- |
| [New Relic 2023](https://newrelic.com/resources/report/2023-state-of-the-java-ecosystem) | nearly 33% (46% in 2022) | applications reporting in January 2023 |
| Datadog State of Java 2026, as [summarized on DEV](https://dev.to/axelix-labs/datadog-state-of-java-2026-the-most-important-takeaways-38fn) (secondary source) | 7% (Java 11: 9%) | services, snapshot of June 2026 |

The two samples are not comparable, so they do not form a trend. Together they only say that Java 8 has not disappeared. **The share of Maven 3.10 users who run the build on Java 8 to 16 is unknown.**

## What happens today (observed)

mvn-ding built from commit `004b9eb`, Java 8 (Temurin 1.8.0_514), Maven 3.10.0, on a one-module `pom` project:

| Install | Result on Java 8 |
| --- | --- |
| `.mvn/extensions.xml` | `BUILD SUCCESS`, no mvn-ding line, no warning |
| `~/.m2/extensions.xml` | the same |
| `-Dmaven.ext.class.path` | the same |
| `lib/ext` | the same |

With `-X`, the log of the `.mvn/extensions.xml` build shows the class realm of the extension being populated and then nothing: no `UnsupportedClassVersionError` and no mention of the classes that were skipped. The same build on Java 21 prints the expected slow build line.

Maven 4.0.0-rc-7 on Java 8 does not start at all: `Error: Apache Maven 4.x requires Java 17 or newer to run.`

Java 9 to 16 were not tested.

## Cost of supporting Java 8

### Java 9+ constructs in use

Counted with `grep` at commit `004b9eb`, over 41 main files (3036 lines) and 23 test files (4091 lines). The numbers are matches, found by pattern, so treat them as close estimates.

| Construct | Introduced in | Main | Test |
| --- | --- | --- | --- |
| `record` declarations | 16 | 18 | 1 |
| `case ... ->` and `default ->` | 14 | 44 | 8 |
| Text blocks | 15 | 2 | 14 |
| `instanceof` patterns | 16 | 2 | 0 |
| `List`, `Set`, `Map` factories and `copyOf` | 9 and 10 | 58 | 321 |
| `Stream.toList()` | 16 | 10 | 14 |
| `String.isBlank`, `strip`, `repeat`, `lines` | 11 | 16 | 21 |
| `Optional.or`, `ifPresentOrElse`, `Optional::stream` and similar | 9 to 11 | 13 | 0 |
| `Path.of` | 11 | 3 | 6 |
| `Files.readString`, `writeString` | 11 | 1 | 19 |
| `transferTo`, `readAllBytes`, null streams | 9 to 11 | 4 | 1 |
| `ProcessBuilder.Redirect.DISCARD` and process APIs | 9 | 2 | 0 |
| `requireNonNullElse*` | 9 | 1 | 0 |

`ProcessHandle` is not used.

### Compiling the main code for Java 8

`javac --release 8` on the main sources (JDK 21) stops with 88 errors in 23 files. They are language level errors (records, switch expressions and rules, patterns, text blocks, and the parse errors that follow from them). Missing APIs are reported only after the syntax parses, so the real list is longer.

### Options

| Option | What it takes | Drawback |
| --- | --- | --- |
| Compile main code with release 8 | Replace records with classes, `switch` expressions with statements, and the APIs above. Tests can stay on 17. Add a CI job that runs Maven on Java 8 and asserts that the extension did something | Larger, more verbose code from then on, for a runtime only Maven 3.10 can use |
| Multi-release jar | Java 8 ignores `META-INF/versions`, so the base classes must still be complete Java 8 code | Everything above, plus a second source tree |
| Downgrade the bytecode in the build | A tool that rewrites class files and stubs missing APIs (not evaluated) | A new build step and probably code added to a jar that today has no runtime dependencies; what is tested is not what ships |

## The cheaper alternative (prototyped)

Is there a hook early enough to print a hint? Yes. A lifecycle participant compiled with `--release 8` and listed in the same Sisu index loads on Java 8, while the Java 17 classes next to it are skipped. It was added to a copy of the built jar in a scratch directory:

```java
@Named
@Singleton
public class RuntimeHint extends AbstractMavenLifecycleParticipant {
    @Override
    public void afterSessionStart(MavenSession session) {
        String version = System.getProperty("java.specification.version");
        if (version.startsWith("1.") || Integer.parseInt(version) < 17) {
            LoggerFactory.getLogger(RuntimeHint.class)
                    .warn("[mvn-ding] not loaded: Maven runs on Java {}, mvn-ding needs Java 17", version);
        }
    }
}
```

Observed with Maven 3.10.0 through `.mvn/extensions.xml`:

- Java 8: `[WARNING] [mvn-ding] not loaded: Maven runs on Java 1.8, mvn-ding needs Java 17`, and the build succeeds.
- Java 17: no hint, and the rest of the extension works as before (the slow build line was printed).

One rule needs a decision first: a successful build prints nothing from this extension. The hint would print on successful builds, although only on a runtime where the extension cannot work at all.

## Follow-up issue (draft, not filed)

> **Title:** Say that mvn-ding did not load when Maven runs on an unsupported Java
>
> **Acceptance criteria.**
> - On Java 8 to 16 with Maven 3.10, one `[WARNING]` line names the running and the required Java version.
> - On Java 17 or later nothing is added to the output.
> - Only the class that prints the hint is compiled for Java 8. The rest of the code keeps release 17.
> - A CI job runs Maven on Java 8 and asserts on the line.
> - The maintainer accepts the exception to "a successful build prints nothing", and `ding.mode=off` is considered for silencing it.

## Limitations

- Java 9 to 16, macOS and Windows were not tested.
- The constructs were counted by pattern, not by a compiler or a signature checker.
- Bytecode downgrade tools were not tried.
