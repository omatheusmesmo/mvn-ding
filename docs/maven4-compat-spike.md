# Maven 4 compatibility spike

## Objective

Verify whether a Maven 3 core extension compiled against `maven-core:3.10.2` still receives its lifecycle and execution callbacks when the same fixture is run by Maven 3.10.0 and Maven 4 RC.

## Environment

- Extension artifact: `com.github.omatheusmesmo:mvn-ding-spike:0.1.0-SNAPSHOT`, compiled with release 17 against `maven-core:3.10.2` (provided) and `javax.inject:1` (provided).
- Component discovery: `sisu-maven-plugin:1.1.2` generates `META-INF/sisu/javax.inject.Named`. The index contains `SpikeLifecycleParticipant` and `SpikeExecutionListener`.
- Fixture: `fixture/pom.xml` with `fixture/.mvn/extensions.xml` using the core extension descriptor namespace `http://maven.apache.org/EXTENSIONS/1.2.0` (schema 1.2.0).
- Maven 3: `Apache Maven 3.10.0 (c43a36b8d67be7e0805a411bc0898af1a51f5472)`.
- Maven 4: `Apache Maven 4.0.0-rc-7 (6d8f301b38af7399b36b862969d520974944f0b9)`, downloaded from `https://dist.apache.org/repos/dist/release/maven/maven-4/4.0.0-rc-7/binaries/apache-maven-4.0.0-rc-7-bin.tar.gz`. The published SHA512 check matched the downloaded archive: `17b886c0ffb7ec225e514afa8179b3143d855d196cfbb4607ece6272a9b4f51501a389438ab6841b393a4b1391a1b714f07f450daba1951f53f732b400338184`.
- Both Maven launchers reported Java runtime `25.0.5` (Eclipse Adoptium).

## What was executed

The spike code has since been removed from the repository. The last commit that contains it is `5eab09e`, under `spikes/maven4-compat`. The commands below were run from there, followed by `diff /tmp/maven3.txt /tmp/maven4.txt`.

```shell
cd spikes/maven4-compat
mvn -B -ntp install
cd fixture
mvn -B -ntp -Dspike.callbacks.file=/tmp/maven3.txt clean validate
/path/to/apache-maven-4.0.0-rc-7/bin/mvn -B -ntp -Dspike.callbacks.file=/tmp/maven4.txt clean validate
```

All three commands exited with status 0. Both fixture builds reported `BUILD SUCCESS`. The extension was resolved from the local repository through `.mvn/extensions.xml` in both runs.

The extension registers `AbstractMavenLifecycleParticipant` as a Sisu component. In `afterSessionStart` it chains an `AbstractExecutionListener` into the existing listener slot by calling `session.getRequest().setExecutionListener(...)`. It preserves the previous listener so Maven's own logging and event spy chain keep running. A second `AbstractExecutionListener` is also registered as a Sisu component but is deliberately not chained, to probe whether Sisu discovery alone wires execution callbacks.

## Callbacks observed

The callback file from Maven 3.10.0 and the callback file from Maven 4.0.0-rc-7 are byte for byte identical:

```text
participant:afterSessionStart
listener:chained:projectDiscoveryStarted
participant:afterProjectsRead:1
listener:chained:sessionStarted
listener:chained:projectStarted
listener:chained:mojoStarted
listener:chained:mojoSucceeded
listener:chained:projectSucceeded
listener:chained:sessionEnded
participant:afterSessionEnd
```

| Callback | Maven 3.10.0 | Maven 4.0.0-rc-7 |
| --- | --- | --- |
| `afterSessionStart` | fired | fired |
| `afterProjectsRead` (1 project) | fired | fired |
| `projectDiscoveryStarted` | fired | fired |
| `sessionStarted` | fired | fired |
| `projectStarted` | fired | fired |
| `mojoStarted` | fired | fired |
| `mojoSucceeded` | fired | fired |
| `projectSucceeded` | fired | fired |
| `sessionEnded` | fired | fired |
| `afterSessionEnd` | fired | fired |

