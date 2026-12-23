# Terminal notifications through OSC sequences and the bell

## Objective

Decide whether mvn-ding should notify through the terminal itself (OSC 9, OSC 777, OSC 99 or the bell), so that the notification reaches the person's own terminal emulator, including over SSH, without a desktop notification program.

## Decision

**Implement as a channel for person-started builds only, opt-in and off by default.**

- It fills a real gap: over SSH, mvn-ding skips the popup today because it would appear on the remote machine. The command hook can already cover it with a small script (see below), so this is a convenience with safety built in, not a new capability.
- It cannot serve agent builds. Claude Code's shell tool has no terminal to write to, and whatever goes to stdout is read by the agent as text.
- It must write to `/dev/tty`, never to stdout or through Maven's logger, so that a build whose output is captured stays clean. A successful build still prints no line.
- One sequence per build, chosen by the user. There is no reliable way to guess the terminal from inside an SSH session, and several terminals honour more than one sequence, so sending all of them would notify several times.

## Tested versions

| Component | Version |
| --- | --- |
| foot | 1.28.0 |
| kitty | 0.51.1 |
| Ghostty | 1.4.0+omarchy.2 |
| Alacritty | 0.17.0 |
| tmux | 3.8 |
| sway (headless) | 1.12 |
| Claude Code | 2.1.355 |
| Java | 21.0.13.1 (Eclipse Adoptium) |
| OS | Linux 7.3.10, amd64 |

## Terminals (observed)

Each terminal ran inside a headless sway session with a private D-Bus session bus and a fake `org.freedesktop.Notifications` service that logged `Notify` calls, so nothing appeared on the real desktop. A script in the terminal wrote one sequence at a time:

```sh
printf '\033]9;text\033\\'
printf '\033]777;notify;title;body\033\\'
printf '\033]99;;text\033\\'
printf '\007'
```

| Terminal | OSC 9 | OSC 777 | OSC 99 | BEL |
| --- | --- | --- | --- | --- |
| foot | Notification | Notification | Notification | No `Notify` call |
| kitty | Notification | Notification | Notification | No `Notify` call |
| Ghostty | Notification | Notification | None | No `Notify` call |
| Alacritty | None | None | None | No `Notify` call |

kitty and Ghostty ran with their default files disabled, foot with no user configuration. This shows that the terminal asked for a notification, not how a real daemon draws it. The headless compositor had no input devices, so suppression of notifications for a focused window was **not** exercised. foot has such a setting (`inhibit-when-focused`, on by default, see `foot.ini(5)`).

## Other terminals (read in documentation, not tested)

