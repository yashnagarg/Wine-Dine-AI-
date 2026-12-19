package com.winedine;

import com.winedine.config.AppConfig;
import com.winedine.controller.AgentController;
import com.winedine.data.DataLoadException;
import com.winedine.ui.CliApp;
import com.winedine.llm.EvalSession;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Standalone command-line launcher, for example
 * {@code java -jar Agent.jar -LLMAPI -input task.txt}. Run with {@code -help} for the options.
 */
public final class Main {
    private Main() { }

    public static void main(String[] args) throws IOException {
        System.exit(run(args, System.in, System.out, System.err));
    }

    /** Runs the CLI and returns the exit code (0 ok, 1 could not start, 2 bad options). */
    static int run(String[] args, java.io.InputStream stdin, PrintStream stdout, PrintStream stderr) throws IOException {
        return run(args, stdin, stdout, stderr,
                eval -> eval ? AppConfig.load(null) : AppConfig.load());
    }

    static int run(String[] args, java.io.InputStream stdin, PrintStream stdout, PrintStream stderr,
                   java.util.function.Function<Boolean, AppConfig> configLoader) throws IOException {
        CliOptions options;
        try {
            options = CliOptions.parse(args);
        } catch (IllegalArgumentException e) {
            stderr.println("Error: " + e.getMessage());
            stderr.println("Run with -help for the options.");
            return 2;
        }
        if (options.isHelp()) {
            stdout.println(CliOptions.USAGE);
            return 0;
        }
        if (options.isEvalSession()) {
            // SDK and exporter diagnostics must never reach the JSON-lines stream.
            java.util.logging.LogManager.getLogManager().reset();
            java.util.logging.Logger.getLogger("").setLevel(java.util.logging.Level.OFF);
        }
        AppConfig config = configLoader.apply(options.isEvalSession()).withOverrides(options.getOverrides());
        if (options.isEvalSession()) {
            if (!config.hasApiKey() && !config.isUseMockLlm()) {
                stderr.println("Evaluation requires LLM_API_KEY or OPENAI_API_KEY, or explicit mock mode.");
                return 1;
            }
            try {
                return EvalSession.run(stdin, stdout, stderr, AgentController.create(config));
            } catch (RuntimeException e) {
                stderr.println("Evaluation could not start.");
                return 1;
            }
        }
        if (options.isUseApi() && !config.hasApiKey()) {
            stderr.println("Error: -LLMAPI needs LLM_API_KEY or OPENAI_API_KEY in the environment.");
            return 2;
        }
        BufferedReader reader;
        boolean batch = options.getInput() != null;
        if (batch) {
            Path file = Path.of(options.getInput());
            if (!Files.isRegularFile(file)) {
                stderr.println("Error: input file not found: " + file);
                return 2;
            }
            reader = Files.newBufferedReader(file, StandardCharsets.UTF_8);
        } else {
            reader = new BufferedReader(new InputStreamReader(stdin, StandardCharsets.UTF_8));
        }
        PrintStream out = stdout;
        if (options.getOutput() != null) {
            out = new PrintStream(Files.newOutputStream(Path.of(options.getOutput())), true, StandardCharsets.UTF_8);
        }
        try {
            AgentController controller = AgentController.create(config);
            new CliApp(controller, reader, out, batch).run();
            return 0;
        } catch (DataLoadException e) {
            stderr.println("Could not start: " + e.getMessage());
            return 1;
        } finally {
            reader.close();
            if (out != stdout) {
                out.close();
            }
        }
    }
}