No `listener:auto:*` callback was recorded under either Maven version. Declaring an `AbstractExecutionListener` as a Sisu component is not sufficient by itself; the listener must be attached to `MavenExecutionRequest` by the lifecycle participant.

## Evidence from official sources

- Maven compatibility plan (`https://maven.apache.org/developers/compatibility-plan.html`) states: "Therefore, Maven 3.x plugins are expected to be compatible with Maven 4.0: no need to create Maven 4 plugins yet and maintain parallel Maven 3 and Maven 4 branches, unless there is a strong reason to benefit from Maven 4 specific features." The same page says the Maven 4 plugin API is only experimental with the release of Maven 4.0 and that the next minor version will be 4.2.
- `impl/maven-core/src/main/java/org/apache/maven/DefaultMaven.java` on `apache/maven` master still calls `AbstractMavenLifecycleParticipant` for `afterSessionStart`, `afterProjectsRead`, and `afterSessionEnd`, via `getExtensionComponents`.
- `impl/maven-core/src/main/java/org/apache/maven/lifecycle/internal/DefaultExecutionEventCatapult.java` dispatches v3 `ExecutionEvent` types to `session.getRequest().getExecutionListener()`.
- `impl/maven-cli/src/main/java/org/apache/maven/cling/invoker/mvn/MavenInvoker.java` creates a single `ExecutionListener` from the event spy chain and sets it on the request, which is why an extension has to chain its own listener.
- Inspection of `maven-core-4.0.0-rc-7.jar` confirmed the presence of `org.apache.maven.AbstractMavenLifecycleParticipant`, `org.apache.maven.execution.AbstractExecutionListener`, `org.apache.maven.execution.ExecutionListener`, `org.apache.maven.internal.impl.DefaultLifecycleRegistry`, and `org.apache.maven.internal.impl.SisuDiBridgeModule`. `javap` showed the v3 abstract classes are empty no-op bases in RC7, so the callbacks come from Maven's own dispatch through the v3 types, not from base-class behavior.
- `apache/maven#13499` tracks v4 API and SPI gaps for build extensions, including the lack of a v4 equivalent of `AbstractMavenLifecycleParticipant`. `apache/maven#13807` tracks adding `ProjectExecutionListener` to the v4 API. Both issues are open and concern the new v4 API surface, not the legacy v3 path exercised here.

## Decision

Direct compatibility works for the tested callbacks on Maven 4.0.0-rc-7. No reflection adapter is required for `AbstractMavenLifecycleParticipant` or `AbstractExecutionListener` when the extension is compiled against `maven-core:3.10.2` and loads through a 1.2.0 core extension descriptor.

Practical implications for the follow-up work:

- Keep the extension on the v3 SPI until there is a concrete need for v4-only features.
- Register the execution listener by chaining it in `afterSessionStart`; do not rely on Sisu component discovery for execution callbacks.
- Re-check behavior at Maven 4 GA and again at 4.2, since the compatibility layer is an RC-stage implementation and the v4 plugin API is still experimental.

## Limitations

- Only Maven 4.0.0-rc-7 was tested, not a GA release and not other RC versions.
- The fixture has one project and runs `clean validate`. Forked lifecycles, failing mojos, skipped projects, multi-module reactors, and parallel builds were not exercised.
- This spike does not evaluate v4-native SPIs such as `ProjectTransformer` or `org.apache.maven.api.spi.Listener` implementations.

## Reproduction

The spike code was removed from the repository after the decision was taken. To reproduce both runs, check out commit `5eab09e`, the last one that contains `spikes/maven4-compat`, in a separate worktree and run the commands from [What was executed](#what-was-executed) there:

```shell
git worktree add ../mvn-ding-spike 5eab09e
cd ../mvn-ding-spike
```
