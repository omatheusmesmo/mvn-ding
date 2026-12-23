package dev.omatheusmesmo.mvn.ding;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/** What the full notification says about a run, besides the build events. */
record RunFacts(
        Optional<String> command, Optional<String> agent, Optional<String> trend, Optional<String> tests) {

    /** Least important last: facts are dropped from the end when the body has no room for them. */
    List<String> byPriority() {
        return Stream.of(trend, command, agent.map(name -> "started by " + name), tests)
                .flatMap(Optional::stream)
                .toList();
    }
}
