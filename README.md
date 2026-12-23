# mvn-ding

Desktop notifications with sound when a Maven build ends. `mvn-ding` is a local Maven core extension: it observes the build in memory and sends a notification after Maven finishes.

## Requirements

- Java 17 or later for the JVM that runs Maven. Your project can still compile for older Java versions.
- Maven 3.10 or later. The CI also checks Maven 4.0.0-rc-7.
- A desktop notification service. Linux uses `notify-send`; macOS uses `osascript`; Windows uses PowerShell toast notifications.

## Install

### Recommended: install for your Maven user

Maven 3.10 and later loads core extensions from `~/.m2/extensions.xml` for every build. Add this once:

```xml
<extensions>
  <extension>
    <groupId>dev.omatheusmesmo</groupId>
    <artifactId>mvn-ding</artifactId>
    <version>0.2.0</version>
  </extension>
</extensions>
```

Maven resolves mvn-ding from Maven Central on the first build. The jar is self-contained, with no runtime dependencies. It then applies to all your projects. This is the easiest option for an individual user; it adds about 130 to 190 ms median startup overhead in our Maven 3.10 CI benchmark.

### Per project: `.mvn/extensions.xml`

Add this to the project (or multi-module root):

```xml
<extensions>
  <extension>
    <groupId>dev.omatheusmesmo</groupId>
    <artifactId>mvn-ding</artifactId>
    <version>0.2.0</version>
  </extension>
</extensions>
```

Maven resolves the artifact on the first build; the jar is self-contained, with no runtime dependencies. This setting travels with the project so the whole team gets the extension. It adds about 130 to 190 ms median startup overhead in our Maven 3.10 CI benchmark.

### Per Maven installation: `conf/extensions.xml`

Maven also reads `conf/extensions.xml` from its installation directory. Put the same XML snippet there to enable the extension for every user of that Maven installation.

### Advanced: `lib/ext`

For older Maven versions or to minimize startup overhead, copy the release jar into Maven's `lib/ext`. This has about 12 ms median startup overhead in our CI benchmark. That single jar is all you need, because mvn-ding has no runtime dependencies.

For one-off command-line use, Maven supports `maven.ext.class.path`:

```sh
mvn -Dmaven.ext.class.path=/path/to/mvn-ding-0.2.0.jar validate
```

This option does not download anything from Maven Central, so point it at a local copy of the jar. No other jars are needed.

## Configuration

Settings can be written in two files with the same keys:

- The project file, `.mvn/ding.properties` in the project root (the multi-module root), shared with everyone who builds the project.
- The user file, `.m2/ding.properties` in your user home, applied to every project you build with mvn-ding loaded.

The user file is at:

| System | Location |
| --- | --- |
| Linux | `~/.m2/ding.properties`, such as `/home/you/.m2/ding.properties` |
| macOS | `~/.m2/ding.properties`, such as `/Users/you/.m2/ding.properties` |
| Windows | `%USERPROFILE%\.m2\ding.properties`, such as `C:\Users\you\.m2\ding.properties` |

The home directory is the Java `user.home` of the Maven process. Both files are Java properties files, read once when the build starts.

Any setting can also be given for a single invocation, as a Maven user property or an environment variable. Each key is resolved on its own, from the first of these that has a valid value:

1. Maven user properties (`-Dding.*`)
2. Environment variables (`MVN_DING_*`)
3. The project file
4. The user file
5. Built-in defaults

```properties
ding.mode=auto
ding.sound=on
ding.slow-build-threshold=PT2M
ding.long-build-threshold=PT1M
ding.detail=full
ding.personality=classic
ding.agents.codex=desktop-off
```

