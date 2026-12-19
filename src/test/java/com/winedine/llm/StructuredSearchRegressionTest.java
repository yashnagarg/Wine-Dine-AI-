package com.winedine.llm;

import com.google.gson.Gson;
import com.winedine.agent.RestaurantAgent;
import com.winedine.data.ConstraintsJson;
import com.winedine.data.CuratedProviderFactory;
import com.winedine.model.ResponseType;
import com.winedine.model.SearchConstraints;
import com.winedine.service.RecommendationService;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class StructuredSearchRegressionTest {
    private static final String MODEL_JSON = """
            {"inScope":true,"happyHourRequired":true,"location":"Osgoode Station",
             "day":"FRIDAY","startTime":"17:00","endTime":"19:00","maxBudgetPerPerson":15,
             "foodPreferences":["wings"],"drinkPreferences":["beer"],"rankingProfile":"BUDGET_FIRST"}
            """;
    private static final String REQUEST =
            "Find cheap beer and wings near Osgoode Station on Friday between 5pm and 7pm for under $15 per person.";

    private OpenAILLMClient client() {
        return new OpenAILLMClient("test", body -> new Gson().toJson(Map.of("choices",
                List.of(Map.of("message", Map.of("content", MODEL_JSON))))), Clock.systemUTC());
    }

    private void assertSameConstraints(SearchConstraints expected, SearchConstraints actual) {
        Gson gson = new Gson();
        assertEquals(gson.toJson(ConstraintsJson.from(expected)), gson.toJson(ConstraintsJson.from(actual)));
        assertEquals(expected.isHappyHourRequired(), actual.isHappyHourRequired());
    }

    @Test
    void plainTextPreservesAllModelConstraints() {
        SearchConstraints expected = ConstraintsJson.parse(MODEL_JSON).toConstraints();
        SearchConstraints actual = client().extractConstraints(REQUEST);
        assertTrue(actual.isHappyHourRequired());
        assertSameConstraints(expected, actual);
    }

    @Test
    void happyHourSearchExcludesVenuesWithoutFridayDeals() {
        var service = new RecommendationService(new CuratedProviderFactory(
                Path.of("src/test/resources/test-restaurants.json")));
        var agent = new RestaurantAgent(client(), service);
        var response = agent.handleRequest(REQUEST);
        assertEquals(ResponseType.RESULTS, response.getType());
        assertTrue(agent.getConstraints().isHappyHourRequired());
        assertFalse(response.getResults().isEmpty());
        assertTrue(response.getResults().stream().allMatch(r -> r.getHappyHourDeal() != null));
        assertTrue(response.getResults().stream()
                .noneMatch(r -> r.getRestaurant().getName().equals("The Jason George")));
    }

    @Test
    void structuredInputOverridesOnlyExplicitFields() {
        SearchConstraints expected = ConstraintsJson.parse(MODEL_JSON).toConstraints();
        expected.setMaxBudgetPerPerson(10.0);
        SearchConstraints actual = client().extractConstraints(
                "Find happy hours with these details: {\"budget\":10,\"unknown\":false}");
        assertSameConstraints(expected, actual);
        assertTrue(actual.isHappyHourRequired());
    }
}
