package com.winedine.llm;

import com.winedine.controller.AgentController;
import com.winedine.model.AgentResponse;
import com.winedine.model.ResponseType;
import com.winedine.ui.ResultFormatter;
import com.winedine.ui.CliApp;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;

/** A single controller handles every input in a UTF-8 JSON-lines session. */
public final class EvalSession {
    private EvalSession() { }

    interface StepTrace extends AutoCloseable {
        boolean delivered();
        @Override void close();
    }

    interface TraceFactory {
        StepTrace open(JSONObject settings);
    }

    public static int run(InputStream in, PrintStream out, PrintStream err, AgentController controller) {
        return run(in, out, err, controller, settings -> {
            EvalTrace trace = EvalTrace.fromSettings(settings);
            return new StepTrace() {
                public boolean delivered() {
                    try {
                        trace.requireDelivered();
                        return true;
                    } catch (RuntimeException e) {
                        return false;
                    }
                }
                public void close() { trace.close(); }
            };
        });
    }

    static int run(InputStream in, PrintStream out, PrintStream err,
                   AgentController controller, TraceFactory traces) {
        BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        PrintWriter writer = new PrintWriter(out, true, StandardCharsets.UTF_8);
        try {
            String line;
            while ((line = reader.readLine()) != null) {
                JSONObject request = new JSONObject(line);
                Object id = request.get("id");
                String input = request.getString("input");
                String output;
                boolean delivered;
                try (StepTrace trace = traces.open(request.getJSONObject("otlp"))) {
                    AgentResponse response = controller.send(input);
                    if (response.getType() == ResponseType.ERROR) {
                        err.println("Evaluation agent failed.");
                        return 1;
                    }
                    output = format(response);
                    delivered = trace.delivered();
                }
                writer.println(new JSONObject().put("id", id).put("output", output)
                        .put("telemetry_export_ok", delivered));
                if (writer.checkError()) {
                    return 1;
                }
            }
            return 0;
        } catch (Exception e) {
            // Exception messages may contain credentials or OTLP settings.
            err.println("Evaluation failed. Check input and agent execution.");
            return 1;
        }
    }

    private static String format(AgentResponse response) {
        if (response.getType() != ResponseType.RESULTS) {
            return response.getMessage();
        }
        StringBuilder text = new StringBuilder(CliApp.searchingLine(response.getConstraints()));
        if (!response.getMessage().isEmpty()) {
            text.append('\n').append(response.getMessage());
        }
        if (response.getResults().isEmpty()) {
            return text.append("\nNo results.").toString();
        }
        for (int i = 0; i < response.getResults().size(); i++) {
            if (text.length() > 0) text.append('\n');
            var result = response.getResults().get(i);
            text.append(ResultFormatter.line(i + 1, result));
            for (String warning : result.getWarnings()) {
                text.append("\n  ! ").append(warning);
            }
        }
        return text.toString();
    }
}
