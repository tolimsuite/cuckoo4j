package cn.tolim.cuckoo4j.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CuckooMediaOperationsTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @TempDir
    Path temp;

    private TestMedia.FakePipeline pipeline;
    private InMemoryPlanStore planStore;
    private AtomicBoolean approved;
    private CuckooMediaOperations operations;

    @BeforeEach
    void setUp() {
        pipeline = new TestMedia.FakePipeline(TestMedia.planner(), temp.resolve("artifacts"));
        planStore = new InMemoryPlanStore();
        approved = new AtomicBoolean(true);
        operations = new CuckooMediaOperations(
                TestMedia.planner(), pipeline,
                plan -> approved.get()
                        ? CostApprovalPolicy.Decision.allow()
                        : CostApprovalPolicy.Decision.deny("Awaiting human approval"),
                ReferenceAccessPolicy.allowAll(), planStore);
    }

    @Test
    void executesTheStoredPlanByIdExactlyOnce() throws Exception {
        String planJson = operations.planImage("A silver city poster", 1, "1:1");
        String planId = JSON.readTree(planJson).path("planId").asText();

        assertTrue(planStore.get(planId).isPresent());
        String result = operations.executePlan(planId);

        assertEquals(1, pipeline.executions().size());
        assertEquals(planId, pipeline.executions().getFirst().planId());
        assertEquals(planId, JSON.readTree(result).path("planId").asText());
        assertTrue(planStore.get(planId).isEmpty());

        String repeated = operations.executePlan(planId);
        assertEquals("PLAN_NOT_FOUND", CuckooJson.errorCode(repeated));
        assertEquals(1, pipeline.executions().size());
    }

    @Test
    void approvalDecisionAppliesToTheSameStoredPlan() throws Exception {
        approved.set(false);
        String planJson = operations.planImage("A silver city poster", 1, "1:1");
        String planId = JSON.readTree(planJson).path("planId").asText();

        String denied = operations.executePlan(planId);
        assertEquals("approval-required", CuckooJson.errorCode(denied));
        assertEquals(planId, JSON.readTree(denied).path("planId").asText());
        assertTrue(planStore.get(planId).isPresent());
        assertTrue(pipeline.executions().isEmpty());

        approved.set(true);
        String result = operations.executePlan(planId);
        assertEquals(planId, JSON.readTree(result).path("planId").asText());
        assertEquals(1, pipeline.executions().size());
    }

    @Test
    void requestKeyReplaysSuccessAndRejectsArgumentDrift() {
        String first = operations.generateImage("A silver city poster", 1, "1:1", "order-42");
        String replay = operations.generateImage("A silver city poster", 1, "1:1", "order-42");

        assertEquals(first, replay);
        assertEquals(1, pipeline.executions().size());

        String conflict = operations.generateImage(
                "A different poster", 1, "1:1", "order-42");
        assertEquals("IDEMPOTENCY_CONFLICT", CuckooJson.errorCode(conflict));
        assertEquals(1, pipeline.executions().size());
    }

    @Test
    void concurrentCallersWithTheSameKeyWaitForOneProviderExecution() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        pipeline.beforeExecute(plan -> {
            entered.countDown();
            try {
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(exception);
            }
        });

        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<String> first = executor.submit(
                    () -> operations.generateImage("A poster", 1, "1:1", "concurrent-1"));
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            Future<String> second = executor.submit(
                    () -> operations.generateImage("A poster", 1, "1:1", "concurrent-1"));

            assertThrows(TimeoutException.class, () -> second.get(150, TimeUnit.MILLISECONDS));
            release.countDown();

            assertEquals(first.get(5, TimeUnit.SECONDS), second.get(5, TimeUnit.SECONDS));
            assertEquals(1, pipeline.executions().size());
        } finally {
            release.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void providerFailureIsRetainedForTheSameKey() {
        pipeline.failNextExecution();

        String first = operations.generateImage("A silver city poster", 1, "1:1", "retry-1");
        assertEquals("PROVIDER_FAILED", CuckooJson.errorCode(first));
        assertEquals(1, pipeline.executions().size());

        String replay = operations.generateImage("A silver city poster", 1, "1:1", "retry-1");
        assertEquals(first, replay);
        assertEquals(1, pipeline.executions().size());

        String newKey = operations.generateImage("A silver city poster", 1, "1:1", "retry-2");
        assertFalse(CuckooJson.isError(newKey), newKey);
        assertEquals(2, pipeline.executions().size());
    }

    @Test
    void approvalDenialReleasesTheKeyForAfterApproval() {
        approved.set(false);

        String denied = operations.generateImage("A silver city poster", 1, "1:1", "approval-1");
        assertEquals("approval-required", CuckooJson.errorCode(denied));
        assertTrue(pipeline.executions().isEmpty());

        approved.set(true);
        String result = operations.generateImage("A silver city poster", 1, "1:1", "approval-1");
        assertFalse(CuckooJson.isError(result), result);
        assertEquals(1, pipeline.executions().size());
    }

    @Test
    void summaryOmitsPromptSegmentsAndAbsolutePaths() throws Exception {
        String prompt = "SECRET_PROMPT_MUST_NOT_LEAK";
        String plan = operations.planImage(prompt, 1, "1:1");

        assertFalse(plan.contains(prompt), plan);
        assertFalse(plan.contains("\"segments\""), plan);
        assertTrue(plan.contains("\"segmentCount\":"), plan);
        assertTrue(plan.contains("\"promptCharacters\""), plan);

        String result = operations.generateImage(prompt, 1, "1:1");
        JsonNode artifact = JSON.readTree(result).path("artifacts").get(0);
        assertEquals("artifact-1.png", artifact.path("fileName").asText());
        assertEquals("file:artifact-1.png", artifact.path("location").asText());
        assertFalse(result.contains(temp.toString()), result);
        assertFalse(result.contains("\"path\""), result);
    }

    @Test
    void detailOptionRestoresPromptSegmentsAndPreservesLocalPath() throws Exception {
        String prompt = "A silver city poster with fine detail";
        String options = "{\"detail\":\"detail\"}";

        String plan = operations.planImageWithOptions(prompt, 1, "1:1", options);
        assertTrue(plan.contains(prompt), plan);
        assertTrue(plan.contains("\"segments\":["), plan);

        String assessment = operations.assessImage(prompt, 1, "1:1", options);
        assertTrue(assessment.contains(prompt), assessment);

        String result = operations.generateImageWithOptions(prompt, 1, "1:1", options);
        assertTrue(result.contains("\"path\""), result);
        assertTrue(result.contains(temp.toString()), result);
    }

    @Test
    void assessmentSummaryOmitsPromptText() {
        String prompt = "SECRET_ASSESSMENT_PROMPT";

        String summary = operations.assessImage(prompt, 1, "1:1", "{}");
        assertFalse(summary.contains(prompt), summary);
        assertTrue(summary.contains("\"promptCharacters\""), summary);
    }

    @Test
    void summaryOmitsLocalReferencePathsButDetailKeepsThem() {
        String reference = "file:///tmp/private-frame.png";

        String summary = operations.planImageWithOptions(
                "A poster from a private frame", 1, "1:1",
                "{\"references\":[{\"uri\":\"" + reference
                        + "\",\"role\":\"REFERENCE_IMAGE\"}]}");
        assertFalse(summary.contains("/tmp/private-frame.png"), summary);
        assertTrue(summary.contains("\"referenceCount\":1"), summary);

        String detail = operations.planImageWithOptions(
                "A poster from a private frame", 1, "1:1",
                "{\"detail\":\"detail\",\"references\":[{\"uri\":\""
                        + reference + "\",\"role\":\"REFERENCE_IMAGE\"}]}");
        assertTrue(detail.contains(reference), detail);
    }

    @Test
    void normalizedProviderFailureIsJsonNotAnEscapingException() {
        pipeline.failNextExecution();

        String json = operations.generateImage("A poster", 1, "1:1");
        assertEquals("PROVIDER_FAILED", CuckooJson.errorCode(json));
    }
}
