package cn.tolim.cuckoo4j.samples;

/**
 * Entry point for the compile-only integration samples.
 */
public final class Samples {

    private Samples() {
    }

    /**
     * Prints how to use the sample classes without calling a model or provider.
     *
     * @param args ignored
     */
    public static void main(String[] args) {
        System.out.println("cuckoo4j samples compile without calling a model or provider.");
        System.out.println("Wire an application-owned model, then call:");
        System.out.println("  LangChain4jSample.assistant(cuckoo)");
        System.out.println("  AgentScopeSample.agent(cuckoo)");
    }
}