| Terminal | What is documented |
| --- | --- |
| iTerm2 | OSC 9 posts a notification ([escape codes](https://iterm2.com/documentation-escape-codes.html)). Claude Code's documentation says alerts from escape sequences must be [enabled in the profile](https://code.claude.com/docs/en/terminal-config#get-a-terminal-bell-or-notification) |
| WezTerm | OSC 9 and OSC 777 show a toast; BEL does not ([escape sequences](https://wezterm.org/escape-sequences.html)) |
| Windows Terminal | OSC 777 since [Preview 1.26](https://github.com/microsoft/terminal/releases/tag/v1.26.2734.0), off by default (`compatibility.allowOSC777`); a bell can be turned into a notification with `bellStyle`, also off by default. The release notes say nothing about OSC 9, while the [Claude Code hooks reference](https://code.claude.com/docs/en/hooks) lists Windows Terminal under OSC 9. Treat OSC 9 there as unconfirmed |
| Warp | OSC 777, per the Claude Code hooks reference |
| Apple Terminal | Bell only, as a flash or Dock bounce ([Claude Code terminal notes](https://code.claude.com/docs/en/terminal-config#get-a-terminal-bell-or-notification)) |
| VS Code, GNOME Terminal and other VTE terminals, Konsole | No primary source was checked. Do not assume any notification |

## tmux (observed)

A detached tmux server with `-f /dev/null` on a private socket, with a client attached through a pseudo terminal that recorded the bytes tmux sent outwards. "Wrapped" is the tmux passthrough form, `ESC P tmux ; <sequence with every ESC doubled> ESC \`.

| `allow-passthrough` | Pane | Raw OSC 9, 777, 99 | Wrapped OSC 9, 777, 99 | BEL |
| --- | --- | --- | --- | --- |
| `off` (default) | visible | dropped | dropped | forwarded |
| `off` | in a hidden window | dropped | dropped | forwarded |
| `on` | visible | dropped | forwarded | forwarded |
| `on` | in a hidden window | dropped | dropped | forwarded |
| `all` | visible | dropped | forwarded | forwarded |
| `all` | in a hidden window | dropped | forwarded | forwarded |

So under tmux an OSC notification needs both the wrapper (when `TMUX` is set) and a user setting. A build left running in another window, which is when a notification matters, needs `allow-passthrough all`. The bell gets through without any setting.

## SSH

Escape sequences are bytes in the terminal stream, so an SSH session with a pseudo terminal carries them to the local emulator. This was **not** tested here. `ssh host mvn verify` without `-t` allocates no pseudo terminal, so there is no `/dev/tty` on the remote side and the channel would do nothing. `TERM_PROGRAM` is normally not forwarded by SSH, which is why the sequence should be a setting and not a guess.

## Agent harnesses

### Claude Code (observed)

From a command run by Claude Code's shell tool, standard output and error were pipes, `tty` reported `not a tty`, and opening `/dev/tty` failed:

```text
console=false /dev/tty=/dev/tty (No such device or address)
```

This line comes from a small Java program that tried to write an OSC 9 sequence to `/dev/tty`. Printing sequences to stdout instead left their payload (`]9;hello`, `]777;notify;t;x`) in the text returned to the agent: it is noise in the context, and no notification is raised.

The hooks reference says the same about [hooks](https://code.claude.com/docs/en/hooks): they run without a controlling terminal, and ask Claude Code to write a sequence through the `terminalSequence` field, limited to OSC 0, 1, 2, 9, 99, 777 and BEL.

### Harnesses that run commands on a pseudo terminal

The same Java program run under `script`, with stdout piped:

```text
console=false^[]9;from-java^G /dev/tty=written
```

Writing to `/dev/tty` works there even though stdout is a pipe, and the bytes land in whatever records that pseudo terminal. A harness that runs commands this way would capture the sequence, which is why the channel must be off whenever an agent is detected, not only when `/dev/tty` cannot be opened.

### Other agents

Codex CLI and OpenCode builds were **not** tested. Codex has its own terminal notifications for the end of a turn: its documentation lists `auto`, `osc9` and `bel` for [`tui.notification_method`](https://learn.chatgpt.com/docs/config-file/config-advanced), and the installed CLI (0.174.0) also accepts `osc777`.

## What already works today: the command hook

`ding.command` runs a user program when the build ends, also in SSH and headless sessions. The program is started by Maven, so in a person's shell it can open the same terminal. Observed with mvn-ding built from commit `004b9eb`, Maven 3.10.0, under `script` with `SSH_CONNECTION` set and no agent, with this hook:

```sh
#!/bin/sh
printf '\033]9;%s\033\\' "$MVN_DING_TITLE" > /dev/tty
```

The pseudo terminal received `^[]9;shop (p) - Build failed^[\` and nothing of it was in Maven's redirected output. mvn-ding does not wait for the hook, and `script` was kept open for three seconds after the build.

What the script leaves to the user, and a channel would handle: the tmux wrapper, staying silent for agent builds (`MVN_DING_AGENT` is not empty then), and a separate setting from the one hook slot, which someone may already use for a push service.

## Duplicates

For agent builds there is nothing to duplicate, because the channel would be off. The harness reports that the agent needs you or that its turn ended, which is not the build result. For person-started builds, a local desktop already gets the popup, so the terminal channel should be used only when the user selects it. Selecting it on a local desktop together with the popup would notify twice.

## Follow-up issue (draft, not filed)

> **Title:** Add an opt-in terminal notification channel for person-started builds
>
> **Goal.** Let a person who runs Maven over SSH or in a container be notified by their own terminal emulator, without writing a `ding.command` script.
>
> **Acceptance criteria.**
> - A setting `ding.terminal-notification` with `off` (default), `bel`, `osc9`, `osc777` and `osc99`, with the matching environment variable.
> - The channel writes only to `/dev/tty`. Nothing goes to stdout, stderr or the Maven logger. If `/dev/tty` cannot be opened, it does nothing and logs at DEBUG.
> - It is off when an agent is detected or `CI=true`, and when `ding.mode=off`.
> - When `TMUX` is set, OSC sequences use the tmux passthrough form. The README says that `allow-passthrough` is needed, and `all` for hidden windows.
> - Exactly one notification is sent per build.
> - Title and body have control characters removed, and `;` in the title cannot change the fields of OSC 777. An OSC 9 message does not start with digits followed by `;`.
> - It is a channel behind the existing delivery seam and shares its deadline.
> - The SSH skip still applies to desktop popups.

## Limitations

- SSH, containers, macOS and Windows were not tested. `/dev/tty` does not exist on Windows.
- No real notification daemon was used, and focus suppression was not exercised.
- GNU screen was not tested.
