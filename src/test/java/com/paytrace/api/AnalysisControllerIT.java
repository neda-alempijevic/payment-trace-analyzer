package com.paytrace.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.paytrace.domain.Component;
import com.paytrace.domain.FindingCode;
import com.paytrace.simulate.Scenario;
import com.paytrace.simulate.ScenarioGenerator;
import com.paytrace.simulate.SimulationResult;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

import static org.hamcrest.Matchers.greaterThan;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class AnalysisControllerIT {

    private static final Pattern FULL_PAN = Pattern.compile("(?<!\\d)(?:\\d[ -]?){13,19}(?!\\d)");
    /** Stan plus transmission time is 6 digits, a dash, and 10 digits, which the PAN scan also matches. */
    private static final Pattern CORRELATION_KEY = Pattern.compile("ATM\\d{5}-\\d{6}-\\d{10}");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void demoSeed42ReadsFiltersAndRejectsUnknownId() throws Exception {
        MvcResult demo = mockMvc.perform(post("/api/demo").param("seed", "42"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.source").value("SIMULATION"))
                .andExpect(jsonPath("$.seed").value(42))
                .andExpect(jsonPath("$.linesRejected").value(0))
                .andExpect(jsonPath("$.totalTransactions").value(9))
                .andExpect(jsonPath("$.failedTransactions").value(4))
                .andExpect(jsonPath("$.transactions.length()").value(9))
                .andReturn();
        String demoBody = demo.getResponse().getContentAsString();
        assertNoFullPan(demoBody);
        JsonNode demoJson = objectMapper.readTree(demoBody);
        assertRootCauses(demoJson);

        String runId = demoJson.get("runId").asText();
        MvcResult loaded = mockMvc.perform(get("/api/analyses/{id}", runId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.runId").value(runId))
                .andExpect(jsonPath("$.transactions.length()").value(9))
                .andReturn();
        assertRootCauses(objectMapper.readTree(loaded.getResponse().getContentAsString()));

        String failedKey = firstKey(demoJson, "FAILED");
        MvcResult detail = mockMvc.perform(get("/api/analyses/{id}/transactions/{key}", runId, failedKey))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.key").value(failedKey))
                .andExpect(jsonPath("$.outcome").value("FAILED"))
                .andExpect(jsonPath("$.timeline[0].file").isNotEmpty())
                .andExpect(jsonPath("$.timeline[0].lineNumber").isNumber())
                .andExpect(jsonPath("$.hopLatencies").isArray())
                .andExpect(jsonPath("$.findings[0].evidence[0].file").isNotEmpty())
                .andExpect(jsonPath("$.findings[0].evidence[0].lineNumber").isNumber())
                .andExpect(jsonPath("$.findings[0].evidence[0].fields.comp").isNotEmpty())
                .andReturn();
        assertNoFullPan(detail.getResponse().getContentAsString());

        mockMvc.perform(get("/api/analyses/{id}", runId).param("outcome", "FAILED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalTransactions").value(9))
                .andExpect(jsonPath("$.transactions.length()").value(3))
                .andExpect(jsonPath("$.transactions[0].outcome").value("FAILED"))
                .andExpect(jsonPath("$.transactions[1].outcome").value("FAILED"))
                .andExpect(jsonPath("$.transactions[2].outcome").value("FAILED"));

        mockMvc.perform(get("/api/analyses/{id}", runId).param("severity", "CRITICAL"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transactions.length()").value(1))
                .andExpect(jsonPath("$.transactions[0].rootCause").value("PROCESSED_AFTER_REVERSAL"))
                .andExpect(jsonPath("$.transactions[0].severity").value("CRITICAL"));

        mockMvc.perform(get("/api/analyses/{id}", UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.title").value("Not found"));

        mockMvc.perform(get("/api/analyses/{id}/transactions/{key}", runId, "ATM00000-000000-0000000000"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void demoWithNoiseKeepsTheSeedAndRejectsGarbage() throws Exception {
        mockMvc.perform(post("/api/demo").param("seed", "42").param("noise", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.source").value("SIMULATION"))
                .andExpect(jsonPath("$.seed").value(42))
                .andExpect(jsonPath("$.linesRejected").value(greaterThan(0)))
                .andExpect(jsonPath("$.totalTransactions").value(greaterThan(0)));
    }

    @Test
    void uploadOfSamplesHasTheSameRootCauses() throws Exception {
        MockMultipartHttpServletRequestBuilder request = multipart("/api/analyses");
        for (Component component : Component.values()) {
            String name = component.name() + ".log";
            byte[] bytes = Files.readAllBytes(Path.of("samples", name));
            request.file(new MockMultipartFile("files", name, "text/plain", bytes));
        }
        MvcResult created = mockMvc.perform(request)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalTransactions").value(9))
                .andExpect(jsonPath("$.failedTransactions").value(4))
                .andReturn();
        String runId = objectMapper.readTree(created.getResponse().getContentAsString()).get("runId").asText();

        MvcResult loaded = mockMvc.perform(get("/api/analyses/{id}", runId))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode body = objectMapper.readTree(loaded.getResponse().getContentAsString());
        assertEquals("UPLOAD", body.get("source").asText());
        assertTrue(body.get("seed").isNull());
        assertRootCauses(body);
        assertNoFullPan(loaded.getResponse().getContentAsString());
    }

    @Test
    void rejectsEmptyUploadUnknownScenarioAndBadBody() throws Exception {
        mockMvc.perform(post("/api/simulations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.title").value("Bad request"));

        mockMvc.perform(post("/api/simulations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"seed\":42,\"scenarios\":[\"NOT_A_SCENARIO\"]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Unknown scenario: NOT_A_SCENARIO"));

        mockMvc.perform(post("/api/analyses")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("simulationId is required"));

        mockMvc.perform(multipart("/api/analyses"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Upload is empty"));

        mockMvc.perform(post("/api/analyses")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"simulationId\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    private static void assertRootCauses(JsonNode body) {
        Map<String, String> expected = expectedRootCauses();
        JsonNode transactions = body.get("transactions");
        assertEquals(expected.size(), transactions.size());
        int failed = 0;
        for (JsonNode transaction : transactions) {
            String key = transaction.get("key").asText();
            assertEquals(expected.remove(key), transaction.get("rootCause").asText(), key);
            String diagnosis = transaction.get("diagnosis").asText();
            assertFalse(diagnosis.isBlank(), key);
            assertTrue(diagnosis.contains(key), diagnosis);
            String outcome = transaction.get("outcome").asText();
            if ("FAILED".equals(outcome) || "INCONSISTENT".equals(outcome)) {
                failed++;
            }
        }
        assertTrue(expected.isEmpty());
        assertEquals(4, failed);
        assertEquals(failed, body.get("failedTransactions").asInt());
    }

    /**
     * The duplicate scenario owns two keys. The earlier approval is clean;
     * the later one is the suspected duplicate. Insertion order follows
     * the generator, which records the earlier key first.
     */
    private static Map<String, String> expectedRootCauses() {
        SimulationResult result = new ScenarioGenerator().generate(EnumSet.allOf(Scenario.class), 42);
        Map<String, String> expected = new LinkedHashMap<>();
        List<String> duplicates = new ArrayList<>();
        for (Map.Entry<String, Scenario> entry : result.expectedByCorrelationKey().entrySet()) {
            if (entry.getValue() == Scenario.DUPLICATE_TRANSACTION) {
                duplicates.add(entry.getKey());
            } else {
                expected.put(entry.getKey(), entry.getValue().expectedRootCause());
            }
        }
        assertEquals(2, duplicates.size());
        expected.put(duplicates.get(0), FindingCode.NONE.name());
        expected.put(duplicates.get(1), FindingCode.SUSPECTED_DUPLICATE.name());
        return expected;
    }

    private static void assertNoFullPan(String body) {
        String scanned = CORRELATION_KEY.matcher(body).replaceAll("KEY");
        assertFalse(FULL_PAN.matcher(scanned).find(), body);
    }

    private static String firstKey(JsonNode body, String outcome) {
        for (JsonNode transaction : body.get("transactions")) {
            if (outcome.equals(transaction.get("outcome").asText())) {
                return transaction.get("key").asText();
            }
        }
        throw new AssertionError("no transaction with outcome " + outcome);
    }
}
