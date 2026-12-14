package baking.agent;

import baking.llm.LLMClient;
import baking.llm.MockLLMProvider;
import baking.model.BakingRequest;
import baking.model.Ingredient;
import baking.service.IngredientManager;
import baking.service.RecipeRepository;
import baking.tools.BakingRequestTool;
import baking.tools.ToolManager;
import baking.tools.TimeRecommendationTool;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class NaturalLanguageUnderstandingTest {
    @Test
    void understandsTheSevenEverydayRequestExamples() {
        assertIntent("I need a recipe in under 45 minutes", "time-based recommendation");
        assertIntent("What can I bake in 30 minutes?", "time-based recommendation");
        assertIntent("I want to make brownies", "baking request");
        assertIntent("Find me something without eggs", "recipe search");
        assertIntent("I have flour, sugar and butter. What can I make?", "baking request");
        assertIntent("Suggest a dessert for 8 people", "baking request");
        assertIntent("I want something chocolatey", "baking request");
    }

    @Test
    void extractsConversationalTimesServingsIngredientsDietAndTaste() {
        assertEquals(45, TimeRecommendationTool.parseAvailableTime("I need a recipe in under 45 minutes"));
        assertEquals(30, TimeRecommendationTool.parseAvailableTime("What can I bake in 30 minutes?"));
        assertEquals(60, TimeRecommendationTool.parseAvailableTime("less than an hour"));
        assertEquals(30, TimeRecommendationTool.parseAvailableTime("I need something quick"));

        BakingRequestTool parser = new BakingRequestTool(new LLMClient(new MockLLMProvider("unused")));
        BakingRequest servings = parser.parseRequest("Suggest a dessert for 8 people", Map.of());
        assertEquals(8, servings.getDesiredServings());
        BakingRequest pantry = parser.parseRequest("I have flour, sugar and butter. What can I make?", Map.of());
        assertEquals(List.of("flour", "sugar", "butter"), pantry.getAvailableIngredients().stream()
                .map(Ingredient::getName).toList());
        assertEquals(List.of("egg-free"), parser.parseRequest("Find something without eggs", Map.of())
                .getDietaryRestrictions());
        assertEquals("chocolate", parser.parseRequest("I want something chocolatey", Map.of())
                .getTastePreference());
    }

    @Test
    void findsCatalogRecipesAndAppliesExtractedRequirements() {
        BakingAgent brownies = agentWithResponse("{\"intent\":\"unclear\"}");
        String brownieResults = brownies.processRequest(request("I want to make brownies"));
        assertTrue(brownieResults.contains("Brownies"), brownieResults);

        BakingAgent eggFree = agentWithResponse("{\"intent\":\"unclear\"}");
        String eggFreeResults = eggFree.processRequest(request("Find me something without eggs"));
        assertFalse(eggFree.getLastSearchResults().isEmpty(), eggFreeResults);
        assertTrue(eggFree.getLastSearchResults().stream().flatMap(recipe -> recipe.getIngredients().stream())
                .noneMatch(ingredient -> ingredient.getName().toLowerCase().matches(".*\\beggs?\\b.*")));

        BakingAgent pantry = agentWithResponse("{\"intent\":\"unclear\"}");
        String pantryResults = pantry.processRequest(request("I have flour, sugar and butter. What can I make?"));
        assertFalse(pantry.getLastSearchResults().isEmpty(), pantryResults);
        assertTrue(pantry.getLastSearchResults().getFirst().getIngredients().stream()
                .anyMatch(ingredient -> ingredient.getName().toLowerCase().contains("flour")));

        BakingAgent timed = agentWithResponse("[]");
        String timedResults = timed.processRequest(request("I need a recipe in under 45 minutes"));
        assertEquals(45, timed.getMemory().getLastBakingRequest().getAvailableTime());
        assertFalse(timed.getLastSearchResults().isEmpty(), timedResults);
        assertTrue(timed.getLastSearchResults().stream().allMatch(recipe -> recipe.getTotalTime() <= 45));

        BakingAgent dessert = agentWithResponse("{\"intent\":\"unclear\"}");
        String dessertResults = dessert.processRequest(request("Suggest a dessert for 8 people"));
        assertEquals(8, dessert.getMemory().getLastBakingRequest().getDesiredServings());
        assertTrue(dessertResults.contains("Matching recipes"), dessertResults);

        BakingAgent chocolate = agentWithResponse("{\"intent\":\"unclear\"}");
        String chocolateResults = chocolate.processRequest(request("I want something chocolatey"));
        assertFalse(chocolate.getLastSearchResults().isEmpty(), chocolateResults);
        assertTrue(chocolate.getLastSearchResults().stream().anyMatch(recipe ->
                recipe.getName().toLowerCase().contains("chocolate")
                        || recipe.getDescription().toLowerCase().contains("chocolate")));
    }

    private static void assertIntent(String text, String expected) {
        MockLLMProvider provider = new MockLLMProvider("{\"intent\":\"unclear\"}");
        BakingAgent agent = agent(provider);
        assertEquals(expected, agent.analyzeIntent(text), text);
    }

    private static BakingAgent agentWithResponse(String response) {
        return agent(new MockLLMProvider(response));
    }

    private static BakingAgent agent(MockLLMProvider provider) {
        LLMClient client = new LLMClient(provider);
        return new BakingAgent(client,
                new ToolManager(client, new RecipeRepository(), new IngredientManager()), new AgentMemory());
    }

    private static BakingRequest request(String text) {
        return new BakingRequest(text, 0, 0, List.of(), List.of(), "");
    }
}
