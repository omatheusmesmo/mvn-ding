# mvnd compatibility spike

## Objective

Verify whether mvn-ding works under mvnd, where core extensions live in a long-lived daemon: whether it loads, whether per-build state leaks between builds, which environment it sees, whether the terminal line reaches the client and what it costs.

## Decision

**Supported with caveats** for mvnd 1.0.3 on Linux, with the extension declared in the project's `.mvn/extensions.xml`. No state leaked between builds and every build saw the environment of the client that requested it. No code change is required.

Caveats:

- mvnd 1.0.3 embeds Maven 3.9.11, below the Maven 3.10 minimum stated in the README.
- `~/.m2/extensions.xml`, the install the README recommends, is not read under mvnd 1.0.3. The extension is silently absent.
- Whether the popup text uses symbols is decided by the locale the daemon was started with, not by the client's locale.

## Tested versions

| Component | Version |
| --- | --- |
| mvn-ding | `0.1.0-SNAPSHOT`, commit `5eab09e` |
| mvnd | 1.0.3 linux-amd64 native client (`824a1fd42088e27dec6cc7cc392b9122379e7bf0`) |
| Maven embedded in mvnd | 3.9.11 (`3e54c93a704957b63ee3494413a2b544fd3d825b`) |
| Maven used for comparison | 3.10.0 |
| Java | 21.0.13.1 (Eclipse Adoptium) |
| OS | Linux 7.3.10, amd64, 12 processors |

`origin/main` was three commits ahead of the tested commit when this was written. Those commits change the detection of the generic `AI_AGENT` and `AGENT` markers, the README and the release setup. The runs below use `CLAUDECODE` and `CODEX_CI`, so the changes are not expected to alter them, but they were not rerun.

## Method

All observations come from scratch fixtures outside the repository:

- `alpha`, `beta`: single module projects that compile.
- `broken`: a parent with a healthy `core` module and a `bad` module that does not compile.
- `unreadable`: a `pom.xml` containing only `<project>`.

Each fixture declares `dev.omatheusmesmo:mvn-ding:0.1.0-SNAPSHOT` in `.mvn/extensions.xml`. Every build used a cleared environment (`env -i`), a separate daemon registry and local repository, and fake `notify-send`, `gdbus` and sound players ahead on `PATH`. The fakes log their arguments, so no real popup or sound was produced and real desktop delivery was not exercised.

```shell
env -i HOME=$SCRATCH/home PATH=$SCRATCH/fakebin:/usr/bin:/bin JAVA_HOME=$JDK21 <variables> \
  mvnd -Dmvnd.daemonStorage=$SCRATCH/daemons -Dmvnd.registry=$SCRATCH/daemons/registry.bin \
  -Dmvnd.jvmArgs=-Duser.home=$SCRATCH/home -Dmaven.repo.local=$SCRATCH/repo <arguments>
```

## Loading (observed)

`mvnd -B -ntp -X compile` on `broken`, with `CLAUDECODE=1`:

```text
Apache Maven 3.9.11 (3e54c93a704957b63ee3494413a2b544fd3d825b)
[DEBUG] Populating class realm coreExtension>dev.omatheusmesmo:mvn-ding:0.1.0-SNAPSHOT
[DEBUG] mvn-ding: agent claude-code, DeliveryPlan[desktop=false, terminal=true, sound=false]
[DEBUG] mvn-ding ready in 182613 microseconds
```

## Per-build state (observed)

Prediction from the code: `DingLifecycleParticipant.afterSessionStart` sets `listener` to `null` and creates a new `EventAggregator` and `BuildEventListener` for each session. The once-only guard is a field of the listener. A second build should therefore be clean even if the daemon reused the participant.

Eight builds ran in sequence on one daemon (the same daemon ID in `mvnd --status` before and after), with `-Dding.slow-build-threshold=PT0.001S` so that successful builds also print a line:

```text
alpha       [WARNING] [mvn-ding] alpha: build succeeded but was slow after 1.2s (limit 0.0s)
alpha       [WARNING] [mvn-ding] alpha: build succeeded but was slow after 0.1s (limit 0.0s)
broken      [WARNING] [mvn-ding] broken: build failed after 0.3s: bad (compiler:compile)
beta        [WARNING] [mvn-ding] beta: build succeeded but was slow after 1.8s (limit 0.0s)
broken      [WARNING] [mvn-ding] broken: build failed after 0.4s: bad (compiler:compile)
alpha       [WARNING] [mvn-ding] alpha: build succeeded but was slow after 0.4s (limit 0.0s)
unreadable  [WARNING] [mvn-ding] unreadable: build failed after 0.0s
alpha       [WARNING] [mvn-ding] alpha: build succeeded but was slow after 0.1s (limit 0.0s)
```

Each build printed exactly one line with its own project name and result. No failure carried into a later success, and no build was silenced by the guard. The `unreadable` line shows that the `DingEventSpy` path for unreadable project graphs also works.

