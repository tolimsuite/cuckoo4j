package cn.tolim.cuckoo4j.spring;

import cn.tolim.cuckoo4j.contract.pipeline.CostLedger;
import cn.tolim.cuckoo4j.contract.pipeline.GenerationPipeline;
import cn.tolim.cuckoo4j.contract.pipeline.PromptCompressor;
import cn.tolim.cuckoo4j.contract.plan.PlanningEngine;
import cn.tolim.cuckoo4j.contract.provider.MediaProvider;
import cn.tolim.cuckoo4j.core.Cuckoo4j;
import cn.tolim.cuckoo4j.core.cost.InMemoryCostLedger;
import cn.tolim.cuckoo4j.core.pipeline.DefaultMediaPipeline;
import cn.tolim.cuckoo4j.core.pipeline.InMemoryPipelineExecutionTracker;
import cn.tolim.cuckoo4j.core.pipeline.MediaPostProcessors;
import cn.tolim.cuckoo4j.core.pipeline.PipelineExecutionTracker;
import cn.tolim.cuckoo4j.core.planning.DefaultPlanningEngine;
import cn.tolim.cuckoo4j.core.prompt.HeuristicPromptCompressor;
import cn.tolim.cuckoo4j.core.registry.DefaultProviderRegistry;
import cn.tolim.cuckoo4j.langchain4j.CostApprovalPolicy;
import cn.tolim.cuckoo4j.langchain4j.CuckooAssistant;
import cn.tolim.cuckoo4j.langchain4j.CuckooAssistantFactory;
import cn.tolim.cuckoo4j.langchain4j.CuckooMediaTools;
import cn.tolim.cuckoo4j.media.FfmpegCommandExecutor;
import cn.tolim.cuckoo4j.media.FfmpegLocator;
import cn.tolim.cuckoo4j.media.ProcessCommandExecutor;
import cn.tolim.cuckoo4j.media.WorkspaceJanitor;
import cn.tolim.cuckoo4j.media.audio.FfmpegAudioPostProcessor;
import cn.tolim.cuckoo4j.media.image.ImageIoPostProcessor;
import cn.tolim.cuckoo4j.media.video.FfmpegVideoPostProcessor;
import dev.langchain4j.guardrail.InputGuardrail;
import dev.langchain4j.guardrail.OutputGuardrail;
import dev.langchain4j.memory.ChatMemory;
import dev.langchain4j.memory.chat.ChatMemoryProvider;
import dev.langchain4j.model.chat.ChatModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.actuate.endpoint.annotation.Endpoint;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnSingleCandidate;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;

/**
 * Auto-configuration for cuckoo4j planning, local media processing and LangChain4j tools.
 *
 * <p>No provider, model catalog, capability, prompt or vendor default is defined here. Applications
 * register their own {@link MediaProvider} beans; the starter registers every such bean in the
 * provider registry.</p>
 */
