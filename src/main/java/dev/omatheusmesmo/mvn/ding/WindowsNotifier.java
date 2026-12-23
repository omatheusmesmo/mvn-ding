package dev.omatheusmesmo.mvn.ding;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Launches the toast without waiting, because a cold PowerShell start often exceeds the notifier timeout.
 *
 * <p>From WSL the same executable is started through Windows interop, which only passes on the variables named in
 * {@code WSLENV}.
 */
public final class WindowsNotifier implements Notifier {

    static final String TITLE_VARIABLE = "MVN_DING_TITLE";
    static final String BODY_VARIABLE = "MVN_DING_BODY";
    static final String SOUND_VARIABLE = "MVN_DING_SOUND";
    static final String WSL_SHARING_VARIABLE = "WSLENV";

    private static final Logger LOGGER = LoggerFactory.getLogger(WindowsNotifier.class);
    private static final String SHARED_WITH_WINDOWS =
            TITLE_VARIABLE + "/w:" + BODY_VARIABLE + "/w:" + SOUND_VARIABLE + "/pw";
    private static final String SCRIPT =
            """
            try {
            $ErrorActionPreference = 'Stop';
            [Windows.UI.Notifications.ToastNotificationManager, Windows.UI.Notifications, ContentType = WindowsRuntime] | Out-Null;
            [Windows.Data.Xml.Dom.XmlDocument, Windows.Data.Xml.Dom.XmlDocument, ContentType = WindowsRuntime] | Out-Null;
            $title = [System.Security.SecurityElement]::Escape($env:MVN_DING_TITLE);
            $body = [System.Security.SecurityElement]::Escape($env:MVN_DING_BODY);
            $xml = New-Object Windows.Data.Xml.Dom.XmlDocument;
            $xml.LoadXml('<toast><visual><binding template=''ToastGeneric''><text>' + $title + '</text><text>' + $body + '</text><text placement=''attribution''>mvn-ding</text></binding></visual>%s</toast>');
            $app = '{1AC14E77-02E7-4E5D-B744-2EB1AE5198B7}\\WindowsPowerShell\\v1.0\\powershell.exe';
            [Windows.UI.Notifications.ToastNotificationManager]::CreateToastNotifier($app).Show([Windows.UI.Notifications.ToastNotification]::new($xml));
            } catch {
            %s
            }
            """;
    private static final String FALLBACK_SOUND =
            """
            $native = Join-Path $env:SystemRoot 'Media\\%s';
            $file = if (Test-Path $native) { $native } else { $env:MVN_DING_SOUND };
            if ($file) { (New-Object System.Media.SoundPlayer $file).PlaySync() }
            """;

    private final CommandRunner runner;
    private final boolean sound;
    private final BundledAssets bundled;
    private final Map<String, String> interop;

    public WindowsNotifier(CommandRunner runner, boolean sound, BundledAssets bundled) {
        this(runner, sound, bundled, Map.of());
    }

    private WindowsNotifier(
            CommandRunner runner, boolean sound, BundledAssets bundled, Map<String, String> interop) {
        this.runner = runner;
        this.sound = sound;
        this.bundled = bundled;
        this.interop = interop;
    }

    static WindowsNotifier acrossWsl(
            CommandRunner runner, boolean sound, BundledAssets bundled, String alreadyShared) {
        String shared = alreadyShared == null || alreadyShared.isBlank()
                ? SHARED_WITH_WINDOWS
                : alreadyShared + ":" + SHARED_WITH_WINDOWS;
        return new WindowsNotifier(runner, sound, bundled, Map.of(WSL_SHARING_VARIABLE, shared));
    }

    @Override
    public void send(Notification notification) {
        NotificationKind kind = notification.kind();
        List<String> command = List.of(
                "powershell.exe", "-NoProfile", "-NonInteractive", "-Command",
                SCRIPT.formatted(audio(kind), fallback(kind)));
        Map<String, String> variables = new HashMap<>(interop);
        variables.put(TITLE_VARIABLE, notification.title());
        variables.put(BODY_VARIABLE, notification.body());
        if (sound) {
            bundled.sound(kind).ifPresent(file -> variables.put(SOUND_VARIABLE, file.toString()));
        }
        if (!runner.launch(command, variables)) {
            LOGGER.debug("PowerShell is not available");
        }
    }

    private String audio(NotificationKind kind) {
        if (!sound) {
            return "<audio silent=''true''/>";
        }
        String event = switch (kind) {
            case SUCCESS -> "Default";
            case FAILURE -> "Reminder";
            case SLOW -> "IM";
        };
        return "<audio src=''ms-winsoundevent:Notification." + event + "''/>";
    }

    private String fallback(NotificationKind kind) {
        if (!sound) {
            return "";
        }
        String media = switch (kind) {
            case SUCCESS -> "Windows Notify System Generic.wav";
            case FAILURE -> "Windows Critical Stop.wav";
            case SLOW -> "Windows Exclamation.wav";
        };
        return FALLBACK_SOUND.formatted(media);
    }
}
