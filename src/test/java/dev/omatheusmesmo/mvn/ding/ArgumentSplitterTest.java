package dev.omatheusmesmo.mvn.ding;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

class ArgumentSplitterTest {

    static Stream<Arguments> lines() {
        return Stream.of(
                Arguments.of("notify  --now\tplease ", List.of("notify", "--now", "please")),
                Arguments.of("sh -c 'echo \"$MVN_DING_TITLE\" | mail me'",
                        List.of("sh", "-c", "echo \"$MVN_DING_TITLE\" | mail me")),
                Arguments.of("say \"a 'quoted' word\"", List.of("say", "a 'quoted' word")),
                Arguments.of("say \"\\\"hi\\\" \\\\ \\n\"", List.of("say", "\"hi\" \\ \\n")),
                Arguments.of("C:\\tools\\notify.exe 'a\\b'", List.of("C:\\tools\\notify.exe", "a\\b")),
                Arguments.of("run --name=\"My Build\"'s end'", List.of("run", "--name=My Builds end")),
                Arguments.of("run '' \"\"", List.of("run", "", "")),
                Arguments.of("", List.of()),
                Arguments.of(" \t ", List.of()));
    }

    @ParameterizedTest
    @MethodSource("lines")
    void splitsWithoutAShell(String line, List<String> expected) {
        assertEquals(Optional.of(expected), ArgumentSplitter.split(line));
    }

    @ParameterizedTest
    @ValueSource(strings = {"say 'open", "say \"open", "say \"escaped\\\"", "it's"})
    void anUnclosedQuoteRejectsTheLine(String line) {
        assertEquals(Optional.empty(), ArgumentSplitter.split(line));
    }
}