@AutoConfiguration
@EnableConfigurationProperties(Cuckoo4jProperties.class)
public class Cuckoo4jAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public DefaultProviderRegistry cuckoo4jProviderRegistry(
            ObjectProvider<MediaProvider> providerBeans) {
        DefaultProviderRegistry registry = new DefaultProviderRegistry();
        providerBeans.orderedStream().forEach(registry::register);
        return registry;
    }

    @Bean
    @ConditionalOnMissingBean
    public PromptCompressor cuckoo4jPromptCompressor() {
        return new HeuristicPromptCompressor();
    }

    @Bean
    @ConditionalOnMissingBean
    public DefaultPlanningEngine cuckoo4jPlanningEngine(
            DefaultProviderRegistry registry, PromptCompressor promptCompressor) {
        return new DefaultPlanningEngine(registry, promptCompressor);
    }

    @Bean
    @ConditionalOnMissingBean({CostLedger.class, InMemoryCostLedger.class})
    public InMemoryCostLedger cuckoo4jCostLedger() {
        return new InMemoryCostLedger();
    }

    @Bean
    @ConditionalOnMissingBean
    public InMemoryPipelineExecutionTracker cuckoo4jExecutionTracker() {
        return new InMemoryPipelineExecutionTracker();
    }

    @Bean
    @ConditionalOnMissingBean
    public WorkspaceJanitor cuckoo4jWorkspaceJanitor(Cuckoo4jProperties properties) {
        return new WorkspaceJanitor(
                properties.getWorkDirectory(), properties.getWorkspaceRetention());
    }

    @Bean
    @ConditionalOnProperty(prefix = "cuckoo4j", name = "cleanup-on-startup", havingValue = "true")
    public ApplicationRunner cuckoo4jWorkspaceCleanup(WorkspaceJanitor janitor) {
        return arguments -> janitor.cleanup();
    }

    @Bean(destroyMethod = "close")
    @ConditionalOnProperty(prefix = "cuckoo4j", name = "workspace-cleanup-interval")
    public WorkspaceCleanupScheduler cuckoo4jWorkspaceCleanupScheduler(
            WorkspaceJanitor janitor, Cuckoo4jProperties properties) {
        return new WorkspaceCleanupScheduler(janitor, properties.getWorkspaceCleanupInterval());
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnProperty(prefix = "cuckoo4j.media", name = "enabled",
            havingValue = "true", matchIfMissing = true)
    public FfmpegCommandExecutor cuckoo4jFfmpegCommandExecutor(Cuckoo4jProperties properties) {
        String configured = properties.getMedia().getFfmpegPath();
        Path executable = configured == null || configured.isBlank()
                ? FfmpegLocator.find().orElse(Path.of("ffmpeg"))
                : Path.of(configured);
        return new FfmpegCommandExecutor(executable, new ProcessCommandExecutor());
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnProperty(prefix = "cuckoo4j.media", name = "enabled",
            havingValue = "true", matchIfMissing = true)
    public FfmpegVideoPostProcessor cuckoo4jVideoPostProcessor(FfmpegCommandExecutor ffmpeg) {
        return new FfmpegVideoPostProcessor(ffmpeg);
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnProperty(prefix = "cuckoo4j.media", name = "enabled",
            havingValue = "true", matchIfMissing = true)
    public FfmpegAudioPostProcessor cuckoo4jAudioPostProcessor(FfmpegCommandExecutor ffmpeg) {
        return new FfmpegAudioPostProcessor(ffmpeg);
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnProperty(prefix = "cuckoo4j.media", name = "image-enabled",
            havingValue = "true", matchIfMissing = true)
    public ImageIoPostProcessor cuckoo4jImagePostProcessor() {
        return new ImageIoPostProcessor();
    }

    @Bean
    @ConditionalOnMissingBean
    public MediaPostProcessors cuckoo4jMediaPostProcessors(
            ObjectProvider<FfmpegVideoPostProcessor> video,
            ObjectProvider<FfmpegAudioPostProcessor> audio,
            ObjectProvider<ImageIoPostProcessor> image) {
        return MediaPostProcessors.of(
                video.getIfAvailable(), audio.getIfAvailable(), image.getIfAvailable());
    }

    @Bean
    @ConditionalOnMissingBean
    public DefaultMediaPipeline cuckoo4jPipeline(
            DefaultProviderRegistry registry,
            DefaultPlanningEngine planner,
            CostLedger ledger,
            MediaPostProcessors processors,
            PipelineExecutionTracker executionTracker,
            Cuckoo4jProperties properties) {
        return new DefaultMediaPipeline(
                registry,
                planner,
                ledger,
                processors,
                properties.getProviderTimeout(),
                properties.getPollInterval(),
                properties.getWorkDirectory(),
                executionTracker);
    }

    @Bean
    @Primary
    @ConditionalOnMissingBean
    public Cuckoo4j cuckoo4j(
            DefaultProviderRegistry registry,
            DefaultPlanningEngine planner,
            DefaultMediaPipeline pipeline) {
        return Cuckoo4j.from(registry, planner, pipeline);
    }

    @Bean
    @ConditionalOnMissingBean(CostApprovalPolicy.class)
    @ConditionalOnProperty(prefix = "cuckoo4j.langchain4j", name = "auto-approve-max-cost")
    public CostApprovalPolicy cuckoo4jCostApprovalPolicy(Cuckoo4jProperties properties) {
        Cuckoo4jProperties.LangChain4j langchain4j = properties.getLangchain4j();
        return CostApprovalPolicy.upTo(
                langchain4j.getAutoApproveMaxCost(), langchain4j.getAutoApproveCurrency());
    }

    @Bean
    @ConditionalOnMissingBean
    public CuckooMediaTools cuckoo4jMediaTools(
            PlanningEngine planner,
            GenerationPipeline pipeline,
            ObjectProvider<CostApprovalPolicy> approvalPolicy) {
        CostApprovalPolicy policy = approvalPolicy.getIfAvailable();
        return policy == null
                ? new CuckooMediaTools(planner, pipeline)
                : new CuckooMediaTools(planner, pipeline, policy);
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(Endpoint.class)
    static class ActuatorConfiguration {

        @Bean
        @ConditionalOnMissingBean
        Cuckoo4jEndpoint cuckoo4jEndpoint(
                DefaultProviderRegistry registry,
                CostLedger ledger,
                PipelineExecutionTracker executionTracker) {
            return new Cuckoo4jEndpoint(registry, ledger, executionTracker);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass({ChatModel.class, CuckooAssistant.class})
    @ConditionalOnSingleCandidate(ChatModel.class)
    static class LangChain4jAssistantConfiguration {

        @Bean
        @ConditionalOnMissingBean
        CuckooAssistant cuckoo4jAssistant(
                ChatModel chatModel,
                CuckooMediaTools tools,
                Cuckoo4jProperties properties,
                ObjectProvider<ChatMemory> chatMemory,
                ObjectProvider<ChatMemoryProvider> chatMemoryProvider,
                ObjectProvider<InputGuardrail> inputGuardrails,
                ObjectProvider<OutputGuardrail> outputGuardrails) {
            List<InputGuardrail> inputs = inputGuardrails.orderedStream().toList();
            List<OutputGuardrail> outputs = outputGuardrails.orderedStream().toList();
            List<String> whitelist = properties.getLangchain4j().getToolWhitelist();
            return CuckooAssistantFactory.create(
                    chatModel,
                    tools,
                    properties.getLangchain4j().getSystemMessage(),
                    chatMemory.getIfAvailable(),
                    chatMemoryProvider.getIfAvailable(),
                    inputs,
                    outputs,
                    whitelist == null || whitelist.isEmpty() ? Set.of() : Set.copyOf(whitelist));
        }
    }
}