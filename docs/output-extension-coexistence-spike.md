# Coexistence with extensions that rewrite Maven output

## Objective

Decide how mvn-ding should behave when another core extension reshapes Maven's console output for agents: Maveniverse Muninn or Maven Silent Extension (MSE).

## Decision

**Do nothing in code. Do not detect these extensions. Document the combination in the README.**

- Nothing broke. Both kept receiving events, so did mvn-ding, in either declaration order, with the same exit codes.
- With MSE the mvn-ding line stays on the console.
- With Muninn on Maven 3 the line is not on the console: it goes to `target/muninn-output/build.log`. This is acceptable, because the agent already gets the failure from the JSON report, and printing around the capture would break Muninn's "one JSON object on stdout" output.
- Desktop notifications are unaffected, so mvn-ding keeps its job of reaching the person.

The one visible side effect: under Muninn, the mvn-ding line raises `log.warningsLogged` in the report by one.

## Tested versions

| Component | Version |
| --- | --- |
| mvn-ding | `0.1.0-SNAPSHOT`, commit `5eab09e` |
| Muninn | `eu.maveniverse.maven.muninn:extension3:0.2.0` (latest on Maven Central) |
| MSE | `info.jerrinot:maven-silent-extension:0.5.0` (latest on Maven Central) |
| Maven | 3.9.16, 3.10.0, 4.0.0-rc-7 |
| Java | 21.0.13.1 (Eclipse Adoptium) |
| OS | Linux 7.3.10, amd64 |

## What their documentation says

Read in documentation, not verified beyond the observations below.

