package dev.omatheusmesmo.mvn.ding;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * All waits share one budget that starts when the runner is created, so a chain of commands cannot take longer than it.
 * A query is optional information, so it may only use half of what is left and the command after it keeps the rest.
 */
public final class ProcessCommandRunner implements CommandRunner {

    private static final Logger LOGGER = LoggerFactory.getLogger(ProcessCommandRunner.class);

    private final long deadline;

    public ProcessCommandRunner(Duration budget) {
        this.deadline = System.nanoTime() + budget.toNanos();
    }

    @Override
    public CommandResult run(List<String> command) {
        try {
            return await(start(builder(command, Map.of())), remainingNanos());
        } catch (IOException e) {
            LOGGER.debug("Unable to start {}", command.get(0), e);
            return CommandResult.MISSING;
        }
    }

    @Override
    public Optional<String> query(List<String> command) {
        try {
            Process process = start(builder(command, Map.of()).redirectOutput(ProcessBuilder.Redirect.PIPE));
            if (await(process, remainingNanos() / 2) != CommandResult.SUCCEEDED) {
                return Optional.empty();
            }
            return Optional.of(new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            LOGGER.debug("Unable to query {}", command.get(0), e);
            return Optional.empty();
        }
    }

    private long remainingNanos() {
        return Math.max(0, deadline - System.nanoTime());
    }

    private CommandResult await(Process process, long nanos) {
        try {
            if (!process.waitFor(nanos, TimeUnit.NANOSECONDS)) {
                process.destroyForcibly();
                return CommandResult.TIMED_OUT;
            }
        } catch (InterruptedException e) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
            return CommandResult.FAILED;
        }
        return process.exitValue() == 0 ? CommandResult.SUCCEEDED : CommandResult.FAILED;
    }

    @Override
    public boolean launch(List<String> command, Map<String, String> environment) {
        try {
            start(builder(command, environment));
            return true;
        } catch (IOException e) {
            LOGGER.debug("Unable to start {}", command.get(0), e);
            return false;
        }
    }

    private static ProcessBuilder builder(List<String> command, Map<String, String> environment) {
        ProcessBuilder builder = new ProcessBuilder(command)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD);
        builder.environment().putAll(environment);
        return builder;
    }

    private static Process start(ProcessBuilder builder) throws IOException {
        Process process = builder.start();
        process.getOutputStream().close();
        return process;
    }
}
