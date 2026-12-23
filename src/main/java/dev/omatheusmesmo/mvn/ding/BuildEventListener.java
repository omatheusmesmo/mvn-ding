package dev.omatheusmesmo.mvn.ding;

import java.util.Arrays;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import org.apache.maven.execution.AbstractExecutionListener;
import org.apache.maven.execution.ExecutionEvent;
import org.apache.maven.execution.ExecutionListener;
import org.apache.maven.execution.MavenExecutionResult;
import org.apache.maven.plugin.MojoExecution;
import org.apache.maven.project.MavenProject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Chains in front of Maven's own listener. Every callback is forwarded first, so Maven's output is preserved, and
 * recording only touches memory. The same class serves Maven 3 and the Maven 4 compatibility layer.
 */
public final class BuildEventListener implements ExecutionListener {

    private static final Logger LOGGER = LoggerFactory.getLogger(BuildEventListener.class);
    private static final Set<String> TEST_PLUGINS = Set.of("maven-surefire-plugin", "maven-failsafe-plugin");

    private static final String STANDALONE_PROJECT = "standalone-pom";

    private final ExecutionListener delegate;
    private final EventAggregator aggregator;
    private final Consumer<BuildSummary> onSessionEnd;
    private final AtomicBoolean ended = new AtomicBoolean();

    public BuildEventListener(
            ExecutionListener delegate, EventAggregator aggregator, Consumer<BuildSummary> onSessionEnd) {
        this.delegate = delegate == null ? new AbstractExecutionListener() : delegate;
        this.aggregator = aggregator;
        this.onSessionEnd = onSessionEnd;
    }

    @Override
    public void projectDiscoveryStarted(ExecutionEvent event) {
        delegate.projectDiscoveryStarted(event);
    }

    @Override
    public void sessionStarted(ExecutionEvent event) {
        delegate.sessionStarted(event);
        safely(() -> aggregator.reactorSize(event.getSession().getProjects().size()));
        safely(() -> nameProject(event.getSession().getTopLevelProject()));
    }

    @Override
    public void sessionEnded(ExecutionEvent event) {
        delegate.sessionEnded(event);
        safely(() -> {
            MavenExecutionResult result = event.getSession().getResult();
            complete(result.hasExceptions(), result.getExceptions().toArray(Throwable[]::new));
        });
    }

    @Override
    public void projectSkipped(ExecutionEvent event) {
        delegate.projectSkipped(event);
        safely(() -> aggregator.moduleSkipped(key(event.getProject())));
    }

    @Override
    public void projectStarted(ExecutionEvent event) {
        delegate.projectStarted(event);
        safely(() -> aggregator.moduleStarted(key(event.getProject())));
    }

    @Override
    public void projectSucceeded(ExecutionEvent event) {
        delegate.projectSucceeded(event);
        safely(() -> aggregator.moduleSucceeded(key(event.getProject()), event.getProject().getArtifactId()));
    }

    @Override
    public void projectFailed(ExecutionEvent event) {
        delegate.projectFailed(event);
        safely(() -> aggregator.moduleFailed(
                key(event.getProject()),
                event.getProject().getArtifactId(),
                FailureCause.of(event.getException())));
    }

    @Override
    public void forkStarted(ExecutionEvent event) {
        delegate.forkStarted(event);
    }

    @Override
    public void forkSucceeded(ExecutionEvent event) {
        delegate.forkSucceeded(event);
    }

    @Override
    public void forkFailed(ExecutionEvent event) {
        delegate.forkFailed(event);
    }

    @Override
    public void mojoSkipped(ExecutionEvent event) {
        delegate.mojoSkipped(event);
    }

    @Override
    public void mojoStarted(ExecutionEvent event) {
        delegate.mojoStarted(event);
        safely(() -> aggregator.mojoStarted(execution(event.getProject(), event.getMojoExecution())));
    }

    @Override
    public void mojoSucceeded(ExecutionEvent event) {
        delegate.mojoSucceeded(event);
        safely(() -> recordMojo(event, false));
    }

    @Override
    public void mojoFailed(ExecutionEvent event) {
        delegate.mojoFailed(event);
        safely(() -> recordMojo(event, true));
    }

    @Override
    public void forkedProjectStarted(ExecutionEvent event) {
        delegate.forkedProjectStarted(event);
    }

    @Override
    public void forkedProjectSucceeded(ExecutionEvent event) {
        delegate.forkedProjectSucceeded(event);
    }

    @Override
    public void forkedProjectFailed(ExecutionEvent event) {
        delegate.forkedProjectFailed(event);
    }

    /** Publishes the summary once, whichever of the session end signals arrives first. */
    public void complete(boolean sessionFailed, Throwable... causes) {
        if (ended.compareAndSet(false, true)) {
            Optional<String> cause = Arrays.stream(causes).findFirst().flatMap(FailureCause::of);
            onSessionEnd.accept(aggregator.summarize(sessionFailed, cause));
        }
    }

    /** Goals run without a POM get Maven's placeholder project, whose name says nothing about the build. */
    private void nameProject(MavenProject project) {
        if (project != null && !STANDALONE_PROJECT.equals(project.getArtifactId())) {
            aggregator.project(project.getArtifactId());
        }
    }

    private void recordMojo(ExecutionEvent event, boolean failed) {
        MavenProject project = event.getProject();
        MojoExecution mojo = event.getMojoExecution();
        boolean test = TEST_PLUGINS.contains(mojo.getArtifactId());
        aggregator.mojoFinished(
                key(project),
                execution(project, mojo),
                label(mojo),
                test,
                failed,
                failed ? FailureCause.of(event.getException()) : Optional.empty());
        if (test && project.getBuild() != null && project.getBuild().getDirectory() != null) {
            aggregator.testsRan(project.getBuild().getDirectory());
        }
    }

    private static String label(MojoExecution mojo) {
        return shortName(mojo.getArtifactId()) + ":" + mojo.getGoal();
    }

    static String shortName(String pluginArtifactId) {
        return pluginArtifactId.replaceAll("^maven-|-maven-plugin$|-plugin$", "");
    }

    private static String execution(MavenProject project, MojoExecution mojo) {
        return String.join(
                ":",
                key(project),
                mojo.getGroupId(),
                mojo.getArtifactId(),
                mojo.getGoal(),
                mojo.getExecutionId());
    }

    private static String key(MavenProject project) {
        return project.getGroupId() + ":" + project.getArtifactId();
    }

    private static void safely(Runnable recording) {
        try {
            recording.run();
        } catch (RuntimeException e) {
            LOGGER.debug("Unable to record a build event", e);
        }
    }
}
