package baking;

import baking.agent.AgentMemory;
import baking.agent.BakingAgent;
import baking.controller.AgentController;
import baking.llm.LLMClient;
import baking.llm.MockLLMProvider;
import baking.service.FavouritesManager;
import baking.service.IngredientManager;
import baking.service.RecipeRepository;
import baking.service.ShoppingListGenerator;
import baking.tools.ToolManager;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class EvalMainTest {
    @TempDir Path temp;

    @Test
    void blankCommandResponseUsesSelectedRecipeDetailsInsteadOfPlaceholder() throws Exception {
        MockLLMProvider provider = new MockLLMProvider("unused");
        RecipeRepository recipes = new RecipeRepository();
        IngredientManager ingredients = new IngredientManager();
        AgentController controller = new AgentController(
                new BakingAgent(new LLMClient(provider),
                        new ToolManager(new LLMClient(provider), recipes, ingredients), new AgentMemory()),
                ingredients, recipes, new FavouritesManager(temp.resolve("favourites.json")),
                new ShoppingListGenerator(ingredients));
        var oldIn = System.in;
        var oldOut = System.out;
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try {
            System.setIn(new ByteArrayInputStream(("{\"input\":\"cookies\"}\n"
                    + "{\"input\":\"/select 1\"}\n{\"input\":\"/quit\"}\n")
                    .getBytes(StandardCharsets.UTF_8)));
            System.setOut(new PrintStream(output, true, StandardCharsets.UTF_8));
            EvalMain.run(controller);
        } finally {
            System.setIn(oldIn);
            System.setOut(oldOut);
        }

        var result = new ObjectMapper().readTree(output.toString(StandardCharsets.UTF_8).lines().toList().get(2));
        assertTrue(result.path("output").asText().contains("Classic Chocolate Chip Cookies"));
        assertTrue(result.path("output").asText().contains("Ingredients:"));
        assertFalse(result.path("output").asText().contains("Request handled."));
    }
}
