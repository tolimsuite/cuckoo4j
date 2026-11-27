package cn.tolim.cuckoo4j.spring;

import cn.tolim.cuckoo4j.contract.capability.AspectRatio;
import cn.tolim.cuckoo4j.contract.capability.CostProfile;
import cn.tolim.cuckoo4j.contract.capability.DurationRange;
import cn.tolim.cuckoo4j.contract.capability.ModelCapabilities;
import cn.tolim.cuckoo4j.contract.capability.Resolution;
import cn.tolim.cuckoo4j.contract.capability.VideoCapability;
import cn.tolim.cuckoo4j.contract.pipeline.CostLedger;
import cn.tolim.cuckoo4j.contract.pipeline.GenerationPipeline;
import cn.tolim.cuckoo4j.contract.intent.VideoFormat;
import cn.tolim.cuckoo4j.contract.intent.VideoIntent;
import cn.tolim.cuckoo4j.contract.provider.MediaProvider;
import cn.tolim.cuckoo4j.contract.plan.GenerationPlan;
import cn.tolim.cuckoo4j.core.Cuckoo4j;
import cn.tolim.cuckoo4j.core.cost.InMemoryCostLedger;
import cn.tolim.cuckoo4j.core.pipeline.DefaultMediaPipeline;
import cn.tolim.cuckoo4j.core.pipeline.InMemoryPipelineExecutionTracker;
import cn.tolim.cuckoo4j.core.pipeline.MediaPostProcessors;
import cn.tolim.cuckoo4j.core.planning.DefaultPlanningEngine;
import cn.tolim.cuckoo4j.core.registry.DefaultProviderRegistry;
import cn.tolim.cuckoo4j.langchain4j.CostApprovalPolicy;
import cn.tolim.cuckoo4j.langchain4j.CuckooAssistant;
import cn.tolim.cuckoo4j.langchain4j.CuckooMediaTools;
import cn.tolim.cuckoo4j.media.FfmpegCommandExecutor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.guardrail.InputGuardrail;
import dev.langchain4j.guardrail.InputGuardrailRequest;
import dev.langchain4j.guardrail.InputGuardrailResult;
import dev.langchain4j.memory.ChatMemory;
import dev.langchain4j.memory.chat.MessageWindowChatMemory;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Cuckoo4jAutoConfigurationTest {

    @TempDir
    Path temp;

    @Test
    void createsPlanningAndPipelineBeansWithoutProviders() {
        contextRunner()
                .run(context -> {
                    assertTrue(context.getBean(DefaultProviderRegistry.class).all().isEmpty());
                    assertTrue(context.getBean(DefaultPlanningEngine.class) != null);
                    assertTrue(context.getBean(CostLedger.class) instanceof InMemoryCostLedger);
                    assertTrue(context.getBean(DefaultMediaPipeline.class) != null);
                    assertTrue(context.getBean(Cuckoo4j.class) != null);
                    assertTrue(context.getBean(GenerationPipeline.class) instanceof Cuckoo4j);
                    assertTrue(context.getBean(FfmpegCommandExecutor.class) != null);
                    assertTrue(context.getBean(MediaPostProcessors.class).video().isPresent());
                    assertTrue(context.getBean(MediaPostProcessors.class).audio().isPresent());
                    assertTrue(context.getBean(MediaPostProcessors.class).image().isPresent());
                    assertTrue(context.getBean(CuckooMediaTools.class) != null);
                });
    }

    @Test
    void ffmpegCanBeDisabledWhileImageProcessingRemainsAvailable() {
        contextRunner()
                .withPropertyValues("cuckoo4j.media.enabled=false")
                .run(context -> {
                    assertTrue(context.getBeansOfType(FfmpegCommandExecutor.class).isEmpty());
                    assertTrue(context.getBean(MediaPostProcessors.class).video().isEmpty());
                    assertTrue(context.getBean(MediaPostProcessors.class).audio().isEmpty());
                    assertTrue(context.getBean(MediaPostProcessors.class).image().isPresent());
                });
    }

    @Test
    void allMediaProcessorsCanBeDisabledIndependently() {
        contextRunner()
                .withPropertyValues(
                        "cuckoo4j.media.enabled=false",
                        "cuckoo4j.media.image-enabled=false")
                .run(context -> {
                    assertTrue(context.getBeansOfType(FfmpegCommandExecutor.class).isEmpty());
                    assertTrue(context.getBean(MediaPostProcessors.class).video().isEmpty());
                    assertTrue(context.getBean(MediaPostProcessors.class).audio().isEmpty());
                    assertTrue(context.getBean(MediaPostProcessors.class).image().isEmpty());
                });
    }

    @Test
    void customMediaProviderParticipatesInPlanning() {
        contextRunner()
                .withUserConfiguration(CustomProviderConfiguration.class)
                .run(context -> {
                    DefaultProviderRegistry registry = context.getBean(DefaultProviderRegistry.class);
                    assertTrue(registry.providers().size() == 1);
                    assertTrue(registry.find("custom", "custom-video").isPresent());
                });
    }

    @Test
    void actuatorEndpointExposesCapabilitiesCostAndActiveExecutions() {
        contextRunner()
                .withUserConfiguration(CustomProviderConfiguration.class)
                .run(context -> {
                    Cuckoo4jEndpoint endpoint = context.getBean(Cuckoo4jEndpoint.class);
                    assertTrue(endpoint.report().containsKey("capabilities"));
                    assertTrue(endpoint.report().containsKey("cost"));
                    assertTrue(endpoint.report().containsKey("activeTasks"));

                    GenerationPlan plan = context.getBean(DefaultPlanningEngine.class).plan(
                            VideoIntent.of("lake", 10, VideoFormat.widescreen720p(false)));
                    InMemoryPipelineExecutionTracker tracker =
                            context.getBean(InMemoryPipelineExecutionTracker.class);
                    String executionId = tracker.start(plan);
                    assertTrue(endpoint.report().get("activeTasks").toString().contains("lake") == false);
                    assertEquals(1, tracker.active().size());
                    tracker.complete(executionId);
                    assertTrue(tracker.active().isEmpty());
                });
    }

    @Test
    void assistantUsesDeveloperChatMemoryGuardrailsAndToolWhitelist() {
        contextRunner()
                .withUserConfiguration(AssistantInfrastructureConfiguration.class)
                .withPropertyValues("cuckoo4j.langchain4j.tool-whitelist=planVideo,capabilities")
                .run(context -> {
                    CuckooAssistant assistant = context.getBean(CuckooAssistant.class);
                    assertEquals("stub", assistant.answer("hello"));
                    ChatMemory memory = context.getBean(ChatMemory.class);
                    assertTrue(memory.messages().size() >= 2);
                    CountingInputGuardrail guardrail = context.getBean(CountingInputGuardrail.class);
                    assertTrue(guardrail.calls > 0);
                });
    }

    @Test
    void costApprovalCeilingCanBeConfigured() {
        contextRunner()
                .withPropertyValues(
                        "cuckoo4j.langchain4j.auto-approve-max-cost=1.25",
                        "cuckoo4j.langchain4j.auto-approve-currency=USD")
                .run(context -> {
                    assertTrue(context.getBean(CostApprovalPolicy.class) != null);
                });
    }

    @Test
    void periodicWorkspaceCleanupIsOptIn() {
        contextRunner()
                .withPropertyValues("cuckoo4j.workspace-cleanup-interval=1h")
                .run(context -> {
                    assertTrue(context.getBean(WorkspaceCleanupScheduler.class) != null);
                });
    }

    @Test
    void assistantIsCreatedWhenSingleChatModelIsPresent() {
        contextRunner()
                .withUserConfiguration(ChatModelConfiguration.class)
                .run(context -> {
                    assertTrue(context.getBean(CuckooAssistant.class) != null);
                    assertTrue(context.getBean(CuckooMediaTools.class) != null);
                });
    }

    private ApplicationContextRunner contextRunner() {
        return new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(Cuckoo4jAutoConfiguration.class))
                .withPropertyValues("cuckoo4j.work-directory=" + temp.resolve("workspace"));
    }

    @Configuration(proxyBeanMethods = false)
    static class AssistantInfrastructureConfiguration {

        @Bean
        ChatModel chatModel() {
            return new ChatModel() {
                @Override
                public ChatResponse doChat(ChatRequest chatRequest) {
                    return ChatResponse.builder()
                            .aiMessage(AiMessage.from("stub"))
                            .modelName("stub")
                            .build();
                }
            };
        }

        @Bean
        ChatMemory chatMemory() {
            return MessageWindowChatMemory.withMaxMessages(10);
        }

        @Bean
        CountingInputGuardrail inputGuardrail() {
            return new CountingInputGuardrail();
        }
    }

    static class CountingInputGuardrail implements InputGuardrail {

        private int calls;

        @Override
        public InputGuardrailResult validate(InputGuardrailRequest request) {
            calls++;
            return success();
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class ChatModelConfiguration {

        @Bean
        ChatModel chatModel() {
            return new ChatModel() {
                @Override
                public ChatResponse doChat(ChatRequest chatRequest) {
                    return ChatResponse.builder()
                            .aiMessage(AiMessage.from("stub"))
                            .modelName("stub")
                            .build();
                }
            };
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class CustomProviderConfiguration {

        @Bean
        MediaProvider customProvider() {
            VideoCapability capability = VideoCapability.standard(
                    DurationRange.ofSeconds(4, 15),
                    Set.of(AspectRatio.WIDESCREEN_16_9),
                    Set.of(Resolution.HD_720),
                    Set.of(VideoCapability.Feature.TEXT_TO_VIDEO),
                    0, 0, Duration.ZERO);
            ModelCapabilities model = ModelCapabilities.video(
                    "custom", "custom-video", capability, CostProfile.free("USD"));
            return new MediaProvider() {
                @Override
                public String providerId() {
                    return "custom";
                }

                @Override
                public String displayName() {
                    return "Custom";
                }

                @Override
                public List<ModelCapabilities> capabilities() {
                    return List.of(model);
                }
            };
        }
    }
}