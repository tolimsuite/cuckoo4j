package cn.tolim.cuckoo4j.spring;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Configuration properties for the cuckoo4j starter.
 *
 * <p>The starter never defines providers, model catalogs or prompt text. Developers register
 * {@link cn.tolim.cuckoo4j.contract.provider.MediaProvider} beans with their own model capabilities
 * and credentials. This class only configures framework wiring.</p>
 */
@ConfigurationProperties(prefix = "cuckoo4j")
public class Cuckoo4jProperties {

    private Path workDirectory = Path.of(System.getProperty("user.home"), ".cuckoo4j", "workspace");
    private Duration providerTimeout = Duration.ofMinutes(15);
    private Duration pollInterval = Duration.ofSeconds(3);
    private Duration workspaceRetention = Duration.ofDays(7);
    private boolean cleanupOnStartup;
    private Duration workspaceCleanupInterval;
    private Media media = new Media();
    private LangChain4j langchain4j = new LangChain4j();

    public Path getWorkDirectory() {
        return workDirectory;
    }

    public void setWorkDirectory(Path workDirectory) {
        this.workDirectory = workDirectory;
    }

    public Duration getProviderTimeout() {
        return providerTimeout;
    }

    public void setProviderTimeout(Duration providerTimeout) {
        this.providerTimeout = providerTimeout;
    }

    public Duration getPollInterval() {
        return pollInterval;
    }

    public void setPollInterval(Duration pollInterval) {
        this.pollInterval = pollInterval;
    }

    public Duration getWorkspaceRetention() {
        return workspaceRetention;
    }

    public void setWorkspaceRetention(Duration workspaceRetention) {
        this.workspaceRetention = workspaceRetention;
    }

    public boolean isCleanupOnStartup() {
        return cleanupOnStartup;
    }

    public void setCleanupOnStartup(boolean cleanupOnStartup) {
        this.cleanupOnStartup = cleanupOnStartup;
    }

    public Duration getWorkspaceCleanupInterval() {
        return workspaceCleanupInterval;
    }

    public void setWorkspaceCleanupInterval(Duration workspaceCleanupInterval) {
        this.workspaceCleanupInterval = workspaceCleanupInterval;
    }

    public Media getMedia() {
        return media;
    }

    public void setMedia(Media media) {
        this.media = media;
    }

    public LangChain4j getLangchain4j() {
        return langchain4j;
    }

    public void setLangchain4j(LangChain4j langchain4j) {
        this.langchain4j = langchain4j;
    }

    /**
     * Local media post-processing settings.
     */
    public static class Media {

        private boolean enabled = true;
        private boolean imageEnabled = true;
        private String ffmpegPath = "";

        /**
         * Enables FFmpeg-based video/audio post-processing. Image post-processing is controlled
         * independently by {@link #isImageEnabled()}.
         */
        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        /**
         * Enables the JDK ImageIO image post-processor even when FFmpeg is disabled.
         */
        public boolean isImageEnabled() {
            return imageEnabled;
        }

        public void setImageEnabled(boolean imageEnabled) {
            this.imageEnabled = imageEnabled;
        }

        public String getFfmpegPath() {
            return ffmpegPath;
        }

        public void setFfmpegPath(String ffmpegPath) {
            this.ffmpegPath = ffmpegPath;
        }
    }

    /**
     * Optional LangChain4j assistant settings. The system prompt is developer-supplied; leave it
     * blank to send none.
     */
    public static class LangChain4j {

        private String systemMessage = "";
        private List<String> toolWhitelist = new ArrayList<>();
        private BigDecimal autoApproveMaxCost;
        private String autoApproveCurrency = "USD";

        public String getSystemMessage() {
            return systemMessage;
        }

        public void setSystemMessage(String systemMessage) {
            this.systemMessage = systemMessage;
        }

        /**
         * Optional list of @Tool names to expose to the AI service. Empty means all tools.
         */
        public List<String> getToolWhitelist() {
            return toolWhitelist;
        }

        public void setToolWhitelist(List<String> toolWhitelist) {
            this.toolWhitelist = toolWhitelist == null ? new ArrayList<>() : new ArrayList<>(toolWhitelist);
        }

        /**
         * Optional automatic approval ceiling for generated media. When absent, the safe default
         * is to approve only zero-cost plans; applications can also supply their own
         * {@code CostApprovalPolicy} bean for human approval.
         */
        public BigDecimal getAutoApproveMaxCost() {
            return autoApproveMaxCost;
        }

        public void setAutoApproveMaxCost(BigDecimal autoApproveMaxCost) {
            this.autoApproveMaxCost = autoApproveMaxCost;
        }

        public String getAutoApproveCurrency() {
            return autoApproveCurrency;
        }

        public void setAutoApproveCurrency(String autoApproveCurrency) {
            this.autoApproveCurrency = autoApproveCurrency;
        }
    }
}