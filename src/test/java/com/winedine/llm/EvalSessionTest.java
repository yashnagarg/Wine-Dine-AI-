package com.winedine.llm;

import com.winedine.config.AppConfig;
import com.winedine.controller.AgentController;
import com.winedine.agent.RestaurantAgent;
import com.winedine.model.AgentResponse;
import com.winedine.model.SearchConstraints;
import java.util.List;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class EvalSessionTest {
    @TempDir Path temp;

    private AgentController controller() {
        return AgentController.create(AppConfig.fromMap(Map.of(
                AppConfig.KEY_USE_MOCK, "true",
                AppConfig.KEY_DATASET, "src/test/resources/test-restaurants.json",
                AppConfig.KEY_HISTORY, temp.resolve("history.json").toString())));
    }

    private static ByteArrayInputStream input(String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }

    private static EvalSession.StepTrace trace(boolean delivered) {
        return new EvalSession.StepTrace() {
            public boolean delivered() { return delivered; }
            public void close() { }
        };
    }

    @Test
    void preservesClarificationAndRefinementAcrossJsonLines() {
        AgentController controller = controller();
        ByteArrayOutputStream stdout = new ByteArrayOutputStream();
        ByteArrayOutputStream stderr = new ByteArrayOutputStream();
        AtomicInteger steps = new AtomicInteger();
        String lines = """
                {"id":"a","input":"beer near osgoode station","otlp":{}}
                {"id":"b","input":"skip","otlp":{}}
                {"id":"c","input":"closest please","otlp":{}}
                """;
        int status = EvalSession.run(input(lines), new PrintStream(stdout), new PrintStream(stderr),
                controller, settings -> trace(steps.incrementAndGet() != 2));
        assertEquals(0, status);
        String[] output = stdout.toString(StandardCharsets.UTF_8).split("\\R");
        assertEquals(3, output.length);
        assertEquals("a", new JSONObject(output[0]).getString("id"));
        assertFalse(new JSONObject(output[1]).getBoolean("telemetry_export_ok"));
        assertTrue(new JSONObject(output[2]).getBoolean("telemetry_export_ok"));
        assertFalse(new JSONObject(output[1]).getString("output").isBlank());
        assertEquals("DISTANCE_FIRST", controller.getConstraints().getRankingProfile().name());
        assertEquals(3, steps.get());
        assertEquals("", stderr.toString(StandardCharsets.UTF_8));
    }

    @Test
    void malformedInputAndAgentFailureStopTheSession() {
        ByteArrayOutputStream stdout = new ByteArrayOutputStream();
        ByteArrayOutputStream stderr = new ByteArrayOutputStream();
        assertEquals(1, EvalSession.run(input("invalid\n"), new PrintStream(stdout),
                new PrintStream(stderr), controller(), settings -> trace(true)));
        AgentController failing = new AgentController(null, null) {
            @Override public AgentResponse send(String text) { return AgentResponse.error("failure"); }
        };
        assertEquals(1, EvalSession.run(input("{\"id\":1,\"input\":\"hi\",\"otlp\":{}}\n"),
                new PrintStream(stdout), new PrintStream(stderr), failing, settings -> trace(true)));
        assertEquals(0, stdout.size());
    }

    @Test
    void emptyInputEndsSuccessfully() {
        assertEquals(0, EvalSession.run(input(""), new PrintStream(new ByteArrayOutputStream()),
                new PrintStream(new ByteArrayOutputStream()), controller(), settings -> trace(true)));
    }

    private static JSONObject[] outputs(ByteArrayOutputStream out) {
        return java.util.Arrays.stream(out.toString(StandardCharsets.UTF_8).strip().split("\\R"))
                .map(JSONObject::new).toArray(JSONObject[]::new);
    }

    private int runLines(String lines, AgentController controller, ByteArrayOutputStream out) {
        return EvalSession.run(input(lines), new PrintStream(out), new PrintStream(new ByteArrayOutputStream()),
                controller, settings -> trace(true));
    }

    @Test
    void unknownLocationIsAClarificationAndSessionContinues() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertEquals(0, runLines("""
                {"id":"1","input":"beer near Atlantis on friday 5-7pm under $20","otlp":{}}
                {"id":"2","input":"Osgoode Station","otlp":{}}
                """, controller(), out));
        JSONObject[] responses = outputs(out);
        assertEquals(2, responses.length);
        assertTrue(responses[0].getString("output").contains("don't know the place"));
        assertEquals("2", responses[1].getString("id"));
    }

    @Test
    void unparseableUserRequestAsksForDetailsAndContinues() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertEquals(0, runLines("""
                {"id":"1","input":"???","otlp":{}}
                {"id":"2","input":"Osgoode Station","otlp":{}}
                """, controller(), out));
        assertEquals(2, outputs(out).length);
        assertFalse(outputs(out)[0].getString("output").isBlank());
    }

    @Test
    void emptyResultsReturnNoticeAndContinue() {
        AgentController empty = new AgentController(null, null) {
            @Override public AgentResponse send(String text) {
                return AgentResponse.results(List.of(), new SearchConstraints(), "No matching places.");
            }
        };
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertEquals(0, runLines("""
                {"id":"1","input":"first","otlp":{}}
                {"id":"2","input":"second","otlp":{}}
                """, empty, out));
        assertEquals("No matching places.", outputs(out)[0].getString("output"));
        assertEquals(2, outputs(out).length);
    }

    @Test
    void modelFailureStopsTheSession() {
        MockLLMClient failing = new MockLLMClient() {
            @Override public SearchConstraints extractConstraints(String text) {
                throw new LLMException("Model unavailable");
            }
        };
        AgentController controller = new AgentController(new RestaurantAgent(failing, null), null);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertEquals(1, runLines("""
                {"id":"1","input":"beer","otlp":{}}
                {"id":"2","input":"next","otlp":{}}
                """, controller, out));
        assertEquals(0, out.size());
    }
}
