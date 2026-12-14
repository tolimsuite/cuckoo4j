# cuckoo4j samples

This module is compile-only. It demonstrates how to wire cuckoo4j into LangChain4j and AgentScope
without shipping a model client, provider catalog, price, voice, or system prompt.

The application owns `LangChain4jSample.applicationChatModel()`,
`AgentScopeSample.applicationModel()`, and both `applicationSystemPrompt()` methods. The sample
placeholders throw `UnsupportedOperationException` if invoked; replace them with real
application-supplied values.

Compile the examples:

```bash
./gradlew :cuckoo4j-samples:compileJava
```

The module is not published and is not part of the GitHub Packages artifact verification list.