Muninn (https://github.com/maveniverse/muninn):

- Supports Maven 3.9 and 3.10. "Maven 4 is not supported."
- Inactive unless `-Dmuninn.output=json|ndjson` or `MUNINN_OUTPUT` is set, or an agent is detected (`CLAUDECODE=1`, `GEMINI_CLI=1`, or `AGENT` set).
- Prints one JSON object on stdout and writes `muninn-output/build.log` and `report.json` under the build directory.

MSE (https://mse.jerrinot.info/ and https://github.com/jerrinot/mse):

- Supports Maven 3.6.x to 3.9.x; Maven 4 is untested.
- Inactive unless `-Dmse` or `MSE_ACTIVE` is set (`strict` or `relaxed`). No agent detection is mentioned.
- Prints lines prefixed with `MSE:`.
- The README snippet shows version 0.1.0, older than the 0.5.0 on Maven Central.

mvn-ding requires Maven 3.10 or later, so by the documented ranges it shares no supported version with MSE, and only 3.10 with Muninn. The 3.9.16 runs below are outside what mvn-ding claims to support.

## Method

Scratch fixtures outside the repository, one per combination, differing only in `.mvn/extensions.xml`:

- `broken`: a parent with a healthy `core` module and a `bad` module that does not compile.
- `alpha`: one module that compiles, used with `-Dding.slow-build-threshold=PT0.001S` for the slow build line.

Every build used a cleared environment (`env -i`), an isolated `user.home` and local repository, and fake `notify-send`, `gdbus` and sound players ahead on `PATH`, so no real popup was produced.

```shell
env -i HOME=$SCRATCH/home PATH=$SCRATCH/fakebin:/usr/bin:/bin JAVA_HOME=$JDK21 \
  MAVEN_OPTS=-Duser.home=$SCRATCH/home <variables> \
  $MAVEN_HOME/bin/mvn -B -ntp -Dmaven.repo.local=$SCRATCH/repo compile <arguments>
```

"Agent" below means `CLAUDECODE=1`; "human" means no agent marker.

## Muninn with mvn-ding (observed)

Failing build, agent, Maven 3.10.0: stdout held a resolver message and the JSON report, stderr was empty. In `target/muninn-output/build.log`:

```text
54:[ERROR] BUILD FAILURE
59:[WARNING] [mvn-ding] broken: build failed after 8.3s: bad (compiler:compile)
```

| Run | Line on stdout | Line in `build.log` | Line in `report.json` |
| --- | --- | --- | --- |
| 3.9.16, failure, agent, both orders | no | yes | no |
| 3.10.0, failure, agent, both orders | no | yes | no |
| 3.10.0, slow success, agent | no | yes | no |
| 3.10.0, failure, human, `-Dmuninn.output=json`, both orders | no | yes | not checked |
| 4.0.0-rc-7, failure, agent, both orders | yes | no (the file is empty) | no |

Report compared with and without mvn-ding (3.10.0, `time_s` and fixture paths normalised), for both declaration orders. The only difference:

```text
< "warningsLogged":0
---
> "warningsLogged":1
```

Desktop, human, `-Dmuninn.output=json`, both orders on 3.10.0: the fake `notify-send` received the same notification as without Muninn.

```text
❌ broken · Build failed bad: compilation failed (compiler:compile)
after 7.0s · 3 modules
```

Desktop, agent, with `ding.agents.claude-code=on` in `.mvn/ding.properties` (3.10.0): the same notification was sent while Muninn captured the console. With the default policy (`desktop-off`) an agent build under Muninn sends no popup and shows no mvn-ding line on the console.

On Maven 4.0.0-rc-7 Muninn does not capture: the whole log stays on the console, the report arrives as `[INFO] [stdout] {"schema":1,...` and carries `"captured":false` and `"warningsLogged":0`. `build.log` is left empty. This matches its documented lack of Maven 4 support. mvn-ding behaves as it does without Muninn.

## MSE with mvn-ding (observed)

Failing build, `MSE_ACTIVE=strict`, agent, Maven 3.9.16, both orders:

```text
MSE:SESSION_START modules=3 goals=compile
MSE:FAIL maven-compiler-plugin:compile @ bad
MSE:ERR $SCRATCH/fx/c-de/bad/src/main/java/Bad.java:1:21 cannot find symbol
MSE:BUILD_FAILED failed=1 modules=3 passed=0 failed=0 errors=0 skipped=0 compiler_errors=1 time=3s
[WARNING] [mvn-ding] broken: build failed after 3.3s: bad (compiler:compile)
```

The `MSE:` lines were identical with and without mvn-ding (times and fixture paths normalised).

| Run | MSE silences Maven output | mvn-ding line on console |
| --- | --- | --- |
| 3.9.16, strict, failure, both orders | yes | yes |
| 3.9.16, relaxed, failure | partly (23 lines) | yes |
| 3.9.16, strict, slow success | yes | yes |
| 3.10.0, strict, failure, both orders | no | yes |
| 3.10.0, strict, slow success | no | yes |
| 4.0.0-rc-7, strict, failure, both orders | no (`MSE:` lines arrive as `[INFO] [stdout]`) | yes |

MSE not silencing Maven 3.10 and 4 also happens without mvn-ding (the 3.10.0 run with only MSE produced the full log too), and both are outside MSE's documented range.

Desktop, human, `-Dmse`: the fake `notify-send` received the failure notification in both orders on 3.10.0 and with mvn-ding first on 3.9.16.

## How the events are shared (observed)

`javap -p -c` over the classes of `extension3-0.2.0.jar`, `maven-silent-extension-0.5.0.jar` and `eu.maveniverse.maven.shared:extension:0.2.7` found no call to `setExecutionListener` or `getExecutionListener`. Their Sisu indexes declare `AgentOutputSpy` and `SilentEventSpy`, both event spies, and a `RuntimeRequirementEnforcerLifecycleParticipant` in the shared jar. So neither replaces Maven's execution listener, and mvn-ding's chained listener has nothing to collide with.

That both receive events is visible in the output: the MSE lines and the Muninn report name the failed module and goal, and the mvn-ding notification from the same build names them too. Swapping the order in `extensions.xml` changed nothing.

## Upstream proposal (read in documentation)

https://github.com/apache/maven/issues/12571 (open, targets Maven 4) proposes a structured `target/build-report.json`, console modes (`--console=auto|rich|plain|verbose|machine`) and a diagnostics collector. For mvn-ding, if it lands:

- `machine` mode puts typed JSON lines on stdout. How a raw SLF4J warning from a core extension appears there is not defined in the text read; it must be tested, because the terminal line could be wrapped, hidden or could corrupt the stream.
- The build report could one day provide what `EventAggregator` collects today. It is written for consumption after the build, and nothing forces a change while execution listeners keep working.
- Nothing to do now. Test again once the console modes are in a release candidate.

## Recommended setup for the README

- MSE or Muninn can be declared next to mvn-ding in `extensions.xml`, in any order.
- Under Muninn on Maven 3, the mvn-ding terminal line is in `muninn-output/build.log`; read the JSON report for the failure.
- A person who wants popups for agent builds sets `ding.agents.<name>=on`, with or without these extensions.
- Note that the two tools detect agents differently: with `AGENT` set to an unrecognised value Muninn activates, while mvn-ding's policy depends on its own marker list (read in both documentations).

## Limitations

- Only a compile failure and a successful compile were exercised: no test failures, parallel builds or `-l`.
- Muninn `ndjson` mode was not tested.
- Real popup delivery, macOS and Windows were not tested.
- The human popup check with Muninn on Maven 4 ran with Muninn inactive.