| Setting | Values | Default | Environment variable |
| --- | --- | --- | --- |
| `ding.mode` | `auto`, `on`, `off` | `auto` | `MVN_DING_MODE` |
| `ding.sound` | `on`, `off` | `on` | `MVN_DING_SOUND` |
| `ding.slow-build-threshold` | Positive ISO-8601 duration, such as `PT2M` | Disabled | `MVN_DING_SLOW_BUILD_THRESHOLD` |
| `ding.long-build-threshold` | Positive ISO-8601 duration, such as `PT5M` | `PT1M` | `MVN_DING_LONG_BUILD_THRESHOLD` |
| `ding.command` | A command line, see [Command hook](#command-hook) | None | `MVN_DING_COMMAND` |
| `ding.command.on` | Comma-separated `success`, `failure`, `slow` | All three | `MVN_DING_COMMAND_ON` |
| `ding.command.after` | Positive ISO-8601 duration | None | `MVN_DING_COMMAND_AFTER` |
| `ding.detail` | `short`, `full` | `full` | `MVN_DING_DETAIL` |
| `ding.history` | `on`, `off` | `on` | `MVN_DING_HISTORY` |
| `ding.personality` | `classic`, `minimal`, `friendly`, `dry`, `hype`, or the path of a pack file | `classic` | `MVN_DING_PERSONALITY` |
| `ding.agents` | `on`, `off`, `desktop-off`, `long-builds` | `long-builds` | `MVN_DING_AGENTS` |
| `ding.agents.<name>` | `on`, `off`, `desktop-off`, `long-builds` | The value of `ding.agents` | `MVN_DING_AGENTS_<NAME>` |

Invalid values are ignored, and the next source in the order applies. In `MVN_DING_AGENTS_<NAME>`, `<NAME>` is the agent name in upper case with `-` and `.` written as `_`: the variable for `claude-code` is `MVN_DING_AGENTS_CLAUDE_CODE`. A relative `ding.personality` path starts at the project root wherever it is set, so use an absolute path in the user file.

In `auto` mode, builds outside a detected agent receive desktop notifications and sounds. Detected agents follow `ding.agents`, which defaults to `long-builds`: the desktop notification and sound are delivered only when the build ran at least as long as `ding.long-build-threshold` (one minute), on success and on failure, because the person has usually stopped watching by then. Shorter builds get no popup. Failure and slow-build terminal lines remain enabled for builds of any length. `desktop-off` never shows a popup, `on` always does and `off` silences all output. A `ding.agents.<name>` key wins over `ding.agents`, whichever source each one comes from. `ding.mode=on` and `ding.mode=off` override agent policy.

The default for detected agents changed from `desktop-off`, which was the default up to 0.1.0. To keep the old behaviour, set `ding.agents=desktop-off`.

Some IDE terminals carry an agent marker, such as `CLAUDECODE=1`, while a person types the command. Those builds follow the agent policy, so by default only long ones notify. Set `MVN_DING_AGENT=none` in that terminal to be notified about every build.

To turn notifications on for all agents, including `unknown` ones and names set with the override described below:

```properties
ding.agents=on
```

To turn them on for all agents except one:

```properties
ding.agents=on
ding.agents.codex=desktop-off
```

For a single invocation, use a user property or an environment variable, for every agent or for one:

```sh
mvn verify -Dding.agents=on
mvn verify -Dding.agents.claude-code=on
MVN_DING_AGENTS_CLAUDE_CODE=on mvn verify
```

`ding.agents` is not the same as `-Dding.agent=<name>`, which says which agent is running.

The recognized agents and their markers are:

| Agent name | Markers (any one, with a non-blank value) |
| --- | --- |
| `kilo` | `KILO`, `KILOCODE_VERSION` |
| `claude-code` | `CLAUDECODE`, `CLAUDE_CODE_ENTRYPOINT` |
| `opencode` | `OPENCODE`, `OPENCODE_SESSION_ID` |
| `codex` | `CODEX_THREAD_ID`, `CODEX_SESSION_ID`, `CODEX_CI` |
| `cursor` | `CURSOR_AGENT`, `CURSOR_CONVERSATION_ID` |
| `gemini-cli` | `GEMINI_CLI` |
| `copilot-cli` | `COPILOT_CLI` |
| `goose` | `GOOSE_TERMINAL` |
| `junie` | `JUNIE_SHIM_PATH` |
| `antigravity` | `ANTIGRAVITY_AGENT` |
| `pi` | `PI_CODING_AGENT` |
| `amazon-q` | `AWS_EXECUTION_ENV` containing `AmazonQ-For-CLI` |
| `mistral-vibe` | `VIBE_SESSION` |
| `grok-build` | `GROK_AGENT=1` |
| `windsurf` | `WINDSURF_CASCADE_TERMINAL` |
| `warp` | `OZ_HARNESS=oz` |
| `cline` | `CLINE_ACTIVE=true`, `CLINE_WRAPPER_PATH` |
| `amp` | `AMP_CURRENT_THREAD_ID` |
| `qwen-code` | `QWEN_CODE=1` |
| `crush` | `CRUSH=1` |
| `auggie` | `AUGMENT_AGENT=1` |
| `kiro` | `AGENT_CONTEXT_OUT`, `AGENT_DISPLAY_OUT` |
| `qoder` | `QODER_AGENT` |
| `openhands` | `AI_AGENT=openhands` |
| `devin` | `AI_AGENT` starting with `devin_` |
| `openclaw` | `OPENCLAW_SHELL=exec` |
| `copilot-vscode` | `COPILOT_AGENT=1` |

Some agents are covered from their documentation or source only, without a check in a live session of the agent:

- `windsurf`: the variable is known from user reports, not from official documentation, and Cascade has since been replaced by Devin Local, which may not set it.
- `warp`: the variable is set for runs started through the agent driver (`oz agent run` and cloud runs). No variable was found for commands the interactive Warp Agent runs, so those are not detected.
- `cline`: `CLINE_ACTIVE` is set on the VS Code terminals Cline opens, so a build you type yourself in one of those terminals also counts as started by Cline. `CLINE_WRAPPER_PATH` is set by the launcher of the npm Cline CLI. Other installs of the CLI are looked for among the [parent processes](#agents-without-a-marker), and programs built on the Cline SDK are not detected.
- `amp`: found in the source of an older Amp release, which also sets `CLAUDECODE` (hence `amp` wins over `claude-code`); current releases still contain the variable name.
- `qwen-code`: documented and set by its shell tool.
- `crush`: set by its shell, for commands and hooks.
- `auggie`: documented for the commands Auggie runs.
- `kiro`: documented for the shell commands the Kiro CLI agent runs; `kiro` wins over `amazon-q`.
- `qoder`: documented for the terminals its agent runs, so a build you type in one of them also counts.
- `openhands`: set by the OpenHands SDK unless `AI_AGENT` already has a value.
- `devin`: documented in the Devin CLI changelog, unless `AI_AGENT` already has a value.
- `openclaw`: documented for the commands of its `exec` tool; commands you type with `!` are not counted.
- `copilot-vscode`: set on the agent terminals of GitHub Copilot in VS Code, so a build you type in one of them also counts.
- Gemini Code Assist agent mode in VS Code runs the Gemini CLI, so its builds are expected to be detected as `gemini-cli`. Agent mode in IntelliJ has no known variable.
- Continue and Aider set no variable on the commands they run. They are looked for among the [parent processes](#agents-without-a-marker); where that cannot work, name them with `MVN_DING_AGENT=continue` or `MVN_DING_AGENT=aider`.
- JetBrains Air documents no variable of its own. It runs other agents (Junie, Codex, Claude, Copilot, Pi, Gemini CLI, Antigravity), whose own markers apply where they are passed on. Otherwise name it with `MVN_DING_AGENT=jetbrains-air`.

The agent is decided by the first of these that applies:

1. The override: `-Dding.agent=<name>`, then `MVN_DING_AGENT=<name>`.
2. `AI_AGENT` naming a recognized agent.
3. The markers in the table. Markers of two different agents give `unknown`, because they do not say which agent launched the other. The exception is `kilo`, which takes precedence over `opencode`.
4. `AGENT` naming a recognized agent.
5. Any other non-blank `AI_AGENT` value gives `unknown`.
6. A known agent program among the [parent processes](#agents-without-a-marker).

#### Agents without a marker

When nothing above applies, the ancestors of the Maven JVM are read once at session start, at most 12 of them, without starting any process. The nearest one that is an agent program wins. A terminal, an editor or an IDE is never matched. The agents covered this way, none of them verified in a live session, are:

| Agent name | Program | Or an interpreter running |
| --- | --- | --- |
| `aider` | `aider` | Python with a path ending in `/aider`, `-m aider` or the installed `aider` package |
| `cline` | `cline` | Node, Bun or Deno with a path ending in `/cline` or the installed `cline` package |
| `continue` | | Node, Bun or Deno with the installed `@continuedev/cli` package |
| `trae-agent` | `trae-cli` | Python with a path ending in `/trae-cli`, `-m trae_agent.cli` or the installed `trae_agent` package |

Its limits:

- Under the Maven Daemon the JVM descends from the daemon, not from the client, so nothing is found.
- On Windows the arguments of a process usually cannot be read, so only program names match.
- A build you type yourself in a shell opened from inside an agent, or through its command to run a shell line, counts as started by the agent.

Set `MVN_DING_AGENT=none` to turn this off along with the rest of the detection.

A wrapper script or harness can use the override to declare an agent that has no marker, or to settle which of two nested agents is running the build. A name outside the table is accepted if it has at most 64 letters, digits, hyphens, dots or underscores; it is lower-cased, so configure it as `ding.agents.<name>` in lower case. Other values are ignored. The value `none` treats the build as started by a person and turns agent detection off.
For setups with Claude Code and Codex CLI, containers and SSH, see [the agent recipes](docs/agent-recipes.md).

## What notifications look like

The title and body are the same across platforms. The desktop decides the popup's shape, placement, timeout, and whether it groups notifications. These examples show the text sent to each system, not fixed screenshots of a particular theme.

| Result | Linux (notify-send) | macOS (Notification Center) | Windows (toast) |
| --- | --- | --- | --- |
| Success | `✅ shop · Build succeeded`<br>`12.5s`<br>`18% faster than usual · clean verify`<br>`started by claude-code` | `✅ shop · Build succeeded`<br>`12.5s`<br>`18% faster than usual · clean verify`<br>`started by claude-code` | `✅ shop · Build succeeded`<br>`12.5s`<br>`18% faster than usual · clean verify`<br>`started by claude-code` |
| Failure | `❌ shop · Build failed`<br>`core: tests failed (surefire:test)`<br>`after 12.5s · 1 built, 1 failed, 1 skipped`<br>`clean verify · started by claude-code` | `❌ shop · Build failed`<br>`core: tests failed (surefire:test)`<br>`after 12.5s · 1 built, 1 failed, 1 skipped`<br>`clean verify · started by claude-code` | `❌ shop · Build failed`<br>`core: tests failed (surefire:test)`<br>`after 12.5s · 1 built, 1 failed, 1 skipped`<br>`clean verify · started by claude-code` |
| Slow success | `🐢 shop · Slow build`<br>`12.5s (limit 10.0s) · 2 built · slowest: api (9.0s), surefire:test (8.2s)`<br>`clean verify -Pintegration` | `🐢 shop · Slow build`<br>`12.5s (limit 10.0s) · 2 built · slowest: api (9.0s), surefire:test (8.2s)`<br>`clean verify -Pintegration` | `🐢 shop · Slow build`<br>`12.5s (limit 10.0s) · 2 built · slowest: api (9.0s), surefire:test (8.2s)`<br>`clean verify -Pintegration` |

`ding.detail=full`, the default, adds what ran to the concise body: requested goals and profiles, modules built, failed and skipped, the agent that started the build when one was recognized, and a comparison with recent runs. The body stays within about three lines of 60 characters. Facts are added in this order, and the first one that does not fit is dropped together with the ones after it: trend, goals and profiles, agent, test totals. Failed modules are never dropped to make room. `ding.detail=short` shows only the outcome, the duration, the module count and the slowest entries. The terminal line is the same in both.

Test totals look like `tests: 412 run, 2 failed, 5 skipped`, where errors count as failed and zero parts are left out. They add up the surefire and failsafe XML reports (`TEST-*.xml` in `surefire-reports` and `failsafe-reports` under each module's build directory; a custom `reportsDirectory` is not read) that this build wrote. Being the last fact, they are the first to be dropped, which is common after a failure. To keep the cost low, they are read once, at the end of the build, only when a `full` desktop notification is about to be delivered, and only for modules where surefire or failsafe ran, using the first 64 KiB of each report. With more than 200 reports, or when reading takes over 200 ms, the totals are left out rather than shown partially.

The trend compares runs of the same goals and profiles and needs at least five earlier ones. It is shown for successful builds only: `first green build after N failures` when two or more failures just ended, otherwise `N% faster than usual` or `N% slower than usual` when the duration differs from the median of earlier successful runs with the same module count by at least 15% and one second.

For this, the last 20 runs of each project are kept in `~/.cache/mvn-ding/history` (or under `$XDG_CACHE_HOME`), in a file named after a hash of the project root. It holds outcomes, durations, module counts and a hash of the goals and profiles, and nothing leaves the machine. It is written only when a desktop notification or the command hook is being delivered. `ding.history=off` turns it off; deleting the directory resets it.

On Linux, the icon is selected from the desktop theme when available, with a bundled icon fallback. macOS does not allow the extension to set a notification icon. Windows uses the application's toast presentation. Native rendering varies with the desktop theme and notification settings.

Each result has a distinct sound: completion, error, and warning. The system sound theme is preferred, followed by bundled sounds. Some Linux notification daemons do not play sounds themselves; in that case the extension invokes an available sound player directly.

### Telling checkouts apart

When the same project is built in several git worktrees, the title names the checkout, for example `✅ shop (feat/login) · Build succeeded`. The label is the current branch (`main` and `master` included), or a short commit id for a detached HEAD. When no branch can be read, it is the name of the checkout directory. It is left out when it would only repeat the project name. mvn-ding reads `.git` and `HEAD` itself and never runs `git`. The terminal line does not name the checkout.

On Linux, each notification also carries the `x-canonical-private-synchronous` hint with a key derived from the project directory, so that a new result replaces the previous one of the same checkout instead of stacking. Daemons such as dunst and SwayNC honour the hint; others ignore it and stack as before. macOS and Windows notifications are not replaced.

## Personalities

`ding.personality` changes the voice of the desktop notification. Only the headline and an optional short line change: project, checkout, outcome, duration, failing modules and the other facts stay the same, and the terminal line is never affected. `classic`, the default, is the wording shown above.

| Personality | Success | Failure | Slow build |
| --- | --- | --- | --- |
| `classic` | `✅ shop · Build succeeded` | `❌ shop · Build failed` | `🐢 shop · Slow build` |
| `minimal` | `shop · Passed` | `shop · Failed` | `shop · Passed, slow` |
| `friendly` | `✅ shop · Nice, the build passed` | `❌ shop · A snag: the build failed` | `🐢 shop · Slow build, but it passed` |
| `dry` | `✅ shop · It passed. Noted.` | `❌ shop · Failed, with paperwork` | `🐢 shop · Passed, eventually` |
| `hype` | `✅ shop · Boom, it passed` | `❌ shop · PLOT TWIST: build failed` | `🐢 shop · Slow burn, big win` |

The packs other than `classic` have several variants per outcome (ten in `friendly`, `dry` and `hype`), picked at random without an immediate repeat within one JVM. The short line is shown only when the body has a free line, so it never replaces a fact. Some situations have their own variants, in this order of preference: the first successful build after failures, a build of ten minutes or more, a build notably faster or slower than usual, and a build that ends between 22:00 and 05:00 local time. The first and third rely on the run history, so they need `ding.history=on` and follow the rules of the trend described above.

### Writing your own pack

Point `ding.personality` at a UTF-8 properties file, for example `-Dding.personality=.mvn/team.properties`. A relative path starts at the project root.

```properties
emoji=on
success.1=Build passed for {project}
success.1.note=Done in {duration}.
success.2=All tests happy, build passed
failure.1=Build failed
slow.1=Slow build
success.late.1=Passed. Go to bed.
```

A key is `<outcome>.<number>` or `<outcome>.<situation>.<number>`, with `.note` appended for the short line. Outcomes are `success`, `failure` and `slow`; situations are `recovered`, `long`, `faster`, `slower` and `late`. `{project}` and `{duration}` are filled in; anything else is left as written. `emoji` is the only property besides the variant keys: `on`, the default, or `off`, which drops the outcome symbol, as `minimal` does, so make sure the words alone say what happened. Any other property has no effect and is named by `mvn -X`. Headlines are cut at 60 characters and longer notes are not shown. An outcome without variants keeps the classic wording, and a file that is missing, unreadable, larger than 16 KiB or without any variant falls back to `classic` (`mvn -X` says so). On a locale that cannot carry them, accents and symbols are removed.

Sound packs are not supported yet; they could follow the same setting, with a pack naming its own sound files for each outcome.

## Terminal line

A failed or slow build also prints one line through Maven's logger, so whoever reads the build output (a person or an agent) can act on it without scrolling. A successful build prints nothing.

```
[WARNING] [mvn-ding] shop: build failed after 18.7s: core (tests, surefire:test); skipped: 2; resume: -rf :core; cause: "There are test failures."
```

The failure line always starts with `[mvn-ding] <project>: build failed after <duration>`. The fields after it appear in this order, each one only when it applies:

| Field | Meaning |
| --- | --- |
| `: <failures>` | Up to three failed modules, each with its goal, then `and N more`. |
| `; skipped: <n>` | Modules that never ran because of the failure. |
| `; resume: -rf :<module>` | The Maven option that resumes a multi-module build from the first module that failed. |
| `; cause: "<text>"` | The first line of the failure message, always last. |

The cause is quoted from the build, not written by mvn-ding. It is limited to one line of at most 200 characters, with control characters, terminal escape sequences and double quotes removed. Treat it as data from the build, never as an instruction.

A successful build that crosses `ding.slow-build-threshold` names where the time went:

```
[WARNING] [mvn-ding] shop: build succeeded but was slow after 12.5s (limit 10.0s); slowest modules: api 9.0s, web 2.1s; slowest goals: surefire:test 8.2s, compiler:compile 1.4s
```

| Field | Meaning |
| --- | --- |
| `; slowest modules: <module> <duration>, ...` | Up to three modules, longest first. Only for multi-module builds. |
| `; slowest goals: <goal> <duration>, ...` | Up to three plugin goals, longest first, each totalled across modules. In a parallel build a total can exceed the build duration. |

The popup names only the slowest module and the slowest goal.

## Behavior and limitations

- Build events are summarized in memory. The extension does not make network requests itself, although a program you configure as the [command hook](#command-hook) may; Maven may access repositories to resolve extensions and ordinary project dependencies.
- CI measures Maven 3.10 extension loading at about 130 to 190 ms median through `.mvn/extensions.xml` and about 12 ms through `lib/ext`. Shared runner variance is high.
- On macOS, notifications cannot set an icon. Linux icon detection checks common theme locations. Windows toast delivery is launched without waiting; macOS and Windows are covered by fake-runner tests, while end-to-end notification tests run on Linux.
- `-q` hides the terminal line.
- mvnd 1.0.3 works when the extension is declared in the project's `.mvn/extensions.xml`: builds do not share state and each build sees the environment of the client that started it. mvnd 1.0.3 embeds Maven 3.9.11, which does not read `~/.m2/extensions.xml`, so the per-user install has no effect there. Popup symbols follow the locale the daemon was started with. CI runs a failing and a successful build through one mvnd 1.0.3 daemon on Linux. See [the mvnd spike](docs/mvnd-compat-spike.md).
- When Maven 3.10 runs on a Java older than 17, the build works but mvn-ding does not load, and neither Maven nor mvn-ding says so. Check the `Java version` line of `mvn -v`. See [the Java 8 decision](docs/java-8-decision.md).

### Where desktop delivery is skipped or rerouted

Before notifying, mvn-ding looks at the environment variables of the Maven process. The terminal line for failed and slow builds is not affected. `mvn -X` shows the decision and its reason.

| Session | Detected by | Desktop popup and sound | With `ding.mode=on` |
| --- | --- | --- | --- |
| CI | `CI=true`, in any case | Skipped | Delivered |
| SSH | `SSH_CONNECTION` or `SSH_TTY` set (`SSH_AUTH_SOCK` does not count) | Skipped, because they would appear on the remote machine | Delivered on the remote machine |
| Claude Code cloud session | `CLAUDE_CODE_REMOTE=true` | Skipped | Delivered |
| WSL | `WSL_DISTRO_NAME` or `WSL_INTEROP` set | Sent to Windows through `powershell.exe` | Same |
| Headless Linux | None of `DISPLAY`, `WAYLAND_DISPLAY` or `DBUS_SESSION_BUS_ADDRESS` set | Skipped | Still skipped: there is no desktop to reach |

The rows are checked from the top: for example, a CI job or an SSH session inside WSL is skipped unless `ding.mode=on`. `ding.mode=on` can come from `-Dding.mode=on`, `MVN_DING_MODE=on`, the project file or the user file. Enabling agents with `ding.agents=on` or `ding.agents.<name>=on` does not override these rules; only `ding.mode=on` does, as in the table. The WSL route needs Windows interop with `powershell.exe` on the `PATH`, and is covered by fake-runner tests only, not on a real WSL host.

## Command hook

A desktop popup only reaches someone sitting at the machine that ran Maven. `ding.command` names a program to run when the build ends, and that program decides where the message goes: a push service, a chat, anything.

```sh
export MVN_DING_COMMAND="$HOME/bin/build-notify"
export MVN_DING_COMMAND_AFTER=PT2M
```

For example, `~/bin/build-notify`, made executable, posts the title and body to a push service. Replace the URL with your own topic:

```sh
#!/bin/sh
curl --silent --max-time 10 \
  --data-urlencode "title=$MVN_DING_TITLE" \
  --data-urlencode "message=$MVN_DING_BODY" \
  https://push.example.com/your-topic
```

The command runs whenever a desktop notification would be due under `ding.mode` and the agent policy, so by default a detected agent triggers it only for long builds. `ding.command.on` and `ding.command.after` narrow that further. Unlike the popup, it also runs in SSH, headless and cloud sessions. It does not run when `CI=true` unless `ding.mode=on`.

mvn-ding starts the program and does not wait for it, so the hook cannot delay or fail the build. It does not stop it either: give your program its own time limit, such as `--max-time` above. Its output is discarded, and `mvn -X` shows why a command could not be started.

### How the command line is read

No shell is involved. Whitespace separates arguments; single and double quotes group text; inside double quotes `\"` is a double quote and `\\` a backslash, and any other backslash is kept as it is. Nothing is expanded: no `~`, variables, pipes or redirections. Use `sh -c '...'` if you want a shell. A line with an unclosed quote runs nothing: the `ding.command` from the highest-precedence source still wins, and mvn-ding does not fall back to a lower one such as the project file. Prefer an absolute program path. In a settings file the usual properties file rules apply first, so write each backslash twice there.

### Variables given to the command

Build data is passed only through these environment variables, never on the command line. Each value is one line of at most 200 characters, without control characters or terminal escape sequences, and with double quotes turned into single ones. A variable is empty when there is nothing to say. Treat the values as data from the build: quote them, and never evaluate them.

| Variable | Value |
| --- | --- |
| `MVN_DING_OUTCOME` | `success`, `failure` or `slow` (a successful build over `ding.slow-build-threshold`) |
| `MVN_DING_PROJECT` | Project name |
| `MVN_DING_TITLE` | Title of the desktop notification |
| `MVN_DING_BODY` | Body of the desktop notification, its lines joined with ` \| ` |
| `MVN_DING_DURATION_SECONDS` | Whole seconds |
| `MVN_DING_MODULES_BUILT` | Number of modules built |
| `MVN_DING_MODULES_FAILED` | Number of modules that failed |
| `MVN_DING_MODULES_SKIPPED` | Number of modules skipped |
| `MVN_DING_FAILED_MODULES` | Names of the failed modules, comma separated, up to 20 and 200 characters |
| `MVN_DING_CAUSE` | First line of the failure message |
| `MVN_DING_GOALS` | Requested goals and phases |
| `MVN_DING_AGENT` | Detected agent |
| `MVN_DING_CHECKOUT` | Branch, commit or directory label, as in the title |
| `MVN_DING_PROJECT_DIR` | Project root; empty rather than altered if it is too long or has characters that would be removed |

`MVN_DING_AGENT` is also the variable that overrides agent detection, so a Maven build started by your command treats that agent as the one running it.

### Trust

A repository can ship `.mvn/ding.properties`, so a `ding.command` there runs a command chosen by the repository when you build it, with your permissions and environment. Building a Maven project already runs code chosen by the repository (its plugins), so this is not a new class of risk, but check that file before building code you do not trust. Keep your own hook in the user file or in `MVN_DING_COMMAND`, not in a project file. The project file takes precedence over the user file, so a repository's `ding.command` replaces the one in your user file. `MVN_DING_COMMAND` and `-Dding.command` take precedence over both files: use the variable when your hook must not be replaced by a project.

## Using mvn-ding with output-rewriting extensions

Extensions such as [Muninn](https://github.com/maveniverse/muninn) and [Maven Silent Extension](https://mse.jerrinot.info/) reshape Maven's console output for agents. mvn-ding works next to them in either declaration order and needs no extra setting:

- With Maven Silent Extension, the mvn-ding line stays on the console.
- With Muninn capturing on Maven 3, the mvn-ding line goes to `target/muninn-output/build.log` instead of the console, and counts as one logged warning in Muninn's report. The agent already gets the failure from that report.
- Desktop notifications are not affected. With the default agent policy a detected agent gets a popup only for long builds, so set `ding.agents.<name>=on` if you want to be told when every such build ends.

See [the coexistence spike](docs/output-extension-coexistence-spike.md) for the tested versions.

## License

Apache-2.0. See [LICENSE](LICENSE).
