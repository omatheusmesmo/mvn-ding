package dev.omatheusmesmo.mvn.ding;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * A throwaway project built by a real Maven process with a cleared environment, so markers exported by the shell
 * running the tests cannot leak in, and with its own user home, so the developer's Maven configuration cannot either.
 * Where shell scripts run, desktop and sound tools are replaced by scripts that record their calls, and a display is
 * declared so that the build looks like a desktop session even on a headless CI runner.
 */
final class MavenFixture {

    private static final String EXTENSIONS = ".mvn/extensions.xml";
    private static final boolean WINDOWS = System.getProperty("os.name").startsWith("Windows");
    private static final List<String> WINDOWS_VARIABLES = List.of(
            "SystemRoot", "SystemDrive", "windir", "ComSpec", "PATHEXT", "TEMP", "TMP", "ProgramData", "ProgramFiles");
    private static final Duration BUILD_TIMEOUT = Duration.ofMinutes(5);
    private static final List<String> TOOLS = List.of("notify-send", "canberra-gtk-play", "pw-play", "paplay", "aplay");

    private final Path project;
    private final Path tools;
    private final Path calls;
    private final Path share;
    private final Path cache;
    private final Path home;

    MavenFixture(Path directory) throws IOException {
        project = Files.createDirectories(directory.resolve("project"));
        tools = Files.createDirectories(directory.resolve("tools"));
        calls = directory.resolve("calls.log");
        share = directory.resolve("share");
        cache = directory.resolve("cache");
        home = Files.createDirectories(directory.resolve("home"));
        for (String tool : TOOLS) {
            script(tool, "echo \"" + tool + " $*\" >> '" + calls + "'");
        }
        daemonCapabilities("'body'");
        installSystemSounds();
        addExtension();
    }

    void addExtension() throws IOException {
        declareExtension("dev.omatheusmesmo", "mvn-ding", required("it.version"));
    }

    void installForUser() throws IOException {
        Path userExtensions = Files.createDirectories(home.resolve(".m2")).resolve("extensions.xml");
        Files.writeString(userExtensions, extensions("dev.omatheusmesmo", "mvn-ding", required("it.version")));
    }

    void declareExtension(String group, String artifact, String version) throws IOException {
        write(EXTENSIONS, extensions(group, artifact, version));
    }

    private static String extensions(String group, String artifact, String version) {
        return """
                <extensions>
                  <extension>
                    <groupId>%s</groupId>
                    <artifactId>%s</artifactId>
                    <version>%s</version>
                  </extension>
                </extensions>
                """.formatted(group, artifact, version);
    }

    void daemonCapabilities(String capabilities) throws IOException {
        script("gdbus", "echo \"([" + capabilities + "],)\"");
    }

    void removeSystemSounds() throws IOException {
        Files.delete(share.resolve("sounds/freedesktop/stereo/complete.oga"));
    }

    private void installSystemSounds() throws IOException {
        Path sounds = Files.createDirectories(share.resolve("sounds/freedesktop/stereo"));
        Files.createFile(sounds.resolve("complete.oga"));
        Files.createFile(sounds.resolve("dialog-error.oga"));
        Files.createFile(sounds.resolve("dialog-warning.oga"));
    }

    void project() throws IOException {
        write("pom.xml", pom("sample", "jar", ""));
    }

    /** A project whose build runs one passing and one disabled test. */
    void testedProject() throws IOException {
        write("pom.xml", pom("tested", "jar", """
                <build><pluginManagement><plugins>
                  <plugin><artifactId>maven-resources-plugin</artifactId><version>3.3.1</version></plugin>
                  <plugin><artifactId>maven-compiler-plugin</artifactId><version>3.14.1</version></plugin>
                  <plugin><artifactId>maven-surefire-plugin</artifactId><version>3.6.1</version></plugin>
                </plugins></pluginManagement></build>
                <dependencies><dependency>
                  <groupId>org.junit.jupiter</groupId><artifactId>junit-jupiter</artifactId>
                  <version>6.1.3</version><scope>test</scope>
                </dependency></dependencies>
                """));
        write("src/test/java/SampleTest.java", """
                class SampleTest {
                    @org.junit.jupiter.api.Test
                    void passes() {
                    }

                    @org.junit.jupiter.api.Test
                    @org.junit.jupiter.api.Disabled
                    void waits() {
                    }
                }
                """);
    }

