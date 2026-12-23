package dev.omatheusmesmo.mvn.ding;

import javax.inject.Inject;
import javax.inject.Named;
import javax.inject.Singleton;

import org.apache.maven.eventspy.AbstractEventSpy;
import org.apache.maven.execution.MavenExecutionResult;

/**
 * Covers builds whose project graph cannot be read: Maven then returns without any session end callback, but still
 * hands the final result to event spies.
 */
@Named
@Singleton
public class DingEventSpy extends AbstractEventSpy {

    private final DingLifecycleParticipant participant;

    @Inject
    public DingEventSpy(DingLifecycleParticipant participant) {
        this.participant = participant;
    }

    @Override
    public void onEvent(Object event) {
        if (event instanceof MavenExecutionResult result) {
            Throwable[] causes = result.getExceptions().toArray(Throwable[]::new);
            participant.finish(result.hasExceptions(), causes);
        }
    }
}
