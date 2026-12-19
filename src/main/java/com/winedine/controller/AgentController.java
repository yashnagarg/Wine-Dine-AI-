package com.winedine.controller;

import com.winedine.agent.RestaurantAgent;
import com.winedine.config.AppConfig;
import com.winedine.data.CuratedProviderFactory;
import com.winedine.data.ProviderFactory;
import com.winedine.llm.LLMClient;
import com.winedine.llm.MockLLMClient;
import com.winedine.llm.OpenAILLMClient;
import com.winedine.llm.UserMessageText;
import com.winedine.llm.UnsupportedRequestException;
import com.winedine.model.AgentResponse;
import com.winedine.model.ResponseType;
import com.winedine.model.SearchConstraints;
import com.winedine.model.SearchHistory;
import com.winedine.model.SearchResult;
import com.winedine.service.HistoryService;
import com.winedine.service.RecommendationService;

import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Facade and MVC controller: the single entry point used by both the CLI and the GUI.
 * It hides the agent, recommendation service and history service behind a few methods.
 */
public class AgentController {
    private static final Pattern EXPLAIN_VERB = Pattern.compile("\\b(?:why|explain)\\b");
    private static final Pattern EXPLAIN_SUBJECT = Pattern.compile(
            "\\b(?:top|first|best|chosen|picked|pick|recommended|recommend|venue|result|one)\\b|#[0-9]+");
    private static final Pattern NEW_SEARCH = Pattern.compile("\\b(?:find|search|show\\s+me)\\b");
    private static final Pattern RESULT_NUMBER = Pattern.compile(
            "(?:#\\s*|\\b(?:venue|result|place)\\s+(?:number\\s+)?)([0-9]+)\\b");
    private final RestaurantAgent agent;
    private final HistoryService history;
    private String originalQuery = "";

    public AgentController(RestaurantAgent agent, HistoryService history) {
        this.agent = agent;
        this.history = history;
    }

    /** Builds the whole application from the configuration (the only place where the parts are wired). */
    public static AgentController create(AppConfig config) {
        ProviderFactory factory = new CuratedProviderFactory(Path.of(config.getDatasetPath()));
        RecommendationService service = new RecommendationService(factory);
        LLMClient llm = (config.isUseMockLlm() || !config.hasApiKey())
                ? new MockLLMClient()
                : new OpenAILLMClient(config.getLlmApiKey(), config.getLlmModel());
        RestaurantAgent agent = new RestaurantAgent(llm, service);
        HistoryService history = new HistoryService(Path.of(config.getHistoryPath()), service.getProvider(),
                Clock.systemDefaultZone());
        return new AgentController(agent, history);
    }

    /**
     * Handles any message from the user: a new request, an answer to a clarification question,
     * or a refinement of the current results.
     */
    public AgentResponse send(String text) {
        try {
            text = UserMessageText.forIntent(text);
            UserMessageText.rejectInstructionRequests(text);
        } catch (UnsupportedRequestException e) {
            return AgentResponse.clarification(e.getMessage(), agent.getConstraints());
        }
        String normalized = UserMessageText.withoutStructuredData(text).toLowerCase(Locale.ROOT).trim();
        if (EXPLAIN_VERB.matcher(normalized).find() && EXPLAIN_SUBJECT.matcher(normalized).find()
                && !NEW_SEARCH.matcher(normalized).find()) {
            if (agent.getResults().isEmpty()) {
                return AgentResponse.clarification(
                        "I haven't recommended anything yet. Tell me where, when and your budget and I'll search.",
                        agent.getConstraints());
            }
            // The first result is index 0 in the list and number 1 in the public explain API.
            int index = 1;
            var number = RESULT_NUMBER.matcher(normalized);
            if (number.find()) {
                try {
                    index = Integer.parseInt(number.group(1));
                } catch (NumberFormatException e) {
                    index = 0;
                }
            } else if (normalized.matches("(?s).*\\bsecond\\b.*")) index = 2;
            else if (normalized.matches("(?s).*\\bthird\\b.*")) index = 3;
            return AgentResponse.clarification(explain(index), agent.getConstraints());
        }
        AgentResponse response;
        if (agent.isAwaitingClarification()) {
            response = agent.answerClarification(text);
        } else if (!agent.getResults().isEmpty()) {
            response = agent.refine(text);
        } else {
            originalQuery = text;
            response = agent.handleRequest(text);
        }
        saveIfResults(response);
        return response;
    }

    /** Forgets the current search so the next message starts a new one. */
    public void newSearch() {
        agent.reset();
        originalQuery = "";
    }

    public List<SearchResult> getResults() { return agent.getResults(); }

    public SearchConstraints getConstraints() { return agent.getConstraints(); }

    public boolean isAwaitingClarification() { return agent.isAwaitingClarification(); }

    public String describeLlm() { return agent.describeLlm(); }

    /** Result number {@code index} (1-based) or null. */
    public SearchResult getResult(int index) {
        List<SearchResult> results = agent.getResults();
        return index >= 1 && index <= results.size() ? results.get(index - 1) : null;
    }

    public String explain(int index) {
        SearchResult r = getResult(index);
        return r == null ? "There is no result number " + index + "." : agent.explain(r);
    }

    public List<SearchHistory> getHistory() { return history.getAll(); }

    public boolean isOutdated(SearchHistory entry) { return history.isOutdated(entry); }

    /** Opens saved search number {@code index} (1-based, newest first) so it can be refined or refreshed. */
    public SearchHistory reopen(int index) {
        List<SearchHistory> all = history.getAll();
        if (index < 1 || index > all.size()) {
            return null;
        }
        SearchHistory entry = all.get(index - 1);
        agent.restore(entry.getConstraints(), entry.getResults());
        originalQuery = entry.getOriginalQuery();
        return entry;
    }

    /** Runs the current search again against the current data (F11). */
    public AgentResponse refresh() {
        AgentResponse response = agent.rerun();
        saveIfResults(response);
        return response;
    }

    private void saveIfResults(AgentResponse response) {
        if (response.getType() == ResponseType.RESULTS && !response.getResults().isEmpty()) {
            history.save(new SearchHistory(originalQuery, response.getConstraints(), response.getResults(),
                    LocalDateTime.now(history.getClock())));
        }
    }
}