    /** A reactor that runs several cheap mojos, so build events reach the extension in numbers. */
    void benchmarkReactor(List<String> modules, int mojosPerProject) throws IOException {
        String declared = modules.stream()
                .map(module -> "<module>" + module + "</module>")
                .collect(Collectors.joining());
        String executions = IntStream.range(0, mojosPerProject)
                .mapToObj(index -> """
                        <execution>
                          <id>step-%d</id>
                          <phase>validate</phase>
                          <goals><goal>run</goal></goals>
                        </execution>
                        """.formatted(index))
                .collect(Collectors.joining());
        write("pom.xml", pom("parent", "pom", "<modules>" + declared + "</modules>"));
        for (String module : modules) {
            write(module + "/pom.xml", pom(module, "pom", """
                    <build>
                      <plugins>
                        <plugin>
                          <artifactId>maven-antrun-plugin</artifactId>
                          <version>3.1.0</version>
                          <executions>%s</executions>
                        </plugin>
                      </plugins>
                    </build>
                    """.formatted(executions)));
        }
    }

    void brokenProject() throws IOException {
        write("pom.xml", pom("broken", "jar", ""));
        write("src/main/java/Broken.java", "class Broken {");
    }

    void reactor(String... healthy) throws IOException {
        List<String> modules = new ArrayList<>(Arrays.asList(healthy));
        modules.add("broken");
        reactor(modules, List.of("broken"), Map.of());
    }

    void reactor(List<String> modules, List<String> broken, Map<String, String> dependencies) throws IOException {
        String declared = modules.stream()
                .map(module -> "<module>" + module + "</module>")
                .collect(Collectors.joining());
        write("pom.xml", pom("parent", "pom", "<modules>" + declared + "</modules>"));
        for (String module : modules) {
            write(module + "/pom.xml", pom(module, "jar", dependency(dependencies.get(module))));
        }
        for (String module : broken) {
            write(module + "/src/main/java/Broken.java", "class Broken {");
        }
        for (String module : modules) {
            if (!broken.contains(module)) {
                write(module + "/src/main/java/Healthy.java", "class Healthy {}");
            }
        }
    }

    void unreadableProject() throws IOException {
        write("pom.xml", "<project>");
    }

    void configure(String properties) throws IOException {
        write(".mvn/ding.properties", properties);
    }

    void configureUser(String properties) throws IOException {
        Path file = Files.createDirectories(home.resolve(".m2")).resolve("ding.properties");
        Files.writeString(file, properties);
    }

    void removeExtension() throws IOException {
        Files.deleteIfExists(project.resolve(EXTENSIONS));
    }

    void breakNotificationTool() throws IOException {
        script("notify-send", "echo broken >&2; exit 1");
    }

    Run build(Map<String, String> variables, String... arguments) throws IOException, InterruptedException {
        return buildWith(Path.of(required("it.maven.home")), variables, arguments);
    }