A class histogram of the daemon after these builds (`jcmd <pid> GC.class_histogram`) showed one `DingLifecycleParticipant`, one `DingEventSpy` and no `BuildEventListener` or `EventAggregator` instances, so finished builds are not retained.

## Environment (observed)

mvnd passes the client's environment to each build. One daemon, first started by a build with `CLAUDECODE=1`, then:

| Client environment | `mvn-ding:` debug line |
| --- | --- |
| no marker | `agent none, DeliveryPlan[desktop=true, terminal=true, sound=true]` |
| `CODEX_CI=1` | `agent codex, DeliveryPlan[desktop=false, terminal=true, sound=false]` |
| `MVN_DING_MODE=off` | `agent none, DeliveryPlan[desktop=false, terminal=false, sound=false]` |
| no marker | `agent none, DeliveryPlan[desktop=true, terminal=true, sound=true]` |

A second daemon started without any marker gave the matching result in the other direction: a `CLAUDECODE=1` client got `agent claude-code`, adding `MVN_DING_MODE=on` turned the desktop back on, and the next client without markers got `agent none`. The daemon ID did not change within either sequence.

The notifier processes also received the client's environment. The fake `notify-send` logged a variable that was set differently for each build (`marker=D`, `marker=env-on`, `marker=after`).

## Locale (observed)

`MessageFormatter.forSystem` reads the `sun.jnu.encoding` system property, which is fixed when the JVM starts. The daemon was reused when only the client's `LANG` changed:

| Daemon started with | Client `LANG` | Popup title and body passed to `notify-send` |
| --- | --- | --- |
| `LANG=C` | `C` | `alpha - Slow build` |
| `LANG=C` | `en_US.UTF-8` | `alpha - Slow build` (no symbols) |
| `LANG=en_US.UTF-8` | `en_US.UTF-8` | `🐢 alpha · Slow build` |
| `LANG=en_US.UTF-8` | `C` | `🐢 alpha · Slow build` |

The terminal line has no symbols of its own and is not affected.

## Terminal line on the client (observed)

The line reached the mvnd client output in every run that expected one:

- with `-B`;
- without `-B` on a pseudo terminal (`script`), where it appeared after `BUILD FAILURE` and `Total time`;
- with `-Dmvnd.serial`.

With `-q` the line is hidden. Maven 3.10.0 without mvnd behaves the same on the same fixture, as the README already says.

## Installation scope (observed)

With the extension declared only in `$HOME/.m2/extensions.xml` and a fresh daemon:

- mvnd 1.0.3 (Maven 3.9.11): the build succeeded, the log held no `coreExtension>dev.omatheusmesmo` realm and no mvn-ding line.
- Maven 3.10.0, same file and fixture: `[WARNING] [mvn-ding] noext: build succeeded but was slow after 9.8s (limit 0.0s)`.

The other ways of installing under mvnd (its bundled `mvn/conf/extensions.xml`, `lib/ext`, `mvnd.coreExtensions`) were not tried.

## Overhead (observed, noisy)

Wall time in milliseconds of `mvnd -B -ntp -q compile` on an up to date single module project, warm daemons, 30 runs each in shuffled order. mvnd uses a separate daemon for a different set of core extensions, so each variant has its own.

| Variant | Median | 25th percentile | 75th percentile | Min | Max |
| --- | --- | --- | --- | --- | --- |
| with mvn-ding | 275 | 221 | 345 | 156 | 13580 |
| without | 278 | 191 | 321 | 140 | 790 |

The load average was about 35 on 12 processors, so only a large difference would show. The medians differ by less than the spread, so no overhead was measurable. An earlier pass of 12 runs in a fixed order was discarded: its variants differed by about 150 ms even between two that both loaded the extension.

The extension's own startup timing in a warm daemon (`mvn-ding ready in N microseconds`) was 162130 for the first build and 7707, 1535, 847 and 5739 for the next four.

## Follow-up

1. README: replace "mvnd is not tested" with a statement that mvnd 1.0.3 works with `.mvn/extensions.xml`, that `~/.m2/extensions.xml` is not read there, and how this relates to the Maven 3.10 minimum.
2. CI: done (#94). The `mvnd` job in `.github/workflows/ci.yml` runs a failing build and then a successful one of another project through one mvnd 1.0.3 daemon on Linux, with `.mvn/extensions.xml` fixtures, and asserts exactly one terminal line for each.
3. Optional: decide whether the popup encoding should follow something other than the daemon's `sun.jnu.encoding`. The effect is cosmetic.

## Limitations

- mvnd 2.x (Maven 4) was not tested.
- macOS and Windows were not tested.
- Real popup and sound delivery was not exercised; the notification tools were fakes.
- Concurrent builds, which make mvnd use more than one daemon, and IDE clients were not tested.