    Run buildWith(Path mavenHome, Map<String, String> variables, String... arguments)
            throws IOException, InterruptedException {
        List<String> command = new ArrayList<>(List.of(
                mavenHome.resolve(WINDOWS ? "bin/mvn.cmd" : "bin/mvn").toString(),
                "--batch-mode",
                "--no-transfer-progress",
                "-Dstyle.color=never",
                "-Dmaven.repo.local=" + required("it.repository"),
                "-Dmaven.repo.local.tail=" + required("it.repository.tail"),
                "-Dmaven.repo.local.tail.ignoreAvailability=true"));
        command.addAll(Arrays.asList(arguments));
        Path log = project.resolve("build.log");
        ProcessBuilder builder = new ProcessBuilder(command)
                .directory(project.toFile())
                .redirectErrorStream(true)
                .redirectOutput(log.toFile());
        builder.environment().clear();
        builder.environment().putAll(systemVariables());
        builder.environment().put("HOME", home.toString());
        builder.environment().put("MAVEN_OPTS", "-Duser.home=" + home);
        builder.environment().put("JAVA_HOME", System.getProperty("java.home"));
        builder.environment().put("DISPLAY", ":99");
        builder.environment().put("XDG_DATA_DIRS", share.toString());
        builder.environment().put("XDG_CACHE_HOME", cache.toString());
        builder.environment().putAll(variables);
        long started = System.nanoTime();
        Process process = builder.start();
        if (!process.waitFor(BUILD_TIMEOUT.toSeconds(), TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new IllegalStateException("Build timed out: " + Files.readString(log));
        }
        Duration elapsed = Duration.ofNanos(System.nanoTime() - started);
        return new Run(process.exitValue(), Files.readString(log), elapsed);
    }

    private Map<String, String> systemVariables() {
        if (!WINDOWS) {
            return Map.of("PATH", tools + ":/usr/bin:/bin");
        }
        Map<String, String> variables = new HashMap<>();
        for (String name : WINDOWS_VARIABLES) {
            Optional.ofNullable(System.getenv(name)).ifPresent(value -> variables.put(name, value));
        }
        String system = System.getenv("SystemRoot");
        variables.put("PATH", system + "\\System32;" + system);
        variables.put("USERPROFILE", home.toString());
        return variables;
    }

    String toolCalls() throws IOException {
        return Files.exists(calls) ? Files.readString(calls) : "";
    }

    String popups() throws IOException {
        String log = toolCalls();
        int start = log.indexOf("notify-send ");
        return start < 0 ? "" : log.substring(start);
    }

    /** Sound players are not awaited by the build, so their record may appear shortly after it ends. */
    boolean awaitToolCall(String expected) throws IOException, InterruptedException {
        for (int attempt = 0; attempt < 50; attempt++) {
            if (toolCalls().contains(expected)) {
                return true;
            }
            Thread.sleep(100);
        }
        return false;
    }

    private void script(String name, String body) throws IOException {
        if (WINDOWS) {
            return;
        }
        Path script = Files.writeString(tools.resolve(name), "#!/bin/sh\n" + body + "\n");
        Files.setPosixFilePermissions(script, PosixFilePermissions.fromString("rwxr-xr-x"));
    }

    private void write(String relative, String content) throws IOException {
        Path file = project.resolve(relative);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }

    private static String pom(String artifact, String packaging, String extra) {
        return """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                  <modelVersion>4.0.0</modelVersion>
                  <groupId>dev.omatheusmesmo.fixture</groupId>
                  <artifactId>%s</artifactId>
                  <version>1.0.0</version>
                  <packaging>%s</packaging>
                  <properties>
                    <maven.compiler.release>17</maven.compiler.release>
                    <project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>
                  </properties>
                  %s
                </project>
                """.formatted(artifact, packaging, extra.startsWith("<build>") ? extra : managedPlugins() + extra);
    }

    private static String managedPlugins() {
        return """
                <build>
                  <pluginManagement>
                    <plugins>
                      <plugin>
                        <artifactId>maven-resources-plugin</artifactId>
                        <version>3.3.1</version>
                      </plugin>
                      <plugin>
                        <artifactId>maven-compiler-plugin</artifactId>
                        <version>3.14.1</version>
                      </plugin>
                    </plugins>
                  </pluginManagement>
                </build>
                """;
    }

    private static String dependency(String artifact) {
        if (artifact == null) {
            return "";
        }
        return """
                <dependencies>
                  <dependency>
                    <groupId>dev.omatheusmesmo.fixture</groupId>
                    <artifactId>%s</artifactId>
                    <version>1.0.0</version>
                  </dependency>
                </dependencies>
                """.formatted(artifact);
    }

    static String required(String property) {
        String value = System.getProperty(property);
        if (value == null) {
            throw new IllegalStateException("Missing system property " + property + "; run the tests through mvn verify");
        }
        return value;
    }

    record Run(int exitCode, String output, Duration elapsed) {

        List<String> pluginLines() {
            return output.lines().filter(line -> line.contains(MessageFormatter.PREFIX.strip())).toList();
        }

        /** Drops timings and the line Maven's resolver prints whenever it has any core extension to resolve. */
        List<String> stableOutput() {
            return output.lines()
                    .filter(line -> !line.contains("Total time:") && !line.contains("Finished at:"))
                    .filter(line -> !line.contains("auto-discovered prefixes"))
                    .map(line -> line.replaceAll("\\d+([.:]\\d+)? ?(ms|s|min)\\b", "<time>"))
                    .toList();
        }
    }
}
